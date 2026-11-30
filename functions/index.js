/**
 * Aramis Beauty — lucky wheel backend (1st-gen Cloud Function).
 *
 * Why server-side: the 24h cooldown and the draw must survive app
 * reinstalls and must not be cheat-able from the client, and the
 * discount codes must never live in the app. So the phone never
 * decides anything: it sends its ANDROID_ID (stable across
 * reinstalls for the same signing key) and this function — running
 * on Google's servers with the server clock — decides.
 *
 * - One spin per device per 24h (server time). Clearing app data or
 *   reinstalling does not reset it: the record lives in Firestore
 *   under wheel_spins/{deviceId}.
 * - The draw is weighted server-side. Discount slices (5% / 7% /
 *   15% off) claim one unused code from wheel_codes and mark it
 *   claimed, so a code is handed out exactly once, to exactly one
 *   device. If a percent's pool is empty, that slice falls back to
 *   "empty" — the wheel works before any codes are seeded.
 * - "extra_spin" grants one immediate re-spin inside the same 24h
 *   window (it does not reset the clock).
 */
const functions = require("firebase-functions");
const admin = require("firebase-admin");

admin.initializeApp();
const db = admin.firestore();

const DAY_MS = 24 * 60 * 60 * 1000;

// Segments and their draw weights. Must sum to 1.0.
// Discount total is 4.6% (15% off: 0.1%, 7% off: 1.5%, 5% off: 3%).
const SEGMENTS = [
  { key: "empty", weight: 0.404 },
  { key: "daily", weight: 0.2 },
  { key: "random_product", weight: 0.15 },
  { key: "extra_spin", weight: 0.1 },
  { key: "fortune", weight: 0.1 },
  { key: "disc5", weight: 0.03 },
  { key: "disc7", weight: 0.015 },
  { key: "disc15", weight: 0.001 },
];
const DISC_PERCENT = { disc5: 5, disc7: 7, disc15: 15 };

function rollSegment() {
  let r = Math.random();
  for (const s of SEGMENTS) {
    if (r < s.weight) return s.key;
    r -= s.weight;
  }
  return "empty";
}

exports.spinWheel = functions.https.onCall(async (data) => {
  const deviceId = (data && data.deviceId) || "";
  if (typeof deviceId !== "string" || !/^[0-9a-f]{8,32}$/i.test(deviceId)) {
    throw new functions.https.HttpsError("invalid-argument", "bad deviceId");
  }

  const now = admin.firestore.Timestamp.now();
  const nowMs = now.toMillis();
  const spinRef = db.collection("wheel_spins").doc(deviceId);

  return await db.runTransaction(async (tx) => {
    const snap = await tx.get(spinRef);
    const prev = snap.exists ? snap.data() : null;
    const lastSpinAt = prev && prev.lastSpinAt ? prev.lastSpinAt.toMillis() : 0;
    let bonus = (prev && prev.bonusSpins) || 0;

    const inWindow = nowMs - lastSpinAt < DAY_MS;
    const useBonus = inWindow && bonus > 0;
    if (inWindow && !useBonus) {
      return { allowed: false, nextSpinInMs: DAY_MS - (nowMs - lastSpinAt) };
    }

    let segment = rollSegment();
    let code = null;
    let percent = null;
    if (DISC_PERCENT[segment]) {
      percent = DISC_PERCENT[segment];
      const pool = await tx.get(
        db
          .collection("wheel_codes")
          .where("percent", "==", percent)
          .where("claimedBy", "==", null)
          .limit(1)
      );
      if (pool.empty) {
        segment = "empty";
        percent = null;
      } else {
        const codeDoc = pool.docs[0];
        code = codeDoc.data().code;
        tx.update(codeDoc.ref, { claimedBy: deviceId, claimedAt: now });
      }
    }

    if (useBonus) {
      // Bonus spin: clock keeps running from the original spin.
      bonus = bonus - 1 + (segment === "extra_spin" ? 1 : 0);
      tx.set(spinRef, { lastSpinAt: prev.lastSpinAt, bonusSpins: bonus }, { merge: true });
      return {
        allowed: true,
        segment,
        code,
        percent,
        nextSpinInMs: DAY_MS - (nowMs - lastSpinAt),
      };
    }

    // Regular spin: reset the 24h clock; bonus only if just won.
    bonus = segment === "extra_spin" ? 1 : 0;
    tx.set(spinRef, { lastSpinAt: now, bonusSpins: bonus }, { merge: true });
    return { allowed: true, segment, code, percent, nextSpinInMs: DAY_MS };
  });
});
