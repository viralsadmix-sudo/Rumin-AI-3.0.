# Rumin Android — temporary private Supabase Memory

This is a private, app-only memory backend for the current Rumin Android testing phase. It does not publish the Rumin website or enable public website accounts.

## Existing project

- Supabase project: `viralsadmix-sudo's Project`
- Project ref: `jzhrngxneitdbzqtxbdn`
- Region: `eu-west-1`
- Organization plan: Free
- Database quota discussed for this Free project: 500 MB, shared with the existing Rumin Wi-Fi SaaS tables (not a separate 500 MB allocation)\n- Database size when this memory table was created: about 13 MB; the new memory table was 16 kB and had 0 rows
- API URL and publishable key are supplied to the Android build as public client configuration. No service-role key is present in the app.

## Storage and access model

- Table: `public.rumin_app_memory`
- One row per Supabase anonymous Auth user / app installation.
- The row stores only the encrypted memory envelope, not readable conversations, saved facts, passwords, or API secrets.
- The app encrypts the complete memory snapshot locally using AES-256-GCM. Its random data key is wrapped with PBKDF2-HMAC-SHA256 (210,000 iterations) using the user's Memory Password.
- The Supabase refresh token is encrypted with Android Keystore before it is saved on the device.
- RLS is enabled. Only the authenticated anonymous user whose `auth.uid()` matches `user_id` can select, insert, update, or delete its own row. The unauthenticated `anon` database role has no table grants.
- The app merges the remote encrypted snapshot with its local snapshot before uploading. Restore applies saved facts, summary, chat history, persistent tasks, agent checkpoint/audit log and supported browser storage back into the app. WorkManager retries network failures and syncs periodically.
- The app snapshot limit is 8 MB; the database envelope limit is 15 MB.

## One-time dashboard setting

Anonymous Auth must be enabled for this private app identity to be created without asking you for Google OAuth or an email/password:

1. Open the Supabase project Dashboard.
2. Go to **Authentication → Sign In / Providers**.
3. Enable **Anonymous** sign-ins and save.

This does not make the memory table public. Anonymous Auth users receive the `authenticated` role, and the table's RLS policies additionally require the JWT `is_anonymous = true` claim and matching `auth.uid()`.

## Use it in Rumin Android

1. Open Rumin → Settings.
2. In **Private Supabase Memory — Automatic Sync**, enter a Memory Password of at least 10 characters.
3. Tap **Central Auto Sync চালু করুন**. The app creates/reuses its private Supabase identity, reads any existing encrypted snapshot, unlocks it with the Memory Password, merges it with local data, and queues the encrypted upload.
4. Use **Supabase Memory Restore** with the same Memory Password to retrieve and merge the saved snapshot.
5. The status line reports pending, syncing, retrying, failed, or last successful sync. A queued operation is not reported as uploaded until Supabase confirms the write.

## Temporary-use limitations

- This anonymous identity is tied to the current app installation. App updates preserve it, but uninstalling the app or clearing its app data can remove the local refresh token and Android Keystore key. The encrypted row then remains in Supabase but this installation may no longer be able to access it.
- This is not yet a multi-device account system. Permanent cross-device identity and the previously planned Google Drive archive can be restored as a later phase.
- Supabase Free projects can pause after inactivity. The project was restored for this work; check that it remains `ACTIVE_HEALTHY` before testing.
- The app does not upload arbitrary files to Supabase. Only the encrypted memory snapshot is stored.
- Before any public release, add abuse controls for anonymous sign-up (such as CAPTCHA/Turnstile), and consider converting the anonymous identity to a permanent authenticated account.

## Schema reference

The matching SQL is tracked in [the base table migration](../supabase/migrations/20261224133915_rumin_app_memory_private_encrypted.sql) and [the restrictive anonymous-only policy migration](../supabase/migrations/20261224135232_rumin_app_memory_anonymous_restrictive_policy.sql). The live table and four RLS policies were applied to the existing project and checked through Supabase database metadata.
