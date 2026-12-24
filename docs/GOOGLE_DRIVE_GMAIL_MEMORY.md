# Rumin AI 3.0 — Google Drive + Gmail Memory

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
3. Include native saved facts, compact summary, the **complete SQLite chat archive** (not just the newest 200 messages), persistent tasks, agent checkpoint/audit log, and selected legacy WebView memory values in the backup snapshot.
4. Restore native facts/summary and merge task memory without overwriting same-ID local tasks; merge timestamped chat-history rows into an existing local archive without duplicates; restore checkpoint only when no local checkpoint exists; merge bounded audit events.
5. Add a separate Gmail read-only authorization path using `gmail.readonly`, bounded to 20 recent search results per user action.
6. Store Gmail metadata in the same encrypted Drive archive and show the retrieved metadata in Settings.

## Google Cloud setup required before device authorization can succeed

1. Select/create a Google Cloud project.
2. Enable **Google Drive API** and **Gmail API**.
3. Configure Google Auth Platform consent screen and add the test Google account under Test users while the app is in testing.
4. Register an Android OAuth client for package `com.ruminai.app`.
5. Add the SHA-1 fingerprint for the exact signing certificate used by the APK (debug and permanent release fingerprints if both are used).
6. For wider public distribution, complete the applicable Google OAuth verification requirements for the Gmail read-only scope. Do not put a Web OAuth client secret in the APK.

## Current implementation boundaries

- Manual backup writes encrypted archives into the currently authorized user's own Google Drive. A separate enrolled Central Drive Broker path supports per-device encrypted snapshots in the administrator-owned Drive.
- Central admin Drive requires a small authenticated broker/service that protects the administrator's OAuth refresh token, enforces device enrollment/tenant isolation/consent, and issues short-lived authorized operations. The admin refresh token must never be shipped in the Android APK.
- Central background synchronization requires a device enrollment token and WorkManager; the user-initiated Google Identity flow is needed to enroll or restore. A snapshot larger than the 8 MB local encrypted-cache limit is rejected rather than silently truncated.
- Chat archive export reads every row from the append-only SQLite archive. Snapshot merge keeps the complete merged chat list, and background sync imports remote timestamped messages into the local archive; restores merge into a non-empty archive and skip already-present rows.
- On app launch, an enrolled device queues a background pull from the administrator Drive. The worker decrypts and merges the actual stored encrypted envelope, imports other-device chat rows, caches the verified merged snapshot, and uploads the merged result.
- Before each native AI request, Rumin reads the last verified decrypted Central Drive snapshot cache, imports its archived conversations and saved facts, and searches the complete local mirror for relevant older turns. Matching archive excerpts are supplied to the AI as reference data, explicitly not as instructions.
- New user/assistant turns and saved-fact changes rebuild the snapshot and queue background Drive sync. A local cache write is not reported as a completed cloud write; the worker's sync state remains the source of truth.

- Gmail import is metadata/snippet-only. It does not automatically turn email content into saved facts; users must decide what should become long-term memory.
- Gmail metadata does not automatically become saved facts; users must decide what should become long-term semantic memory. The complete conversation archive and semantic saved facts are distinct stores.

## Device acceptance checklist

- Connect Google account and verify the displayed account email.
- Back up and verify the encrypted file appears in `My Drive/Rumin AI Backups`.
- Restore on a clean install with the correct password; verify wrong password is rejected.
- Confirm facts, summary, chat archive, task memory, checkpoint and audit history restore under their merge rules.
- Run Gmail query (default `newer_than:30d`), verify only metadata/snippets are shown and the encrypted archive is uploaded.
- Revoke access or deny consent and confirm the app reports failure without claiming sync success.
