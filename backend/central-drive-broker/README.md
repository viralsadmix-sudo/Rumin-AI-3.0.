# Rumin Central Drive Broker

This service lets multiple Rumin installations store **client-encrypted** memory in one administrator-owned Google Drive. The service never receives the memory passphrase or plaintext memory. It stores only an opaque device token hash in Firestore and an encrypted envelope in the admin Drive.

## Required Google Cloud setup (admin action)

1. Create/select a Google Cloud project and enable **Google Drive API** and **Cloud Firestore**.
2. Create a Firestore Native-mode database.
3. Create a Google OAuth client of type **Web application** for the broker. In OAuth consent, configure the project and add the admin account as a test user until verification is complete.
4. Using this OAuth client, authorize the admin Google account with `https://www.googleapis.com/auth/drive.file` and obtain a refresh token (offline access). Do not paste it into the repository, Android app, issue, or chat.
5. With the same OAuth app, create a folder in the admin's My Drive named `Rumin AI Central Memory`. Record its folder ID. The broker creates per-account subfolders beneath it.
6. Create a Cloud Run runtime service account with access to Firestore and access to the configured Drive files through the admin OAuth refresh token. The runtime service account does not replace the admin Drive OAuth credential.

## Deploy to Cloud Run

Build/deploy this folder as a Node.js 22 container. Set the following environment variables using Secret Manager for secrets:

- `GOOGLE_CLOUD_PROJECT`
- `RUMIN_DRIVE_ROOT_FOLDER_ID`
- `RUMIN_ADMIN_OAUTH_CLIENT_ID`
- `RUMIN_ADMIN_OAUTH_CLIENT_SECRET` (**Secret Manager**)
- `RUMIN_ADMIN_DRIVE_REFRESH_TOKEN` (**Secret Manager**)

Example (run in the admin's Google Cloud project after setting up Secret Manager and service account permissions):

```sh
gcloud run deploy rumin-central-drive-broker \
  --source backend/central-drive-broker \
  --region asia-south1 \
  --service-account rumin-drive-broker@PROJECT_ID.iam.gserviceaccount.com \
  --set-env-vars GOOGLE_CLOUD_PROJECT=PROJECT_ID,RUMIN_DRIVE_ROOT_FOLDER_ID=FOLDER_ID \
  --set-secrets RUMIN_ADMIN_OAUTH_CLIENT_ID=RUMIN_ADMIN_OAUTH_CLIENT_ID:latest,RUMIN_ADMIN_OAUTH_CLIENT_SECRET=RUMIN_ADMIN_OAUTH_CLIENT_SECRET:latest,RUMIN_ADMIN_DRIVE_REFRESH_TOKEN=RUMIN_ADMIN_DRIVE_REFRESH_TOKEN:latest \
  --allow-unauthenticated
```

The Android client cannot safely hold a Cloud Run IAM service-account credential. For the current app-to-broker design, the HTTPS service is reachable publicly but every memory/device endpoint requires a high-entropy per-installation bearer token; enrollment additionally requires a valid Google OAuth access token. Keep the health endpoint free of sensitive information, enable Cloud Logging/monitoring, and put API Gateway or Cloud Armor in front for production quotas and abuse controls. Do not disable the application-level bearer checks.

## API

- `POST /v1/devices/enroll`: Authorization Bearer = short-lived Google OAuth access token; JSON `{ "deviceId": "..." }`. Verifies the Google account through UserInfo and returns an opaque Rumin sync token. A new enrollment revokes the previous token for the same account + installation ID.
- `PUT /v1/memory`: Authorization Bearer = Rumin sync token; body is an encrypted envelope only.
- `GET /v1/memory`: downloads the encrypted envelope for the authenticated Google account.
- `POST /v1/devices/revoke`: revokes the current installation token.

## Security and limitations

- The Drive stores a separate opaque account folder derived from a SHA-256 hash of the Google subject; raw Google subject is not written to Drive.
- Memory is encrypted on the device using AES-256-GCM before upload. The envelope carries a passphrase-wrapped random data key for recovery on a new device.
- Firestore stores only device-token hashes, verified account email, account hash, installation ID, and authorization metadata.
- No Google admin refresh token or OAuth client secret is shipped in the APK.
- Gmail remains a separate, user-authorized read-only feature; the broker does not read Gmail.
- The broker code is not live until the admin creates the Google Cloud resources, stores secrets, deploys Cloud Run, and supplies the HTTPS URL as `RUMIN_CENTRAL_BROKER_URL` to the Android build.
- For production release, configure Cloud Run IAM/API Gateway and monitoring, set quotas, and complete any applicable Google OAuth verification.
