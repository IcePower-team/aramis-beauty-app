#!/bin/bash
# Deploy the lucky-wheel backend.
# PREREQUISITES (done in the Firebase/Cloud console, see the browser
# task): Firestore database exists (eur3) and the Admin SDK service
# account has Cloud Functions Admin + Service Account User +
# Storage Admin + Cloud Build Editor.
set -e
cd "$(dirname "$0")"
export PATH=/home/hatch/google-cloud-sdk/bin:$PATH
export GOOGLE_APPLICATION_CREDENTIALS=/home/hatch/workspace/aramis-app/fcm-service-account.json

# Persistent venv for the rules deploy (google-auth). Created once.
VENV=/home/hatch/workspace/aramis-app/venv-gcloud
if [ ! -x "$VENV/bin/python" ]; then
  python3 -m venv "$VENV"
  "$VENV/bin/pip" install -q google-auth requests
fi

# 1) Firestore rules: deny all client access to the wheel collections.
"$VENV/bin/python" deploy_rules.py

# 2) Cloud Function (1st gen, Spark-safe; region must match the app's
# FUNCTIONS_REGION = europe-west1).
gcloud functions deploy spinWheel \
  --no-gen2 --runtime nodejs20 --trigger-http --allow-unauthenticated \
  --region europe-west1 --source=functions --entry-point spinWheel \
  --project aramis-beauty

echo "DEPLOYED: test with the app wheel; then create the v1.6.17 release."
