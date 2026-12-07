# Rumin AI Google Drive Backup

## What this first version backs up

- Text conversation history (up to the 80 messages retained by the app).
- Voice conversation history (up to the 80 messages retained by the app).
- Saved facts and reusable agent skills held in the WebView local storage.
- Native agent checkpoint and its bounded audit log.

Provider API keys are deliberately excluded. They remain protected by Android Keystore on the device.

The current source does not contain a persistent Rumin reminder/schedule database. Android alarm/timer actions currently open the system Clock UI; they are not a Rumin-owned schedule store. Therefore this backup version does not claim to back up system Clock alarms or reminders.

## Android compatibility\n\nThis Drive authorization build currently requires Android 7.0 (API 24) or newer because the selected Google Play services Auth dependency declares minSdk 24. Devices below Android 7.0 cannot install this build.\n\n## Google Cloud setup required

1. Open Google Cloud Console and create/select a project.
2. Enable **Google Drive API** for that project.
3. Configure the Google Auth Platform consent/branding screen. During testing, add the Google account that will test the app as a test user if the project is in testing mode.
4. Create an **OAuth client ID** of type **Android**:
   - Package name: `com.ruminai.app`
   - SHA-1 certificate fingerprint: add the fingerprint for each signing identity used to install the app (debug and the permanent release keystore).
5. Keep the project in testing until the consent configuration is ready for wider distribution.

The app uses the Google Identity Services Android authorization flow and the `drive.file` scope. It does not embed a Google client secret, service-account key, or Firebase configuration file in the APK. The scope allows the app to create and access the backup files it creates, rather than granting unrestricted access to the user's Drive.

## Using backup and restore

1. Open Rumin AI → Settings → Google Drive — Backup & Restore.
2. Enter a recovery password of at least 10 characters. Keep it somewhere safe; Rumin does not store it.
3. Tap **Google Drive-এ Backup** and approve Google Drive access.
4. Rumin creates a visible `Rumin AI Backups` folder in My Drive and uploads a timestamped encrypted backup.
5. On a new install, use the same Google account and recovery password, then tap **Drive থেকে Restore**.

The payload is encrypted on the device with AES-256-GCM. The encryption key is derived from the recovery password using PBKDF2-HMAC-SHA256 with a random per-backup salt. The recovery password is never uploaded or persisted by the app.

## Current limitations

- Backup/restore is user-initiated in this first version; automatic background sync is not yet implemented.
- Schedules/reminders are not included until Rumin has a durable native schedule store.
- A device-side upload/restore test with the configured OAuth Android client is required before calling the feature production-ready.
