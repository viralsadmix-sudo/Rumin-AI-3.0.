const assert = require('node:assert/strict');
const fs = require('node:fs');
const read = path => fs.readFileSync(path, 'utf8');

const manifest = read('app/src/main/AndroidManifest.xml');
const activity = read('app/src/main/java/com/ruminai/app/MainActivity.kt');
const service = read('app/src/main/java/com/ruminai/app/RuminLiveVoiceService.kt');
const capture = read('app/src/main/java/com/ruminai/app/RuminScreenShareCapture.kt');
const live = read('app/src/main/java/com/ruminai/app/GeminiLiveVoice.kt');
const html = read('app/src/main/assets/index.html');
const policyTest = read('app/src/test/java/com/ruminai/app/RuminScreenSharePolicyTest.kt');

assert.match(manifest, /FOREGROUND_SERVICE_MEDIA_PROJECTION/, 'MediaProjection foreground permission must be declared');
assert.match(manifest, /foregroundServiceType="microphone\|mediaProjection"/, 'Live Voice service must declare both foreground service types');
assert.match(activity, /createScreenCaptureIntent\(\)/, 'Screen sharing must use Android system consent');
assert.match(activity, /screenShareConsentLauncher\.launch/, 'Consent launcher must be called from the Activity');
assert.match(activity, /EXTRA_SCREEN_SHARE_RESULT_DATA/, 'The one-time consent result must be passed to the foreground service');
assert.match(activity, /fun getAgentCapabilities\(\): String/, 'Planner must receive actual Android capabilities');
assert.match(service, /getParcelableExtra<Intent>\(EXTRA_SCREEN_SHARE_RESULT_DATA\)/, 'Service must consume the user-approved projection token');
assert.match(service, /FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION/, 'Service must promote to the MediaProjection foreground type');
assert.match(service, /ACTION_START_SCREEN_SHARE[\s\S]*?return START_NOT_STICKY/, 'One-use MediaProjection consent tokens must never be redelivered after process death');
assert.match(service, /stopScreenShare\("Live Voice বন্ধ হওয়ায় Screen Share-ও বন্ধ হয়েছে।"\)/, 'Stopping Live Voice must also stop screen capture');
assert.match(service, /fun isLiveVoiceReady\(\): Boolean = liveSession\?\.isReady\(\) == true/, 'Screen sharing must require an established Live Voice session');
assert.match(capture, /FRAME_INTERVAL_MS = 1_800L/, 'Screen capture must be rate limited');
assert.match(capture, /MAX_DIMENSION = 720/, 'Screen frames must be downscaled');
assert.match(capture, /MAX_FRAME_BYTES = 900_000/, 'Screen frames must be size bounded');
assert.match(capture, /MediaProjectionManager/, 'Capture must use Android MediaProjection');
assert.match(capture, /Bitmap\.CompressFormat\.JPEG/, 'Frames must be JPEG encoded');
assert.match(live, /"start_live_screen_share", "stop_live_screen_share"/, 'Gemini Live must expose start and stop tools');
assert.match(live, /fun isReady\(\): Boolean = active\.get\(\) && setupDone/, 'Live Voice readiness must be verifiable');
assert.match(html, /functionName==='start_live_screen_share'\|\|functionName==='stop_live_screen_share'/, 'Live Voice tool calls must reach the native screen-share bridge');
assert.match(html, /if\(r&&r\.pending\)/, 'Agent execution must pause while Android consent is pending');
assert.match(html, /pending:requested\?'android_consent'/, 'Consent request must be reported as pending, not completed');
assert.match(policyTest, /throttlesFramesToConfiguredInterval/, 'Frame throttling must have a JVM regression test');

process.stdout.write('PASS: Android consent, MediaProjection lifecycle, Live Voice wiring, bounded frames and Agent pending-state contract.\n');
