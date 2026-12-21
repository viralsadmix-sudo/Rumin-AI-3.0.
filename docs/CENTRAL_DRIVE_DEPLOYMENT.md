# Rumin Central Drive Broker — no-Cloud-Run setup

The central memory broker now has a Google Apps Script Web App implementation. This path avoids Cloud Run, Firestore, Secret Manager, Workload Identity Federation, a Google Cloud project, and credit-card billing setup.

## One-time administrator setup

Follow `backend/apps-script-drive-broker/README.md`:

1. Create a standalone Apps Script project under the administrator Google account.
2. Copy `Code.gs` and `appsscript.json` from the repository.
3. Run `setupRuminBroker()` once and approve Drive + external-request access.
4. Deploy as a Web App, **execute as the administrator**, with access set to **Anyone** if available.
5. Set the resulting `/exec` URL as the Android build variable `RUMIN_CENTRAL_BROKER_URL`.

No Google password, refresh token, OAuth client secret, or service-account key is required. The script verifies the user's Google access token during enrollment, stores only SHA-256 hashes of device tokens, and stores client-encrypted memory envelopes in the administrator's Drive.

## API transport

Apps Script only exposes `doGet` and `doPost` handlers and does not expose arbitrary request headers. Android therefore sends all broker operations as POST requests, with the route in a query parameter and the access/device token in the JSON body. Credentials are never placed in the URL.

## Limits

This is a no-card initial deployment path, not unlimited free hosting. Apps Script has daily quotas and execution-time limits. The device registry is a single Drive JSON file protected by a script lock; this is intended for an initial/small rollout and must be load-tested before large-scale multi-tenant use. WorkManager sync remains best-effort.

## Verification

GitHub CI can validate source syntax and Android compilation. It cannot authorize or deploy the administrator's Apps Script project. After the one-time deployment, verify Google enrollment, encrypted upload, restore, and device revocation using a test account before enabling production sync.

Official documentation:
- https://developers.google.com/apps-script/guides/web
- https://developers.google.com/apps-script/guides/services/quotas
