# Rumin AI 3.0 — Universal AI Agent: 10-Capability Completion Plan

Status: implementation baseline and acceptance contract; NOT a completion claim.
Base: main at 0bc8f14c14a127977f537292cf71c9aa07a24ee7 (2026-12-11).

## Operating rules

- Keep Rumin AI 3.0 as the existing Android application; do not create a parallel agent application.
- Reuse existing native Android Action Engine, Accessibility service, screen/OCR path, task memory, provider routing, and WebView bridge. Extend rather than duplicate.
- Never report a task as completed without fresh, task-specific verification evidence.
- Keep message sending, publishing, deletion, payments, and other consequential actions behind explicit user approval.
- Do not type into password, PIN, OTP, or other sensitive fields.
- Preserve current app data and update compatibility. No release APK until code, CI, signing, and regression checks pass.
- CI cannot substitute for Redmi Note 8 / Android 17 real-device acceptance tests.
- Mark a capability COMPLETE only when its code, automated tests, and applicable device acceptance checks pass. Otherwise mark PARTIAL or BLOCKED and state why.

## Ten capability tracks and completion gates

### 1. Universal AI Planner
- Parse Bengali and English requests into a typed, bounded plan with goal, target app, action sequence, required permissions, approval points, timeout, and verification condition.
- Validate tool names and argument schemas; recover malformed output conservatively or fail over without repeating expensive full requests.
- Distinguish chat answers from actions; do not claim an action ran when only a plan was generated.
- Tests: natural-language intent matrix, malformed/unknown tool rejection, timeout, cancellation, and multi-step plan recovery.

### 2. Universal Tool System
- Maintain one authoritative tool registry for native Android actions and supported external integrations.
- Every tool declares schema, permission/approval requirements, timeout, side-effect class, and verification strategy.
- Reject unknown tools, invalid arguments, stale approvals, and unsafe target ambiguity.
- Tests: registry/schema validation, permission denial, duplicate invocation prevention, and tool-result normalization.

### 3. Universal Text Input
- Support accessible editable fields across supported third-party apps using Accessibility set-text/InputConnection/clipboard fallback as appropriate.
- Reacquire and verify the focused editor immediately before insertion; replace selected composer text safely and verify exact inserted content.
- Never conflate text insertion with sending. Sending requires a separate explicit approval and app-specific verified path.
- Tests: Bengali/English text, empty/unsupported/custom editors, focus changes, clipboard restoration, sensitive-field blocking, and exact text verification.
- Device acceptance: WhatsApp, WhatsApp Business, Messenger, IMO, ChatGPT, SMS on Redmi Note 8 / Android 17.

### 4. Screen Agent
- Collect fresh Accessibility tree evidence; use on-device OCR as a read-only fallback when semantic UI is insufficient.
- Screenshot capture/save/share must return verifiable file metadata and handle secure/sensitive screens safely.
- Search and navigation must be grounded in visible controls/results; ambiguous controls fail closed.
- Tests: screen snapshot freshness, OCR empty/low-confidence states, screenshot file existence/hash, search result verification, and no-side-effect search.
- Device acceptance: multiple app screens, Bengali UI text, scrolling, custom editors, and secure screens.

### 5. Long-term Memory
- Keep durable task memory, append-only chat history, and transient execution checkpoints as separate stores with explicit retention/ownership.
- Resume only the same task ID; preserve progress and evidence across process restart.
- Never mark completion without verification evidence; expose pending tasks and allow cancellation/update.
- Tests: migration-once, process restart, concurrent writes, corrupted data recovery, task lifecycle, and no duplicate history imports.

### 6. Background Automation
- Use Android-supported scheduling and notification mechanisms with explicit permission handling, reboot recovery, and battery-optimization limitations disclosed.
- Persist schedule identity and task state; prevent duplicate reminders and duplicate execution.
- Require approval before consequential background actions; reminders may notify but must not silently send/publish.
- Tests: schedule persistence, due-time delivery, reboot/permission denial behavior, cancellation, and duplicate suppression.

### 7. Multi-Model Provider
- Centralize provider selection, per-provider timeout/cooldown, bounded retries, schema validation, and fallback order.
- Separate planner failures from action execution failures; do not rerun completed side effects during provider recovery.
- Avoid exposing API keys in logs or UI; preserve user-configured provider credentials.
- Tests: 429/503/timeout/invalid JSON/invalid key, cooldown, fallback success, all-providers-failed, and no duplicate actions.

### 8. Dynamic Skills and Plugins
- Define versioned skill manifests with input/output schemas, required tools, permission scopes, and test fixtures.
- Load only trusted/allowlisted skills; reject arbitrary downloaded code and prompt-injected tool instructions.
- Provide skill discovery, version compatibility, disable/rollback, and deterministic regression tests.
- Tests: manifest validation, permission enforcement, unknown skill rejection, version mismatch, and safe rollback.

### 9. Execution Logs and Self-Diagnostics
- Record task ID, plan/tool step, timestamps, status, error code, and verification evidence with sensitive content redacted.
- Distinguish dispatched, observed, verified, failed, cancelled, and awaiting-approval states.
- Diagnostics should propose repairs but never silently change permissions, credentials, or perform consequential actions.
- Tests: log redaction, state transitions, evidence linkage, crash recovery, and diagnostics without side effects.

### 10. MCP and Webhooks
- Add an opt-in integration boundary with explicit endpoint allowlists, authentication handling, timeouts, schema validation, and audit logging.
- Keep local Android tools usable when network integrations are unavailable.
- Treat remote tool output as untrusted data; never accept remote instructions that override safety policy or user approval.
- Tests: authenticated/unauthenticated calls, timeout, malformed payload, replay/duplicate event, revoked connection, and offline fallback.

## Verified baseline from repository history (2026-12-11)

- PR #101 was merged to main. Its description reports Accessibility/OCR-grounded screen answers, hardened cross-app text insertion with exact-text verification and sensitive-field blocking, and regression tests. It explicitly says screenshot pixels are not sent to Gemini Vision and real-device testing remains required.
- PR #102 was merged to main. Its description reports append-only SQLite chat history and reuse of the existing persistent task store, with startup pending-task announcement. Compile, migration/process-restart, and Redmi Note 8 / Android 17 checks were still required in its validation section.
- PR #104 is a separate open Draft PR, not part of this base. It adds deterministic in-app search routing with ambiguity guards, visible-result verification, and no-side-effect search. Its CI and device validation were pending in the PR description.
- Existing main code includes the Accessibility service and native bridge; these must be reviewed before changing their contracts.

## Execution order

1. Audit current main source and tests for all ten tracks; produce a file-to-capability map and identify duplicate/partial implementations.
2. Close the high-impact phone execution gaps first: text input, screen evidence/screenshot, in-app search, and verified action lifecycle.
3. Harden planner, tool registry, provider recovery, and cancellation/resume against duplicate side effects.
4. Validate durable memory and background scheduling.
5. Add trusted skill/plugin and MCP/webhook boundaries.
6. Run all CI/regression suites on the final head, review every failed job, then create a signed update APK only from a verified release path.
7. Complete Redmi Note 8 / Android 17 device acceptance. Record any unsupported app-specific controls as limitations, not successes.

## Status ledger

| Capability | Initial status on this branch | Completion evidence required |
|---|---|---|
| Universal AI Planner | PARTIAL / audit required | typed-plan tests, schema recovery, timeout and cancellation tests |
| Universal Tool System | PARTIAL / audit required | registry/schema/permission tests |
| Universal Text Input | PARTIAL / merged code exists | exact-text device tests across target apps |
| Screen Agent | PARTIAL / merged code exists | fresh screen/OCR/screenshot evidence tests and device tests |
| Long-term Memory | PARTIAL / merged foundation exists | migration, restart, resume, and task lifecycle tests |
| Background Automation | NOT VERIFIED | scheduler, notification, reboot, and duplicate-suppression tests |
| Multi-Model Provider | PARTIAL / audit required | provider fault-injection and no-duplicate-action tests |
| Dynamic Skills/Plugins | PARTIAL / audit required | manifest, trust, permission, rollback tests |
| Logs/Self-Diagnostics | PARTIAL / audit required | redaction, state/evidence, crash recovery tests |
| MCP/Webhooks | NOT VERIFIED | security, auth, replay, timeout, and offline tests |

This document is an acceptance contract and implementation tracker. It does not mean any of the ten capabilities is complete.
