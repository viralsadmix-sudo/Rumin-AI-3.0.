const assert = require('node:assert/strict');
const fs = require('node:fs');
const read = path => fs.readFileSync(path, 'utf8');

const manifest = read('app/src/main/AndroidManifest.xml');
const activity = read('app/src/main/java/com/ruminai/app/MainActivity.kt');
const service = read('app/src/main/java/com/ruminai/app/RuminLiveVoiceService.kt');
const live = read('app/src/main/java/com/ruminai/app/GeminiLiveVoice.kt');
const html = read('app/src/main/assets/index.html');

assert.doesNotMatch(manifest, /FOREGROUND_SERVICE_MEDIA_PROJECTION/, 'Disabled Screen Share must not request MediaProjection foreground permission');
assert.doesNotMatch(manifest, /microphone\\|mediaProjection/, 'Live Voice service must not advertise MediaProjection capability');
assert.doesNotMatch(activity, /createScreenCaptureIntent|screenShareConsentLauncher|startLiveScreenShare|stopLiveScreenShare/, 'Activity must not expose a Screen Share consent launcher or bridge');
assert.doesNotMatch(service, /ACTION_START_SCREEN_SHARE|ACTION_STOP_SCREEN_SHARE|RuminScreenShareCapture|MediaProjection/, 'Live Voice service must not start or stream screen capture');
assert.match(service, /fun sendCameraFrame\\(jpeg: ByteArray\\)/, 'Live camera frame forwarding must remain available; it is not Screen Share');
assert.doesNotMatch(live, /start_live_screen_share|stop_live_screen_share/, 'Gemini Live must not expose disabled Screen Share tools');
assert.doesNotMatch(html, /start_live_screen_share|stop_live_screen_share|startLiveScreenShare|stopLiveScreenShare|screenShareConsentPending/, 'Agent Planner and JavaScript must not advertise or route disabled Screen Share');
assert.match(html, /স্ক্রিন শেয়ার এই সংস্করণে উপলভ্য নয়|স্ক্রিনের দৃশ্যমান লেখা পড়তে/, 'Agent instructions must state that Screen Share is unavailable and direct to Accessibility/OCR');

process.stdout.write('PASS: Screen Share is disabled consistently across Android, Live Voice and Agent tool routing.\n');
