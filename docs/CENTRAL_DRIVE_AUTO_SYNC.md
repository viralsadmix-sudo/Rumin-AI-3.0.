# Rumin AI — Admin Central Drive and Automatic Memory Sync

## Current implementation

- Android enrolls a device through the administrator-owned Google Apps Script Web App.
- The broker verifies the user's Google access token through Google's UserInfo endpoint and issues a random per-installation sync token.
- Android stores the sync token and local snapshot encrypted with an Android Keystore AES-GCM key.
- Memory is encrypted on the device with AES-256-GCM. A random data key is wrapped using PBKDF2-HMAC-SHA256 and the user's recovery password; the password is never stored.
- The broker stores only the encrypted envelope in the administrator's Google Drive and SHA-256 hashes of device tokens in a Drive registry.
- WorkManager queues an initial upload and then attempts periodic sync every six hours. Android battery optimization and network availability can delay it.
- Settings reports the actual last successful sync time and current pending/retrying/failed state. Enrollment alone is not reported as a completed upload.

## One-time administrator setup

The administrator must deploy the Apps Script Web App before Android sync can work:

1. Open Google Apps Script while signed in to the administrator Google account.
2. Create a standalone project and copy the files Code.gs and appsscript.json from backend/apps-script-drive-broker.
3. Run setupRuminBroker() once and approve Drive and external-request permissions.
4. Deploy as a Web App, executing as the administrator. Set access to Anyone if the account policy allows it.
5. Open the deployed URL with ?route=%2Fhealthz; expect `ok: true`, `storageReady: true`, and `storageReadWriteReady: true`. The broker now performs a real temporary Drive create/read/compare/trash probe as part of health verification.
6. The build reads the URL from the repository variable or Actions secret `RUMIN_CENTRAL_BROKER_URL`, with the previously wired deployment URL as fallback.

The administrator must complete the one-time authorization and deployment. No Google password, refresh token, client secret, or service-account key is embedded in the APK or repository. When `Code.gs` is updated, publish a new Web App version through **Deploy → Manage deployments → Edit → New version → Deploy**; verify the same `/exec` URL with `/healthz` afterward. Editing source alone does not update a versioned deployment.

## API protocol

Apps Script Web Apps expose doGet and doPost, not arbitrary PUT handlers or arbitrary request headers. Android therefore sends POST requests with the route in a query parameter and credentials in the JSON body:

- Enrollment: {googleAccessToken, deviceId}
- Upload: {syncToken, operation: "upload", envelope: {...}}
- Download: {syncToken, operation: "download"}
- Revoke: {syncToken}

The encrypted envelope is nested under envelope; the broker rejects plaintext memory.

## Limits and validation

Apps Script has daily quotas, execution-time limits, and Drive storage limits. This is a no-card initial rollout path, not unlimited hosting or a promise of large-scale multi-tenant capacity. The Drive device registry is a single JSON file protected by a script lock; load testing is required before scaling.

CI validates source syntax, broker envelope rules, and Android compilation. It cannot prove the administrator's live Google Drive upload/restore or background behavior. Verify enrollment, encrypted upload, restore, and revocation with a test Google account before production rollout. The user will perform final Redmi Note 8 / Android 17 device testing.

Official references:
- https://developers.google.com/apps-script/guides/web
- https://developers.google.com/apps-script/guides/services/quotas
- https://developers.google.com/apps-script/reference/drive
