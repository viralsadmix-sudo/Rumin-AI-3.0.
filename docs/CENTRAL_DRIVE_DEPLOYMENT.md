# Rumin Central Drive Broker — no-Cloud-Run setup

The central memory broker uses a Google Apps Script Web App. This avoids Cloud Run, Firestore, Secret Manager, Workload Identity Federation, service-account keys, and credit-card billing. **Android Google Identity authorization still requires an Android OAuth client registered in Google Cloud Console**; that is separate from hosting the broker.

## One-time administrator setup

Follow `backend/apps-script-drive-broker/README.md`:

1. Create a standalone Apps Script project under the administrator Google account.
2. Copy `Code.gs` and `appsscript.json` from the repository.
3. Run `setupRuminBroker()` once and approve Drive + external-request access.
4. Deploy as a Web App, **execute as the administrator**, with access set to **Anyone** if available.
5. The build reads the current `/exec` URL only from the repository variable `RUMIN_CENTRAL_BROKER_URL` (preferred) or the Actions secret of the same name. No stale URL fallback is used. If the deployment URL changes, update the repository variable.

No Google password, refresh token, OAuth client secret, or service-account key is required. The script verifies the user's Google access token during enrollment, stores only SHA-256 hashes of device tokens, and stores client-encrypted memory envelopes in the administrator's Drive.

## Android OAuth registration — required before device enrollment

The Apps Script broker does not remove Android's Google Identity OAuth registration requirement.

1. Open Google Cloud Console and select the OAuth project used for the Android app.
2. Configure Google Auth Platform consent and add the Google account as a test user if the app is still in testing.
3. Create an OAuth client of type **Android** with package name `com.ruminai.app`.
4. Register the **SHA-1 fingerprint of the exact signing certificate on the installed APK**. Add a separate Android client/fingerprint for debug builds if those are used.
5. The protected release workflow prints the colon-separated SHA-1 for the verified release signer in its build log. Copy that fingerprint into the Android OAuth client, then rebuild/install with the same signer and retry Central Auto Sync.

If the authorization error contains `UNREGISTERED_ON_API_CONSOLE`, treat it as an Android OAuth client registration or package/SHA-1 mismatch—not as proof that Google Play services merely needs updating. A plain status 8 without that provider detail may still be transient.

The Central enrollment flow asks Google for identity scopes (`openid`, `email`, `profile`) and then sends the access token to the Apps Script broker for identity verification. The administrator's Drive authorization remains inside Apps Script; no administrator refresh token or client secret belongs in the APK.

## API transport

Apps Script only exposes `doGet` and `doPost` handlers and does not expose arbitrary request headers. Android therefore sends all broker operations as POST requests, with the route in a query parameter and the access/device token in the JSON body. Credentials are never placed in the URL.

## Limits

This is a no-card initial deployment path, not unlimited free hosting. Apps Script has daily quotas and execution-time limits. The device registry is a single Drive JSON file protected by a script lock; this is intended for an initial/small rollout and must be load-tested before large-scale multi-tenant use. WorkManager sync remains best-effort.

## Verification

GitHub CI can validate source syntax and Android compilation. It cannot authorize or deploy the administrator's Apps Script project. After the one-time deployment, verify `/healthz` returns `ok: true`, `storageReady: true`, and `storageReadWriteReady: true`. The health probe checks actual Drive create/read/compare/trash access. Also verify Google enrollment, encrypted upload, restore, and device revocation using a test account before enabling production sync.

Official documentation:
- https://developer.android.com/identity/authorization
- https://developers.google.com/apps-script/guides/web
- https://developers.google.com/apps-script/guides/services/quotas
