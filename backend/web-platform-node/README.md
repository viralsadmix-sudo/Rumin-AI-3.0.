# Rumin AI Web Platform API — Cloud Run

This is the CORS-enabled HTTPS API for the GitHub Pages website. It provides Google sign-in verification, short-lived sessions, Owner-only configuration access, Gemini chat, and per-user client-encrypted memory in the administrator's Google Drive.

## Deploy

1. Enable Google Drive API and Cloud Firestore in a Google Cloud project. Create a Firestore Native database. The service creates its central Drive folder automatically using the administrator's `drive.file` permission.
2. Create a Web OAuth client. Add the exact deployed website origin to Authorized JavaScript origins.
3. Authorize the administrator Google account for Drive using the same OAuth client with offline access and the `drive.file` scope. Store the resulting refresh token securely.
4. Create Secret Manager secrets for `RUMIN_ADMIN_OAUTH_CLIENT_SECRET`, `RUMIN_ADMIN_DRIVE_REFRESH_TOKEN`, and `RUMIN_WEB_GEMINI_API_KEY`.
5. Deploy from the repository root:
```sh
gcloud run deploy rumin-web-platform-api --source backend/web-platform-node --region asia-south1 --service-account YOUR_RUNTIME_SERVICE_ACCOUNT --set-env-vars GOOGLE_CLOUD_PROJECT=YOUR_PROJECT,RUMIN_WEB_GOOGLE_CLIENT_ID=YOUR_WEB_CLIENT_ID,RUMIN_ADMIN_OAUTH_CLIENT_ID=YOUR_WEB_CLIENT_ID,RUMIN_OWNER_EMAILS=owner@example.com,RUMIN_WEB_ORIGINS=https://YOUR_GITHUB_PAGES_ORIGIN --set-secrets RUMIN_ADMIN_OAUTH_CLIENT_SECRET=RUMIN_ADMIN_OAUTH_CLIENT_SECRET:latest,RUMIN_ADMIN_DRIVE_REFRESH_TOKEN=RUMIN_ADMIN_DRIVE_REFRESH_TOKEN:latest,RUMIN_WEB_GEMINI_API_KEY=RUMIN_WEB_GEMINI_API_KEY:latest --allow-unauthenticated
```
6. Set `site/config.js` to the public OAuth client ID and deployed API URL. Do not place any secret in that file.
7. Test Google sign-in, non-owner role, owner role, Gemini chat, encrypted memory save/load and logout before public launch.

## Environment variables

- `RUMIN_WEB_GOOGLE_CLIENT_ID`: OAuth Web client ID (public identifier).
- `RUMIN_OWNER_EMAILS`: comma-separated Owner email allowlist; server-side only.
- `RUMIN_WEB_GEMINI_API_KEY`: Gemini API key in Secret Manager.
- The API creates its own `Rumin AI Central Memory` root folder in the administrator's Drive on first use, so no manually created folder ID is needed. The folder ID is recorded in Firestore.
- `RUMIN_ADMIN_OAUTH_CLIENT_ID`: OAuth client ID used by the administrator Drive refresh token.
- `RUMIN_ADMIN_OAUTH_CLIENT_SECRET`, `RUMIN_ADMIN_DRIVE_REFRESH_TOKEN`: administrator Drive OAuth secrets in Secret Manager.
- `RUMIN_WEB_ORIGINS`: exact comma-separated website origins allowed by CORS.
- `GOOGLE_CLOUD_PROJECT`: project containing Firestore.

The Cloud Run runtime service account needs Firestore access. The administrator Drive is accessed using the separately stored OAuth refresh token. The memory API accepts only an encrypted envelope; the server does not receive the Drive Memory password or plaintext memory. Sessions expire after 12 hours. Chat requests are limited to 60 per user per day (Firestore-backed counter).

This is a deployable first production slice, not an external security audit. Configure quotas, billing alerts, monitoring, OAuth consent/verification, and test restore/revocation behavior before launch.
