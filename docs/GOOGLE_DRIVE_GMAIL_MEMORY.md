# Rumin AI 3.0 — Google Drive + Gmail Memory (implementation stage 1)

## User-approved storage policy

- Google Drive is the only durable cloud archive selected for this feature.
- Appwrite is not used.
- Android app-private storage remains the live execution cache/runtime state; it is not treated as the durable cross-install archive.
- Google account access uses Android Google Identity authorization. No Google client secret, service-account key, refresh token, or provider API key is embedded in the APK.
- Gmail access is read-only and user-initiated. The first importer reads message headers (Subject, From, Date) and the short Gmail snippet only. It does not download message bodies or attachments.
- The Gmail metadata archive is encrypted on-device with AES-256-GCM before it is uploaded to Drive. The recovery password is supplied by the user for each operation and is not persisted.

## Current implementation in this branch

1. Add Google Identity authorization dependency and Android 7.0/API 24 minimum required by that dependency.
2. Add encrypted Drive backup/restore using `drive.file` scope and a visible `Rumin AI Backups` folder.
3. Include native saved facts, compact summary, chat history, persistent tasks, agent checkpoint/audit log, and selected legacy WebView memory values in the backup snapshot.
4. Restore native facts/summary and merge task memory without overwriting same-ID local tasks; restore chat history only when the local archive is empty; restore checkpoint only when no local checkpoint exists; merge bounded audit events.
5. Add a separate Gmail read-only authorization path using `gmail.readonly`, bounded to 20 recent search results per user action.
6. Store Gmail metadata in the same encrypted Drive archive and show the retrieved metadata in Settings.

## Google Cloud setup required before device authorization can succeed

1. Select/create a Google Cloud project.
2. Enable **Google Drive API** and **Gmail API**.
3. Configure Google Auth Platform consent screen and add the test Google account under Test users while the app is in testing.
4. Register an Android OAuth client for package `com.ruminai.app`.
5. Add the SHA-1 fingerprint for the exact signing certificate used by the APK (debug and permanent release fingerprints if both are used).
6. For wider public distribution, complete the applicable Google OAuth verification requirements for the Gmail read-only scope. Do not put a Web OAuth client secret in the APK.

## Explicit limitations — not yet production complete

- This stage writes encrypted archives into the currently authorized user's own Google Drive. It is **not yet** the previously proposed single administrator-owned central Drive shared across all Rumin users.
- Central admin Drive requires a small authenticated broker/service that protects the administrator's OAuth refresh token, enforces device enrollment/tenant isolation/consent, and issues short-lived authorized operations. The admin refresh token must never be shipped in the Android APK.
- Automatic background synchronization is not included. The current Google Identity authorization flow is user-initiated; durable background refresh requires the broker or a separately approved secure token lifecycle.
- Gmail import is metadata/snippet-only. It does not automatically turn email content into saved facts; users must decide what should become long-term memory.
- No OAuth project/client, signing SHA-1, live Drive upload/restore, Gmail API request, or Redmi Note 8 device test is claimed by this source change. CI and configured-device validation are required.

## Device acceptance checklist

- Connect Google account and verify the displayed account email.
- Back up and verify the encrypted file appears in `My Drive/Rumin AI Backups`.
- Restore on a clean install with the correct password; verify wrong password is rejected.
- Confirm facts, summary, chat archive, task memory, checkpoint and audit history restore under their merge rules.
- Run Gmail query (default `newer_than:30d`), verify only metadata/snippets are shown and the encrypted archive is uploaded.
- Revoke access or deny consent and confirm the app reports failure without claiming sync success.
