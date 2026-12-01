# Rumin AI 3.0 — Jarvis Reference Feature Integration

This matrix is based on the user-provided 8m15s Jarvis Android + PC demo video. It separates what the video visibly demonstrates from what is implemented in this Android repository.

## Added in this change

| Capability | Implementation | Limits / user control |
|---|---|---|
| Battery and charging status | Native Android battery broadcast; immediate local command | Reads the device's current battery state |
| Flashlight on/off | CameraManager torch control | Requests CAMERA permission only when first needed; device must have a flash |
| Music playback controls | Android media key events: play/pause, next, previous | Requires a compatible active media session; does not bypass app or lock-screen restrictions |
| Recent notification reading | NotificationListenerService keeps up to 30 recent items in volatile memory | User must enable Notification Access; no notification content is persisted or automatically uploaded |
| Device briefing | Combines battery/charging state with recent notifications | User-triggered only; it is not a scheduled background briefing and does not currently fetch weather |
| Fast spoken/text commands | These actions route directly to native Android tools before the remote planner | Multi-step or ambiguous requests still use the Agent planner |

## Already present in the project

- Gemini Live Voice and Text Voice modes.
- Bengali speech input and Text-to-Speech.
- Android Accessibility service for screen inspection and UI actions.
- Multi-step Agent planner, cancellation path, and reusable local Skill Vault.
- App launchers for YouTube, Facebook, WhatsApp, Instagram, Gmail, Maps, Camera, Browser, Play Store, and ChatGPT.
- Volume, Home/Back/Recents, notification shade, quick settings, Wi-Fi/Bluetooth settings, alarms, timers, dialer, and message composer.
- Safe communication behavior: Rumin opens the dialer or message draft; the user completes the call or Send action.

## Shown in the reference video but not yet fully implemented here

| Capability | Current status | Work still required |
|---|---|---|
| Read email/WhatsApp/Instagram updates | Partial: recent Android notifications can be read after Notification Access is enabled | App-specific filtering, grouping, duplicate removal, privacy controls, and a polished briefing view |
| Weather in daily briefing | Not implemented | Location consent, weather source, cache, and error handling |
| Scheduled proactive morning briefing | Not implemented | User-configurable schedule, Android background-work constraints, and opt-in notification/voice behavior |
| Always-on “Jarvis” wake word | Not implemented | On-device wake-word engine, foreground microphone service, battery/thermal testing, and explicit opt-in. The reference video itself shows Wake word off |
| PC task handoff and website generation | Not integrated in this Android repository | A verified PC Companion API contract, authenticated pairing, encrypted transport, task queue, progress/cancel, and result/preview return path |
| PC OCR and Windows UI Automation | Not implemented in this Android repository | PC-side companion implementation and end-to-end testing on a real Windows machine |
| Full inbox/message history access | Not implemented | Prefer supported notification summaries or explicit app integrations; Android permissions alone do not grant unrestricted access to other apps' private databases |

## Privacy and safety rules

- Notification content stays in a bounded in-memory buffer on the phone. It is sent to an AI provider only when the user explicitly asks Rumin to summarize/read it as part of a task.
- Notification Access and Camera permission are user-granted Android special/runtime permissions; Rumin cannot silently enable them.
- Calls, SMS sending, payments, posting/sharing, and destructive actions require explicit confirmation or remain user-completed.
- Do not claim an action succeeded until the native result and available screen evidence support it.

## Validation still required

- Build with the repository's GitHub Actions workflow.
- Install a release-signed APK on the target Redmi Note 8 / Android version.
- Test flashlight permission grant/deny, battery readout, active/no-active media session, Notification Access off/on, notification privacy, Live Voice stop/start, and task cancellation.
- Verify that the existing UI, avatar, settings, chat history, provider keys, and release-signing continuity are unchanged.
