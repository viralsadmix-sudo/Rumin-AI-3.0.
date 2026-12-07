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
- Facebook Personal Profile inbox/DM read and reply preparation is explicitly routed to the signed-in Messenger app (`com.facebook.orca`); the Facebook app remains the target for profile posts and comments. The active account and exact conversation must still be checked on-device.
- Read-only visible UI workflows for Facebook comments/inbox/insights, Instagram comments/DMs, and YouTube comments/Studio analytics.
- Per-item preview, explicit user approval, native final-action confirmation envelope, duplicate commit protection and post-action visible evidence check.
- Existing generic natural-language planner rules cover the signed-in app UI and require account/target/content verification before the final action.
- Android system document picker handoff is implemented for Instagram image/video posts, Stories and Reels, Facebook image/video posts and Stories, and YouTube video/Shorts uploads. The selected URI is bound to the exact platform/action pair and shared only to the matching official app package with a read grant.
- Media drafts now require a matching selected file at the approval step. The exact caption/title and target are previewed first; only after explicit approval does Rumin send the file to the official app. A missing or mismatched selection fails closed.
- The handoff status is stored separately from publishing success. Launching an official app never marks a post as published; the user must review metadata and tap the platform's final Publish/Upload action.
- YouTube Shorts classification is decided by YouTube from the uploaded video's current eligibility rules; selecting “Shorts Upload” does not force a Short or bypass YouTube's requirements.
- Media handoff does not claim upload completion. It only confirms that Android accepted the handoff request; actual upload/publish success must be read back from the official app/channel.

## API integration requirements before unattended/verified API execution
- This user selected an Instagram Personal account. Meta's documented Instagram API does not support consumer/personal accounts; therefore no official API-based publishing, comment or DM integration is available for this account type. The current supported route is user-mediated official-app handoff/UI interaction only. Do not suggest silently converting the account or scraping private app interfaces.
- If the owner later changes to a Professional account (Business/Creator), a separate opt-in API integration can be designed with Meta OAuth and required permissions; it is not enabled by this implementation.
- Instagram Login exposes the newer business permissions: instagram_business_basic, instagram_business_content_publishing, instagram_business_manage_comments, instagram_business_manage_messages. Facebook Login-based flows require a linked Page and the corresponding instagram_* and pages_* permissions. The account type and login route must be selected before OAuth is implemented.
- This user selected a Facebook Personal Profile. The supported Graph API Page Feed publishing endpoint publishes as a Page, not as the user's personal profile. Rumin must use the official Facebook app and user-mediated handoff/UI workflow; it must not attempt to publish as a Page or use unsupported profile endpoints.
- YouTube Data API upload requires a Google OAuth 2.0 user grant and the youtube.upload scope; resumable upload should be used. Comment replies use comments.insert with youtube.force-ssl. The current Android intent handoff is an interim user-mediated route, not a replacement for OAuth/API upload and post-upload verification.
- No provider credentials, Meta App ID, Google OAuth client ID, verified redirect configuration, App Review approval or backend token vault are present in this repository. Do not hardcode access tokens or client secrets in the APK. Add OAuth only after these are provisioned and token storage/revocation is designed.

## Platform constraints
- Facebook Personal Profile only for Facebook-specific profile workflows; no Page/Group publishing.
- Instagram and YouTube operate only on the active signed-in Profile/Channel visible in the official app. The user-supplied account/channel identity must match the UI.
- YouTube text post means Community Post; this draft composer does not upload a video or Short.
- Story/Post media attachment, video upload, YouTube Shorts upload, some comment thread navigation, and some inbox screens depend on current app UI and may require user interaction.
- No API-based publishing for the selected Instagram/Facebook personal accounts, no OAuth token collection, credential collection, CAPTCHA/2FA bypass, private API scraping, or unattended background publishing.
- If the account, target, composer, exact text, final button or success evidence cannot be verified, the agent must stop and report the limitation. It must never claim success based only on tapping a button.

## Validation
- JavaScript syntax, provider cooldown recovery tests, Social Agent contract tests and Gradle unit/build checks run in GitHub Actions.
- Physical Redmi Note 8 / Android 17 testing is still required for each platform, including account selection, media picker, final approval and visible success verification.
- A CI APK produced by the current validation workflow is debug-signed and is not an update-compatible release APK.
