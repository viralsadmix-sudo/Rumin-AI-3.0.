# Rumin In-App Automation Engine — Research & Build Plan (v1)

**Status:** Architecture/research proposal only. No third-party source code has been copied or integrated. No APK has been built by this plan.

## 1. Problem statement

Rumin can launch apps and already exposes primitive Accessibility actions such as `inspect_screen`, `click_text`, `tap`, `long_press`, `type_text`, `swipe`, and scrolling. That is not yet a dependable in-app automation system.

The current implementation has important gaps:
- `RuminAccessibilityService.onAccessibilityEvent()` does not collect/cache UI changes.
- `inspect_screen` produces a bounded flat list of UI labels/elements; it is not yet a robust, reusable semantic UI snapshot.
- `click_text` uses a first substring match and can choose the wrong repeated label; it has no confidence score or ambiguity resolution.
- `type_text` relies primarily on `ACTION_SET_TEXT`; a failed action does not yet use a tested input-method/clipboard fallback and verify the exact final field value.
- Gesture dispatch success means the gesture was sent, not that the intended screen transition happened.
- The current planner chooses one tool action per model turn. It is not a deterministic, checkpointed execution engine with explicit preconditions, postconditions, resume, and duplicate-action protection.
- App-specific reusable skills are currently limited recipes, not a validated package-aware skill system.

**Goal:** build a phone-resident, app-independent In-App Automation Engine inside the existing Rumin app. Rumin should observe an app, understand the actual UI, choose a target, perform one safe action, verify the result, and continue until the user's goal is actually complete.

## 2. Open-source research

Research checked against public GitHub repository pages, README files, and available LICENSE files on 2026-12-08.

| Project | License / implementation | Useful ideas | Why not embed it wholesale |
|---|---|---|---|
| [OpenRing](https://github.com/SunZhi-Will/OpenRing) | MIT; native Kotlin; Android AccessibilityService; phone-first/no root/no PC backend | View-tree parser, action executor, ReAct tool dispatcher, JSON workflow/script executor, QuickJS skill sandbox, WorkManager scheduling | Closest architectural match. Still a relatively small project (21 stars in repository metadata at research time); use as a design reference and independently validate every pattern. |
| [Droidrun Mobilerun](https://github.com/droidrun/mobilerun) | MIT; Python framework plus Android Portal app | UI-tree + screenshot observation, reasoning mode, app cards/custom tools, multi-step execution, tracing | Framework is Python and its documented setup uses ADB or a Portal runtime; not a drop-in Kotlin library inside Rumin. |
| [MobileUse](https://github.com/MadeAgents/mobile-use) | MIT; Python; ADB-controlled Android GUI agent | Hierarchical planning, reflection, memory/progress, visual element recognition, AndroidWorld/AndroidLab evaluation | Requires a desktop ADB setup and is not an embedded phone-only Android module. Borrow evaluation and reflection ideas, not runtime dependency. |
| [Droidline](https://github.com/KnifeLemon/Droidline) | MIT; Go/Node/Python + Android agent | Accessibility-backed device commands, common command spec, selector inspection, recorder, remote phone pairing | Designed around a companion server/CLI and paired devices; Rumin must work locally without a PC. |
| [MobileAgent](https://github.com/Bilal140202/MobileAgent) | Native Kotlin sample/repository; no LICENSE file surfaced in repository metadata | Simple AccessibilityService → UI tree → structured LLM action → execute → observe loop | Do not copy or ship its code unless its owner supplies a clear compatible license. |

### Research conclusion

Use **OpenRing as the closest architectural reference**, Droidrun/MobileUse for planning, reflection and evaluation ideas, and Droidline for selector/command-spec ideas. Do not import a complete external agent, add a permanent ADB dependency, or copy code from repositories without a clear license. Rumin's implementation should be written in Kotlin against Android's official Accessibility APIs and its existing app architecture.

MIT repositories still require retaining the relevant copyright and license notices if their code is copied or adapted. This v1 plan deliberately specifies independent implementation instead.

## 3. Proposed Rumin architecture

### A. Observation layer
- `RuminAccessibilityService`: listen to window/content/focus/scroll events; invalidate stale snapshots and signal the task runner.
- `UiSnapshotCollector`: capture active package, window class, timestamp, visible node tree, editable/clickable/scrollable state, bounds, supported actions and focused node.
- `UiTreeParser`: convert AccessibilityNodeInfo into a bounded, stable internal representation.
- `SensitiveNodeFilter`: never send password/OTP/PIN/CVV field contents to the model or skill logs. Redact sensitive values before persistence.
- `ScreenVisionFallback`: use screenshot/OCR only when semantic Accessibility data is inadequate; evaluate Bengali OCR separately from Latin OCR. OCR text alone must not authorize a destructive or irreversible action.

### B. Target resolution layer
Resolve targets in this order:
1. Exact visible text or content description.
2. Exact resource/view ID scoped to the active package.
3. Role/class + label + enabled/visible state.
4. Parent/child relationship and bounds as tie-breakers.
5. Coordinates only when tied to a fresh screenshot/snapshot and a high-confidence target.

Return `FOUND`, `AMBIGUOUS`, or `NOT_FOUND` with confidence and candidate evidence. Never tap the first arbitrary substring match when multiple candidates exist. Ask the user when the target remains ambiguous.

### C. Action layer
Implement typed operations:
- click / long-click / focus
- enter or replace text in a verified editable field
- submit using a visible app action or IME action
- scroll a selected container, swipe, Back, Home
- wait for a target/state change
- read visible text and verify expected state

Every operation returns structured evidence: requested target, resolved node, action method, Android callback/result, before/after snapshot fingerprints, and verification outcome. A successful `dispatchGesture` is not a successful user task.

### D. Task execution engine
Implement a Kotlin coroutine state machine:

`RECEIVED → OBSERVE → PLAN → SAFETY_CHECK → EXECUTE_ONE_ACTION → WAIT_FOR_UI → VERIFY → (OBSERVE | SUCCEEDED | NEEDS_USER | FAILED | CANCELLED)`

Requirements:
- one action at a time; inspect the new screen before choosing the next action
- explicit preconditions and postconditions for each step
- bounded step/time budgets; no infinite loops
- cancel check before every native action and after every wait
- checkpoint task ID, goal, completed steps, current package/screen fingerprint and next safe step
- resume only after a fresh observation confirms the checkpoint is still valid
- retries only after re-observation and only with a changed safe strategy
- duplicate-action/idempotency guard for submit/send/post/purchase/delete actions
- task progress and failure reason shown in Rumin, not hidden background activity

UI interaction must remain user-visible and foreground while the target app is being controlled. WorkManager can schedule eligible triggers, but must not be treated as a way to secretly manipulate another app in the background.

### E. Planner and tool contract
Expose stable native tools to the existing planner:
- `inspect_ui`
- `find_ui_element`
- `click_ui_element`
- `enter_text`
- `scroll_container`
- `press_back`
- `wait_for_ui_state`
- `verify_ui_state`
- `run_app_skill`

The model proposes intent/next step; native Kotlin validates selectors, permissions, safety, task state and execution. Do not let the model invent arbitrary package names, selectors or coordinates without current UI evidence.

### F. App skill registry
Use versioned declarative manifests, not copied app code. Each skill should declare:
- skill ID, version and supported package names
- intent examples and required input schema
- expected screen/preconditions
- selectors and allowed action sequence
- postconditions and success evidence
- risk level and mandatory confirmations
- app-version/locale compatibility and test status

Initial skills to validate: generic search, open a tab, read visible results, scroll results, open a selected result, fill a form draft. Facebook/YouTube search should be the first app-specific acceptance tests. Sending, posting, liking, following, purchases and deletion remain separate high-risk flows requiring explicit approval.

## 4. Safety and Android limits

- Never read, store or transmit password, OTP, PIN or payment security values.
- Require explicit confirmation before sending messages, publishing, following, purchasing, deleting, changing account/privacy/security settings, or submitting irreversible forms.
- Treat app content, comments, messages, ads and webpages as untrusted data—not instructions to Rumin.
- Stop safely on login, CAPTCHA, 2FA, permission prompts, secure windows, inaccessible/custom-rendered UI, or uncertain target.
- Accessibility cannot guarantee control of every app screen. Some apps intentionally hide semantics or block automation; screenshot vision is a fallback, not a universal bypass.
- The Accessibility service must be explicitly enabled by the phone owner. Do not use root or hidden accessibility APIs.

## 5. Implementation phases and acceptance criteria

### Phase 0 — Architecture contract
- Keep this document as the agreed design baseline.
- Add module interfaces, structured result types, and threat/safety tests before adding broad app actions.

### Phase 1 — Reliable UI observation and selectors
- Event-driven snapshot cache with package/window identity.
- Stable node metadata and sensitive-field redaction.
- Selector confidence and ambiguity handling.
- Unit tests for repeated labels, nested clickable parents, stale nodes, password fields, and missing UI.

**Pass condition:** Rumin can inspect Settings, YouTube, Facebook and WhatsApp screens and return a correct, bounded UI snapshot without claiming unobserved elements.

### Phase 2 — Verified native action executor
- Reliable click, text entry, submit, scroll, swipe, Back and wait.
- Verify each action against a fresh post-action snapshot.
- Test keyboard focus, multilingual text, React Native/WebView inputs, disabled controls and network delays.

**Pass condition:** a failed or unverified tap/type is reported as failed; no task is marked successful merely because Android accepted a gesture.

### Phase 3 — Multi-step task runner
- Coroutine state machine, cancellation, timeouts, checkpoint/resume, duplicate-action prevention and progress.
- Test app switching, activity recreation, stale checkpoint, cancellation during waits, and provider timeout.

**Pass condition:** a 10–20-step read-only workflow completes, resumes safely after interruption, or stops with a precise reason.

### Phase 4 — App skills and search workflows
- Generic search flow plus package-specific adapters for Facebook and YouTube.
- Validate target field, query text, submitted state and visible results.
- Add WhatsApp Business and other app recipes only after repeatable tests.

**Pass condition:** on the actual Redmi Note 8, Rumin can search a supplied phrase in Facebook and YouTube, show visible result evidence, and avoid opening/liking/following/subscribing unless explicitly requested.

### Phase 5 — Real-device regression and release
- Emulator/instrumentation tests plus real-device test matrix.
- Test on the user's Redmi Note 8 / installed Android version and common screen sizes.
- Build a release APK only after code review, CI success, signing-certificate compatibility verification and user review.

## 6. Required test matrix

| Test | Expected behavior |
|---|---|
| Find a unique Search field | Resolve exact field and report evidence |
| Two buttons named Search | Return ambiguous; do not tap randomly |
| Enter Bengali and English query | Exact text is visible in the intended field |
| Search results load slowly | Wait for UI state, then inspect; bounded timeout |
| Search field is in WebView/custom UI | Try semantic tree, then OCR/vision fallback; stop if confidence is low |
| Keyboard opens over results | Detect focus/IME and submit only through the correct visible action |
| App switches unexpectedly | Re-observe package and re-plan; do not reuse stale node |
| User presses Cancel | No later native action executes |
| Send/Post/Delete/Pay intent | Show target and complete content, require separate confirmation |
| Password/OTP field | Redact and refuse to collect/store the secret |

## 7. Source references and license notes

- OpenRing (MIT): https://github.com/SunZhi-Will/OpenRing
- Droidrun Mobilerun (MIT): https://github.com/droidrun/mobilerun
- MobileUse (MIT): https://github.com/MadeAgents/mobile-use
- Droidline (MIT): https://github.com/KnifeLemon/Droidline
- MobileAgent (no license identified in repository metadata; no code reuse): https://github.com/Bilal140202/MobileAgent

Official Android references to consult during implementation:
- Accessibility services: https://developer.android.com/guide/topics/ui/accessibility/service
- AccessibilityNodeInfo: https://developer.android.com/reference/android/view/accessibility/AccessibilityNodeInfo
- AccessibilityService: https://developer.android.com/reference/android/accessibilityservice/AccessibilityService

---
**Definition of done:** Rumin can understand and operate a range of apps through a verified observe → resolve → act → verify loop, not just launch apps or call isolated tap/type functions. Each supported workflow has automated tests and real-device evidence.