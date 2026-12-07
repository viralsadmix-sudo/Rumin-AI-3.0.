# Rumin Social Agent — Facebook, Instagram and YouTube

## Scope
- Supports user-selected Facebook Personal Profile, Instagram Profile, and YouTube Channel workflows through the signed-in official Android apps.
- Does not switch accounts automatically. The user must identify the intended account/channel and the visible screen must match it.
- Approval-first: each final Post, Story, Comment Reply, DM Reply, or Community Post requires an exact-content preview and a separate native Android approval.
- One approval is scoped to one exact platform/account/target/content tuple. It does not authorize other actions.

## Implemented in this branch
- Device-local drafts now persist platform, action type, exact content, target/account label, status and timestamps.
- Platform/action validation: Facebook supports post, story, comment reply and message reply; Instagram supports post, story, comment reply and DM reply; YouTube supports Community Post and comment reply.
- Dedicated Social Agent UI entries for Facebook, Instagram and YouTube.
- Read-only visible UI workflows for Facebook comments/inbox/insights, Instagram comments/DMs, and YouTube comments/Studio analytics.
- Per-item preview, explicit user approval, native final-action confirmation envelope, duplicate commit protection and post-action visible evidence check.
- Existing generic natural-language planner rules cover the signed-in app UI and require account/target/content verification before the final action.
- Android system document picker handoff is implemented for Instagram image/video posts, Stories and Reels, Facebook image/video posts and Stories, and YouTube video/Shorts uploads. The selected URI is shared only to the matching official app package with a read grant.
- This is a user-mediated handoff, not an API publisher: Rumin opens the official app's receive/compose flow and the user must review metadata and tap the platform's final Publish/Upload action. Whether each app/version accepts the intent and opens the desired composer must be physically verified.
- YouTube Shorts classification is decided by YouTube from the uploaded video's current eligibility rules; selecting “Shorts Upload” does not force a Short or bypass YouTube's requirements.
- Media handoff does not claim upload completion. It only confirms that Android accepted the handoff request; actual upload/publish success must be read back from the official app/channel.

## API integration requirements before unattended/verified API execution
- Instagram API access is limited to Professional accounts (Business/Creator); consumer/personal accounts are not supported by the documented publishing API. Publishing, comment management and messaging require separate Meta app permissions, user consent and any applicable App Review. Messaging is constrained by Meta's conversation policy/window.
- Instagram Login exposes the newer business permissions: instagram_business_basic, instagram_business_content_publishing, instagram_business_manage_comments, instagram_business_manage_messages. Facebook Login-based flows require a linked Page and the corresponding instagram_* and pages_* permissions. The account type and login route must be selected before OAuth is implemented.
- Facebook Graph API publishing through the Page Feed endpoint is for Pages and requires a Page access token and Page tasks/permissions. It is not a supported personal-profile publishing endpoint; the existing Facebook Personal Profile workflow therefore remains an official-app UI workflow.
- YouTube Data API upload requires a Google OAuth 2.0 user grant and the youtube.upload scope; resumable upload should be used. Comment replies use comments.insert with youtube.force-ssl. The current Android intent handoff is an interim user-mediated route, not a replacement for OAuth/API upload and post-upload verification.
- No provider credentials, Meta App ID, Google OAuth client ID, verified redirect configuration, App Review approval or backend token vault are present in this repository. Do not hardcode access tokens or client secrets in the APK. Add OAuth only after these are provisioned and token storage/revocation is designed.

## Platform constraints
- Facebook Personal Profile only for Facebook-specific profile workflows; no Page/Group publishing.
- Instagram and YouTube operate only on the active signed-in Profile/Channel visible in the official app. The user-supplied account/channel identity must match the UI.
- YouTube text post means Community Post; this draft composer does not upload a video or Short.
- Story/Post media attachment, video upload, YouTube Shorts upload, some comment thread navigation, and some inbox screens depend on current app UI and may require user interaction.
- No API-based publishing, OAuth token collection, credential collection, CAPTCHA/2FA bypass, or unattended background publishing.
- If the account, target, composer, exact text, final button or success evidence cannot be verified, the agent must stop and report the limitation. It must never claim success based only on tapping a button.

## Validation
- JavaScript syntax, provider cooldown recovery tests, Social Agent contract tests and Gradle unit/build checks run in GitHub Actions.
- Physical Redmi Note 8 / Android 17 testing is still required for each platform, including account selection, media picker, final approval and visible success verification.
- A CI APK produced by the current validation workflow is debug-signed and is not an update-compatible release APK.
