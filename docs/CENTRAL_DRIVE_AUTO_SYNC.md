# Rumin AI — Admin Central Drive and Automatic Memory Sync

## Implemented source code

- Android uses a user-authorized Google account to enroll an installation with the broker.
- The broker verifies the Google account through Google's UserInfo endpoint and issues a random per-installation bearer token.
- The Android app stores that token encrypted with an Android Keystore AES-256-GCM key.
- A random AES-256 data key encrypts each memory snapshot on the device. The data key is wrapped by a user-supplied PBKDF2-HMAC-SHA256 passphrase; the passphrase is never saved.
- The encrypted envelope is uploaded to the administrator-owned Google Drive. The broker sees only ciphertext and a wrapped key.
- Firestore stores the SHA-256 hash of each installation token, a hash of the Google subject, verified email, installation ID, and revocation metadata. Plain sync tokens are never stored in Firestore.
- WorkManager schedules a six-hour periodic sync when the device is online. WebView memory changes are debounced and cached encrypted locally, then queued for upload. Duplicate snapshots are skipped by SHA-256 hash.
- A new device can enroll with the same Google account and restore by entering the original Memory Recovery Password.
- The user can revoke an installation's token from Settings; the app only reports revocation success after the server confirms it.

## Admin deployment is still required

This repository change does not deploy or configure Google Cloud on the user's behalf. Before the feature can work:

1. Create a Google Cloud project.
2. Enable Google Drive API and Cloud Firestore; create a Firestore Native-mode database.
3. Create a Web OAuth client and obtain the admin account's offline refresh token for `drive.file`.
4. Create the `Rumin AI Central Memory` root folder using the same OAuth app and note its folder ID.
5. Store OAuth client secret and refresh token in Secret Manager.
6. Deploy `backend/central-drive-broker` to Cloud Run and configure the environment variables described in its README.
7. Set `RUMIN_CENTRAL_BROKER_URL` as a GitHub Actions secret/variable for the Android build, then rebuild the APK.
8. Register the Android OAuth client with package `com.ruminai.app` and the exact release-signing SHA-1; enable Google Identity authorization for the user accounts.

## Operational boundaries

- The Android build intentionally has an empty broker URL unless `RUMIN_CENTRAL_BROKER_URL` is supplied at build time. It will not pretend that central sync is live before deployment.
- WorkManager runs periodically (six-hour interval) and after locally cached changes while online. Android battery optimization and vendor background restrictions may delay execution; the OS does not guarantee an exact sync time.
- The broker currently keeps one latest encrypted archive per Google account, with separate account folders. It does not yet provide historical version retention, admin dashboard, account deletion workflow, or multi-admin roles.
- The first enrollment is user initiated. If a device token is revoked, the user must re-enroll.
- A new phone needs the original recovery password. If that password is lost, the encrypted archive cannot be decrypted.
- Gmail remains separate and user-authorized; only the metadata/snippets already collected by the Gmail importer can be part of a memory snapshot. The broker itself never accesses Gmail.
- CI tests validate broker syntax/envelope shape and Android compilation; live Cloud Run, Drive API, OAuth consent, and physical-device background tests require the admin configuration and device.
