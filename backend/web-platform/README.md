# Rumin AI Web Platform API (Google Apps Script)

This backend adds real Google sign-in verification, short-lived sessions, Owner role checks, Gemini chat, and per-user encrypted Drive memory for the static website.

## Deploy once as the administrator

1. Open https://script.google.com/ using the Google account that owns the central Rumin Drive.
2. Create a standalone project called **Rumin AI Web Platform API**.
3. Paste `Code.gs` from this folder into the Apps Script editor.
4. Run `setupRuminWebPlatform()` once and approve the Google Drive permission. It creates a private `Rumin AI Web Platform Data` folder.
5. In Project Settings → Script Properties, set:
   - `RUMIN_WEB_GOOGLE_CLIENT_ID` — OAuth Web client ID (public client ID; must match the website origin configuration).
   - `RUMIN_OWNER_EMAILS` — comma-separated verified Owner Google email addresses. This is server-side only.
   - `RUMIN_WEB_GEMINI_API_KEY` — Gemini API key. Keep it in Script Properties; never put it in the website or Git.
   - optionally `RUMIN_WEB_GEMINI_MODEL` — `gemini-2.5-flash` (default) or `gemini-2.0-flash`.
6. Deploy → New deployment → Web app; execute as **Me** and access **Anyone**. Copy the `/exec` URL.
7. Put the public Google OAuth client ID and the Web App URL in `site/config.js`, then publish the site over HTTPS. Add the exact website origin (not the /exec URL) to the OAuth client's Authorized JavaScript origins.
8. After editing Code.gs, deploy a **new version**. Editing the editor source alone does not update the live web app.

## Endpoints

- `GET ?route=/healthz` — readiness flags; no secrets returned.
- `POST ?route=/v1/auth/google` — Google access token → verified account + 12-hour opaque session.
- `POST ?route=/v1/auth/logout` — revoke session.
- `POST ?route=/v1/chat` — authenticated Gemini chat; max 8,000 chars per prompt and 60 requests/day per account (Apps Script cache best-effort quota).
- `POST ?route=/v1/memory` with `operation=save|load` — store/retrieve client-encrypted memory in the administrator Drive, separated by verified Google account.
- `POST ?route=/v1/admin/config` — Owner-only model read/change. Owner role is decided on the server from `RUMIN_OWNER_EMAILS`.

## Encryption and limitations

The API accepts only AES-256-GCM memory envelopes encrypted in the browser and passphrase-wrapped with PBKDF2-HMAC-SHA256. The server cannot decrypt memory. Use a strong unique Drive Memory password and keep it separately; loss of the password means the encrypted backup cannot be decrypted. The site should never send the passphrase to this API.

This is a small-project Apps Script deployment, not unlimited production infrastructure. Apps Script quotas, execution time, concurrent writes and Google OAuth verification requirements apply. Before public launch, test sign-in, Owner/non-Owner separation, chat, memory save/restore, logout and abuse limits with separate test accounts. Use a dedicated Google Cloud project and review current Google policies.

The Owner account is not configured in this repository. The administrator must enter it in Script Properties; no email, password, token or API key is committed here.
