# Rumin AI 3.0 — Hybrid Universal Launcher

## First implementation milestone

- Keep the existing Rumin AI 3.0 application, package ID, WebView UI, avatar, Live Voice, chat, settings and existing agent tools.
- Add the Android HOME role as an explicit opt-in; the existing LAUNCHER entry point remains available.
- Keep the prior Android Home selectable through Android's system Home settings.
- Add an in-app app drawer backed by launcher activities visible to PackageManager.
- Keep complex tasks in the existing Agent Planner and use local native actions for safe one-step tasks.

## Architecture roadmap

1. Stabilize execution lifecycle, cancellation, timeouts, bounded retries and action verification.
2. Complete the opt-in Hybrid Launcher and installed-app drawer.
3. Expand Android device actions only through supported Android APIs and user-granted permissions.
4. Add a GitHub coding agent using authenticated GitHub APIs and isolated build runners; require review before destructive repository changes or releases.
5. Connect the Windows Companion through authenticated encrypted transport before enabling remote desktop control.
6. Add unified planning, task status, recovery and audit history across Android, GitHub and PC.

## Android constraints

A HOME role does not grant root or system privileges. Protected settings, private app data, secure windows and restricted operations remain subject to Android's permission model. SMS, calls, posting, payments, deletion, release publishing and other sensitive actions require explicit confirmation.

The app drawer only lists apps that expose a launcher activity and are visible to the app under Android package-visibility rules. The user can change the default Home app at any time in Android Settings.
