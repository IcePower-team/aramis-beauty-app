// Aramis Beauty — lucky wheel server (Cloudflare Worker).
// Same logic and odds as the Firebase spinWheel function it replaces:
//   blank 40.4%, daily message 20%, lucky product 15%, extra spin 10%,
//   beauty fortune 10%, 5% off 3%, 7% off 1.5%, 15% off 0.1%.
// Security: the draw happens here, the 24h lock is stored server-side
// by device ID (reinstall/clear-data does NOT reset it), discount codes
// live only in KV and are burned the moment one is given to a winner.
// Nothing trusted lives in the app package.
//
// KV bindings (Worker Settings -> Variables -> KV Namespace Bindings):
//   WHEEL_SPINS -> namespace for spin state (key: deviceId)
//   WHEEL_CODES -> namespace for discount codes (key: "code:<CODE>",
//                  value: {"percent": 5|7|15} — add "claimedBy"/"claimedAt"
//                  when claimed; seed entries from the dashboard or wrangler)
// Endpoint: POST /spin  {"deviceId": "<ANDROID_ID>"}
// Response: {"result": "empty"|"daily"|"random_product"|"extra_spin"|
//            "fortune"|"disc5"|"disc7"|"disc15", "code": "<CODE>"|null,
//            "percent": 5|7|15|null, "nextSpinAt": <epoch ms>}
// A discount win with an empty pool falls back to "empty".
//
// Guestbook (ariovila invitation) — added 2026-12-01:
// Endpoint: POST /wish  {"name": "<optional>", "message": "<required>"}
// The form on ariovila.rozblog.com posts here; wishes are stored in the
// ARIOVILA_WISHES KV namespace and forwarded to Mahdi's Telegram by a
// cron job on the VM (the Worker holds no Telegram token). Max 5 wishes
// per IP per hour. Response: {"ok": true}.

const DAY_MS = 24 * 60 * 60 * 1000;

const SEGMENTS = [
  ['empty', 0.404],
  ['daily', 0.20],
  ['random_product', 0.15],
  ['extra_spin', 0.10],
  ['fortune', 0.10],
  ['disc5', 0.03],
  ['disc7', 0.015],
  ['disc15', 0.001],
];

const DISC_PERCENT = { disc5: 5, disc7: 7, disc15: 15 };

function roll() {
  let r = Math.random();
  let acc = 0;
  for (const [name, w] of SEGMENTS) {
    acc += w;
    if (r < acc) return name;
  }
  return 'empty';
}

function json(obj, status = 200) {
  return new Response(JSON.stringify(obj), {
    status,
    headers: { 'Content-Type': 'application/json' },
  });
}

// Claim one unused code of the given percent; returns the code string or null.
async function claimCode(env, percent, deviceId, now) {
  const list = await env.WHEEL_CODES.list({ prefix: 'code:' });
  for (const key of list.keys) {
    const entry = await env.WHEEL_CODES.get(key.name, 'json');
    if (entry && entry.percent === percent && !entry.claimedBy) {
      entry.claimedBy = deviceId;
      entry.claimedAt = now;
      await env.WHEEL_CODES.put(key.name, JSON.stringify(entry));
      return key.name.slice('code:'.length);
    }
  }
  return null;
}

// ---- Guestbook (/wish) ----
// Only the invitation site may post wishes; anything else gets no CORS.
const WISH_ORIGIN = 'https://ariovila.rozblog.com';

function corsHeaders(origin) {
  const h = { 'Content-Type': 'application/json' };
  if (origin === WISH_ORIGIN) {
    h['Access-Control-Allow-Origin'] = WISH_ORIGIN;
    h['Access-Control-Allow-Methods'] = 'POST, OPTIONS';
    h['Access-Control-Allow-Headers'] = 'Content-Type';
  }
  return h;
}

function wishJson(obj, status, origin) {
  return new Response(JSON.stringify(obj), { status, headers: corsHeaders(origin) });
}

async function handleWish(request, env, origin) {
  if (request.method !== 'POST') return wishJson({ error: 'method' }, 405, origin);
  let body;
  try {
    body = await request.json();
  } catch {
    return wishJson({ error: 'bad json' }, 400, origin);
  }
  const message = (body.message || '').toString().trim();
  const name = (body.name || '').toString().trim().slice(0, 50);
  if (!message || message.length > 500) {
    return wishJson({ error: 'message required (max 500 chars)' }, 400, origin);
  }
  // Max 5 wishes per IP per hour (KV counter, 1h TTL).
  const ip = request.headers.get('CF-Connecting-IP') || 'unknown';
  const rlKey = 'rl:' + ip;
  const count = parseInt((await env.ARIOVILA_WISHES.get(rlKey)) || '0', 10);
  if (count >= 5) return wishJson({ error: 'too many' }, 429, origin);
  await env.ARIOVILA_WISHES.put(rlKey, String(count + 1), { expirationTtl: 3600 });
  const id = Date.now().toString(36) + '-' + Math.random().toString(36).slice(2, 8);
  await env.ARIOVILA_WISHES.put(
    'wish:' + id,
    JSON.stringify({ name, message, ts: Date.now() }),
  );
  return wishJson({ ok: true }, 200, origin);
}

// ---- Weather proxy (/weather) — added 2026-12-02 for the app's
// "استایل امروز" screen. GET /weather?lat=<n>&lon=<n> proxies
// Open-Meteo (free, no key) so the app only ever talks to our own
// domain (reachable in Iran without a VPN); the phone never calls
// Open-Meteo directly. Response:
// {"temp": 24.1, "feelsLike": 26.0, "humidity": 35, "wind": 12.0,
//  "code": 0, "isDay": 1, "sunset": "19:45"}
// code is the WMO weather code; sunset is local HH:MM.
async function handleWeather(request) {
  const url = new URL(request.url);
  const lat = parseFloat(url.searchParams.get('lat') || '');
  const lon = parseFloat(url.searchParams.get('lon') || '');
  if (!isFinite(lat) || !isFinite(lon) || Math.abs(lat) > 90 || Math.abs(lon) > 180) {
    return new Response(JSON.stringify({ error: 'lat/lon required' }), {
      status: 400,
      headers: { 'Content-Type': 'application/json', 'Access-Control-Allow-Origin': '*' },
    });
  }
  const api =
    'https://api.open-meteo.com/v1/forecast?latitude=' + lat.toFixed(2) +
    '&longitude=' + lon.toFixed(2) +
    '&current=temperature_2m,relative_humidity_2m,apparent_temperature,weather_code,wind_speed_10m,is_day' +
    '&daily=sunset&timezone=auto&forecast_days=1';
  let data;
  try {
    const res = await fetch(api, { headers: { 'User-Agent': 'aramis-beauty-app/1.0' } });
    if (!res.ok) throw new Error('upstream ' + res.status);
    data = await res.json();
  } catch {
    return new Response(JSON.stringify({ error: 'weather unavailable' }), {
      status: 502,
      headers: { 'Content-Type': 'application/json', 'Access-Control-Allow-Origin': '*' },
    });
  }
  const cur = data.current || {};
  const sunsetRaw = (data.daily && data.daily.sunset && data.daily.sunset[0]) || '';
  const sunset = sunsetRaw ? sunsetRaw.slice(11, 16) : '';
  return new Response(JSON.stringify({
    temp: cur.temperature_2m ?? null,
    feelsLike: cur.apparent_temperature ?? null,
    humidity: cur.relative_humidity_2m ?? null,
    wind: cur.wind_speed_10m ?? null,
    code: cur.weather_code ?? null,
    isDay: cur.is_day ?? 1,
    sunset,
  }), {
    status: 200,
    headers: { 'Content-Type': 'application/json', 'Access-Control-Allow-Origin': '*' },
  });
}

export default {
  async fetch(request, env) {
    const url = new URL(request.url);
    const origin = request.headers.get('Origin') || '';
    // CORS preflight for the guestbook form on ariovila.rozblog.com
    if (request.method === 'OPTIONS') {
      if (url.pathname === '/weather') {
        return new Response(null, {
          status: 204,
          headers: {
            'Access-Control-Allow-Origin': '*',
            'Access-Control-Allow-Methods': 'GET, OPTIONS',
          },
        });
      }
      return new Response(null, { status: 204, headers: corsHeaders(origin) });
    }
    if (url.pathname === '/wish') return handleWish(request, env, origin);
    if (url.pathname === '/weather') return handleWeather(request);
    if (request.method !== 'POST' || url.pathname !== '/spin') {
      return new Response('Not found', { status: 404 });
    }

    let body;
    try {
      body = await request.json();
    } catch {
      return json({ error: 'bad json' }, 400);
    }
    const deviceId = (body.deviceId || '').toString().trim();
    if (!deviceId || deviceId.length > 128) {
      return json({ error: 'deviceId required' }, 400);
    }

    const now = Date.now();
    const raw = await env.WHEEL_SPINS.get(deviceId);
    const state = raw ? JSON.parse(raw) : { lastSpinAt: 0, bonus: 0 };

    // 24h lock on the SERVER clock; a bonus spin lets one extra spin
    // through inside the same window without resetting the clock.
    if (now - state.lastSpinAt < DAY_MS && state.bonus <= 0) {
      return json({ result: 'too_soon', nextSpinAt: state.lastSpinAt + DAY_MS });
    }
    if (state.bonus > 0) state.bonus -= 1;

    let result = roll();
    let code = null;
    let percent = null;
    if (DISC_PERCENT[result]) {
      percent = DISC_PERCENT[result];
      code = await claimCode(env, percent, deviceId, now);
      if (!code) result = 'empty'; // pool empty -> blank, no code leaks
    }
    if (result === 'extra_spin') state.bonus += 1;
    state.lastSpinAt = now;
    await env.WHEEL_SPINS.put(deviceId, JSON.stringify(state));

    return json({ result, code, percent, nextSpinAt: state.lastSpinAt + DAY_MS });
  },
};
