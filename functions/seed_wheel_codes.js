/**
 * One-off seeder for the lucky-wheel discount pool.
 *
 * The codes live ONLY in Firestore (never in the repo, never in the
 * APK). Run it from this machine with the Firebase Admin service
 * account whenever Mahdi sends new codes:
 *
 *   GOOGLE_APPLICATION_CREDENTIALS=/home/hatch/workspace/aramis-app/fcm-service-account.json \
 *     node seed_wheel_codes.js 5:ARAMIS5 7:ARAMIS7 15:ARAMIS15
 *
 * Each code is handed out once by the spinWheel function and then
 * marked claimed. Duplicates are not checked — only add codes that
 * were created in RozBlog and are not used anywhere else.
 */
const admin = require("firebase-admin");

admin.initializeApp();
const db = admin.firestore();

(async () => {
  const args = process.argv.slice(2);
  if (args.length === 0) {
    console.log("usage: node seed_wheel_codes.js 5:CODE 7:CODE 15:CODE");
    process.exit(1);
  }
  for (const arg of args) {
    const [percentRaw, code] = arg.split(":");
    const percent = Number(percentRaw);
    if (![5, 7, 15].includes(percent) || !code) {
      console.log("skip invalid:", arg);
      continue;
    }
    await db.collection("wheel_codes").add({
      percent,
      code,
      claimedBy: null,
      claimedAt: null,
    });
    console.log("added", percent + "%", code);
  }
  process.exit(0);
})();
