"""Deploy firestore.rules via the Firebase Rules REST API.

Creates a ruleset from firestore.rules and releases it as
cloud.firestore. Uses the Admin SDK service account (it can manage
rules once the Firestore API is enabled; it cannot enable the API
itself — that is a console step).
"""

import json
import urllib.request
from google.oauth2 import service_account
from google.auth.transport.requests import Request

SA = "/home/hatch/workspace/aramis-app/fcm-service-account.json"
PROJECT = "aramis-beauty"


def main():
    creds = service_account.Credentials.from_service_account_file(SA).with_scopes(
        ["https://www.googleapis.com/auth/cloud-platform"]
    )
    creds.refresh(Request())
    headers = {
        "Authorization": "Bearer " + creds.token,
        "Content-Type": "application/json",
    }
    with open("firestore.rules") as f:
        rules = f.read()
    body = json.dumps(
        {"source": {"files": [{"name": "firestore.rules", "content": rules}]}}
    ).encode()
    req = urllib.request.Request(
        f"https://firebaserules.googleapis.com/v1/projects/{PROJECT}/rulesets",
        data=body,
        headers=headers,
        method="POST",
    )
    ruleset = json.load(urllib.request.urlopen(req, timeout=60))
    name = ruleset["name"]
    print("ruleset:", name)
    # PATCH body is UpdateReleaseRequest: {"release": {...}, "updateMask": ...}
    body = json.dumps(
        {
            "release": {
                "name": f"projects/{PROJECT}/releases/cloud.firestore",
                "rulesetName": name,
            },
            "updateMask": "rulesetName",
        }
    ).encode()
    req = urllib.request.Request(
        f"https://firebaserules.googleapis.com/v1/projects/{PROJECT}/releases/cloud.firestore",
        data=body,
        headers=headers,
        method="PATCH",
    )
    print(json.load(urllib.request.urlopen(req, timeout=60)))


if __name__ == "__main__":
    main()
