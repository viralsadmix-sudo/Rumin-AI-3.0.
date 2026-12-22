const fs = require('fs');
const assert = require('assert');

const activity = fs.readFileSync('app/src/main/java/com/ruminai/app/MainActivity.kt', 'utf8');
const manifest = fs.readFileSync('app/src/main/AndroidManifest.xml', 'utf8');
const live = fs.readFileSync('app/src/main/java/com/ruminai/app/GeminiLiveVoice.kt', 'utf8');
const html = fs.readFileSync('app/src/main/assets/index.html', 'utf8');

assert.doesNotMatch(activity, /RuminScreenShareService|MediaProjectionManager|startScreenShare\(/,
  'Screen Share native entry points must be removed');
assert.doesNotMatch(manifest, /FOREGROUND_SERVICE_MEDIA_PROJECTION|RuminScreenShareService/,
  'Screen Share foreground service and permission must be disabled');
assert.match(activity, /fun stopLiveVoice\(\)[\s\S]*?RuminLiveVoiceService\.ACTION_STOP/,
  'Live Voice must remain independently stoppable');
assert.match(activity, /fun stopLiveVoicePreservingScreenShare\(\)[\s\S]*?stopLiveVoice\(\)/,
  'legacy mic-toggle bridge must now stop Live Voice without retaining any capture service');

assert.match(live, /modelName = "models\/gemini-4-live"/,
  'Live Voice should use the current Gemini 4 Live model');
assert.doesNotMatch(live, /gemini-live-2\.5-flash-native-audio|start_screen_share|stop_screen_share|MediaProjection/,
  'Live Voice must not depend on retired model fallback or Screen Share tools');

assert.doesNotMatch(html, /start_screen_share|stop_screen_share|MediaProjection|screen_share_active|Screen Share-এর Android অনুমতি/,
  'Screen Share must be absent from UI, tools, and task recovery');
assert.match(html, /inspect_screen/,
  'ordinary screen understanding must continue through Accessibility/OCR');
assert.match(html, /এই সংস্করণে Screen Share উপলভ্য নয়। স্ক্রিনের দৃশ্যমান লেখা পড়তে Android Accessibility\/OCR-এর inspect_screen ব্যবহার করতে হবে।/,
  'Agent planner must state that Screen Share is unavailable and direct screen reading to Accessibility/OCR');

console.log('Screen Share disabled and Gemini Live Voice contract checks passed.');
