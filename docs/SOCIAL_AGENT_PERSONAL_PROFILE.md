# Rumin Social Agent — Personal Facebook Profile

## Scope
- Personal Facebook Profile only. This module must not switch to or publish on Pages, Groups, or other profiles.
- Approval-first: every post, Story, comment reply, or message must be previewed with its exact content and destination before a separate user approval.
- One approval is scoped to one exact item. It does not authorize other posts, replies, messages, likes, deletes, audience changes, tags, or cross-posting.

## Current implementation in this branch
- Adds a device-local draft queue for text posts and text-only Story copy.
- Adds an Actions tile named Social Agent.
- Adds preview-and-approval UI for a saved post/Story draft before starting the existing Android screen-aware Agent.
- Adds read-only workflows for visible comments, reply drafting, Inbox reading, and visible Insights.
- Stores the exact reply target with each comment/message reply draft.
- Records draft lifecycle states: draft, approved, in_progress, verified_published, failed.
- Requires the exact approved content to be visible in returned Facebook screen evidence before marking a task verified.
- Does not automatically claim success; verified_published is set only when the Agent returns both ok=true and verified=true.

## Important platform limits
Meta does not provide a general-purpose API for third-party apps to fully manage a personal Facebook Profile. This branch therefore uses the existing on-device Accessibility/UI Agent where the Facebook app visibly exposes an action. UI automation may still be blocked by app version, account state, privacy settings, CAPTCHA, media picker, or unsupported screens. It must stop rather than bypass those controls.
- Story media selection is not implemented in this first slice; the user must select photo/video in Facebook.
- Personal Profile comment and Inbox reading is limited to content visibly exposed in the signed-in Facebook app.
- No background polling or unattended publishing is implemented.
- No credentials, Facebook password, cookies, or session tokens are collected.

## Current release readiness
This is an approval-first integration slice, not a claim that every Facebook personal-profile feature is complete. Text drafts and target-bound reply drafts are supported. Photo/video attachment selection, robust comment-thread targeting, Story publish verification, background monitoring, and full profile insights remain dependent on the Facebook UI and require physical-device testing. Unsupported actions must stop safely.

## Validation still required
- JavaScript syntax and Agent regression tests in GitHub Actions.
- Kotlin unit tests and Android release/debug assembly in GitHub Actions.
- Physical Redmi Note 8 / Android 17 test for Facebook app UI, media selection, visible comment reading, and per-item confirmation.
- Do not create/install a release APK until CI passes and the user reviews the behavior.
