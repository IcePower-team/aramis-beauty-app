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

export default {
  async fetch(request, env) {
    const url = new URL(request.url);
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
