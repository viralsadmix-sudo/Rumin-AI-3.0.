# Rumin Central Drive Broker — no-Cloud-Run deployment

This edition uses a Google Apps Script Web App running as the administrator. It stores encrypted memory envelopes and a hashed device-token registry in the administrator's Google Drive. No Google Cloud project, Cloud Run, Firestore, Secret Manager, service-account key, or credit card is required.

## One-time administrator setup

1. Open [Google Apps Script](https://script.google.com/) while signed in to the Google account that owns Rumin's central Drive.
2. Create a standalone project named **Rumin AI Central Memory Broker**.
3. Replace the default script with `Code.gs` from this folder. In **Project Settings**, enable **Show "appsscript.json" manifest file** and replace it with this folder's manifest.
4. In the editor, select and run `setupRuminBroker`. Approve the Drive and external-request permissions. This creates the `Rumin AI Central Memory` folder in the administrator's My Drive and initializes the device registry.
5. Select **Deploy → New deployment → Web app**. Set **Execute as: Me** and **Who has access: Anyone** (if the account's policy offers this option). Deploy and copy the URL ending in `/exec`.
6. The Android build workflow uses a manually supplied URL first, then the currently approved deployment URL recorded in the workflow, then the repository variable `RUMIN_CENTRAL_BROKER_URL`, and finally the Actions secret of the same name. This ordering prevents an old non-empty repository variable or secret from silently overriding the deployment URL that was just approved. When the Apps Script deployment changes, update the workflow's approved URL and run the live health check before releasing. Do not put Google passwords, refresh tokens, or OAuth client secrets in GitHub or the APK. Do not put Google passwords, refresh tokens, or OAuth client secrets in GitHub or the APK.
7. When `Code.gs` changes later, open **Deploy → Manage deployments → Edit**, select **New version**, and deploy again. The existing `/exec` URL normally stays the same; verify its `/healthz` response after redeploying. The health response must include `ok: true`, `storageReady: true`, and `storageReadWriteReady: true`; the last field means the broker created a temporary file in the admin Drive folder, read it back, compared its contents, and moved the probe to trash. Editing the script source alone does not update a versioned Web App deployment.

**Important recovery check:** if `/healthz` returns only `{ "ok": true, "service": "rumin-central-drive-broker-apps-script", "version": 1 }`, the URL is reachable but it is serving an older deployed script. Do not change the Android code or keep changing the URL. In the Apps Script editor, confirm the project contains this folder's current `Code.gs` (including `BROKER_BUILD_ID = "rumin-central-memory-multidevice-v2"` and the `/healthz` fields `build`, `storageReady`, and `storageReadWriteReady`), save, then edit the existing deployment and select **New version** before deploying. Re-run the GitHub Release workflow only after the health response contains the expected build ID and both storage readiness fields are `true`.

The web app must be deployed as the administrator because it uses that account's Drive. The web app is publicly reachable, so every data operation validates a high-entropy per-installation token. Google access tokens are sent in POST bodies for enrollment and are never stored. Device tokens are stored only as SHA-256 hashes in the Drive registry. Memory payloads remain client-encrypted; the script cannot decrypt them.

## API protocol

Apps Script Web Apps expose `doGet` and `doPost`, not arbitrary PUT handlers, and do not expose arbitrary request headers to the script. The Android client therefore sends all operations as POST requests with a `route` query parameter and credentials in the JSON body:

- `/v1/devices/enroll`: `{googleAccessToken, deviceId}`
- `/v1/memory`: `{syncToken, operation: "upload", envelope}`
- `/v1/memory`: `{syncToken, operation: "download"}`
- `/v1/devices/revoke`: `{syncToken}`

## Limits and production notes

This avoids Cloud Run billing setup, but it is not unlimited hosting. Apps Script has per-account daily quotas, execution-time limits, and Google can change quotas. Large user counts or frequent syncs may exceed the free quotas. The registry is a single Drive JSON file protected by a script lock; this is appropriate for a small initial rollout, not a claim of unlimited multi-tenant scale. Monitor Apps Script executions and Drive storage. The six-hour Android WorkManager schedule remains best-effort.

CI can validate syntax and existing broker logic, but only the administrator can authorize and deploy the Web App. Verify enrollment, upload, restore, and revoke with a test Google account before enabling this for production users.

Official references:
- https://developers.google.com/apps-script/guides/web
- https://developers.google.com/apps-script/guides/services/quotas
- https://developers.google.com/apps-script/reference/drive
