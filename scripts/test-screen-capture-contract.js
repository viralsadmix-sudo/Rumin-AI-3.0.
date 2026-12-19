const fs = require('node:fs');
const vm = require('node:vm');
const assert = require('node:assert/strict');

const html = fs.readFileSync('app/src/main/assets/index.html', 'utf8');
const start = html.indexOf('function isScreenCaptureRequest(raw){');
const end = html.indexOf('function isCrossAppTextEntryRequest(raw){', start);
assert.ok(start >= 0 && end > start, 'production screenshot intent detector must exist');
const context = {};
vm.runInNewContext(html.slice(start, end) + '\nthis.detect = isScreenCaptureRequest;', context);

for (const text of [
  'একটা স্ক্রিনশট নাও',
  'এখনকার স্ক্রিনের ছবি তুলে দাও',
  'take a screenshot',
  'screen capture now'
]) assert.equal(context.detect(text), true, 'explicit screenshot request must route: ' + text);
for (const text of [
  'স্ক্রিনশট কীভাবে নিতে হয়?',
  'screenshot কী?',
  'আমার স্ক্রিনে কী লেখা আছে?'
]) assert.equal(context.detect(text), false, 'non-capture request must not capture: ' + text);

assert.match(html, /const TOOLS=\[[\s\S]*?'open_app','list_apps','screenshot'/);
const core = fs.readFileSync('app/src/main/java/com/ruminai/app/AgentCore.kt', 'utf8');
assert.match(core, /"open_app", "list_apps", "screenshot"/);
const main = fs.readFileSync('app/src/main/java/com/ruminai/app/MainActivity.kt', 'utf8');
const actionStart = main.indexOf('if (action == "screenshot") {');
assert.ok(actionStart >= 0);
const action = main.slice(actionStart, actionStart + 2600);
assert.match(action, /captureActionReportScreenshot/);
assert.match(action, /shareActionReportScreenshot/);
assert.match(action, /screenshotCaptured/);
assert.match(action, /screenshotError/);
const service = fs.readFileSync('app/src/main/java/com/ruminai/app/RuminAccessibilityService.kt', 'utf8');
const captureStart = service.indexOf('private fun captureActionReportScreenshot');
assert.ok(captureStart >= 0);
const capture = service.slice(captureStart, captureStart + 4300);
assert.match(capture, /Build\.VERSION\.SDK_INT < 30/);
assert.match(capture, /hasSensitiveEditableField\(\)/);
assert.match(capture, /FileOutputStream\(file\)/);
assert.match(capture, /FileProvider\.getUriForFile/);
assert.match(capture, /SHA-256/);
// Camera and screen-share lifecycle must be controlled through Rumin Agent and
// verified against Android's actual permission/session/frame state.
const cameraStart = html.indexOf('async function startRuminCamera(');
const cameraEnd = html.indexOf('function captureRuminCamera(', cameraStart);
assert.ok(cameraStart >= 0 && cameraEnd > cameraStart, 'Rumin camera lifecycle must be implemented');
const camera = html.slice(cameraStart, cameraEnd);
assert.match(camera, /navigator\.mediaDevices\.getUserMedia/);
assert.match(camera, /facingMode:requestedFacing==='user'\?\{exact:'user'\}/);
assert.match(html, /if\(document\.hidden\)stopRuminCameraFrameStream\(\)/, 'camera frames must stop when the app is backgrounded');
assert.match(html, /setInterval\(sendFrame,1800\)/, 'opt-in live camera frames must be rate-limited');
assert.match(html, /if\(!live\|\|!ruminCameraStream\|\|document\.hidden\|\|ruminCameraFrameInFlight/);

const mainActivitySource = fs.readFileSync('app/src/main/java/com/ruminai/app/MainActivity.kt', 'utf8');
assert.match(mainActivitySource, /if \(RuminLiveVoiceService\.current == null\) return false/, 'screen share must not start without an active Gemini Live receiver');
assert.match(mainActivitySource, /MediaProjectionManager/);
assert.match(mainActivitySource, /createScreenCaptureIntent\(\)/);
assert.match(mainActivitySource, /RuminScreenShareService\.ACTION_START/);
assert.match(mainActivitySource, /RuminScreenShareService\.ACTION_STOP/);
assert.match(mainActivitySource, /isScreenShareActive\(\): Boolean = RuminScreenShareService\.active/);
assert.match(mainActivitySource, /hasScreenShareFrameBeenSent\(\): Boolean = RuminScreenShareService\.firstFrameSubmitted/);

const shareService = fs.readFileSync('app/src/main/java/com/ruminai/app/RuminScreenShareService.kt', 'utf8');
assert.match(shareService, /getMediaProjection\(resultCode, data\)/);
assert.match(shareService, /RuminLiveVoiceService\.current\?\.sendScreenFrame\(jpeg\) == true/);
assert.match(shareService, /if \(sent\) \{[\s\S]*?firstFrameSubmitted = true/);
assert.match(shareService, /if \(RuminLiveVoiceService\.current == null\) \{[\s\S]*?reader\.acquireLatestImage\(\)\?\.close\(\)[\s\S]*?return[\s\S]*?\}/, 'screen capture must retain the consented projection and discard frames during Live reconnects');
assert.doesNotMatch(shareService, /Gemini Live সংযোগ বন্ধ হয়েছে; নিরাপত্তার জন্য স্ক্রিন শেয়ারও বন্ধ করা হচ্ছে/);
assert.doesNotMatch(shareService, /if \(RuminLiveVoiceService\.current == null\) \{[^}]*stopCapture\(\)/, 'temporary Live disconnect must not stop the MediaProjection session');
const live = fs.readFileSync('app/src/main/java/com/ruminai/app/GeminiLiveVoice.kt', 'utf8');
assert.doesNotMatch(live, /stopService\(Intent\(applicationContext, RuminScreenShareService::class\.java\)\)/, 'stopping/restarting Live must not revoke the user-approved screen projection');
assert.match(live, /fun sendScreenFrame\(jpeg: ByteArray\): Boolean/);
assert.match(live, /authoritativeTaskTools = setOf\([\s\S]*?"start_screen_share",[\s\S]*?"stop_screen_share"/);
assert.match(live, /if \(functionName in authoritativeTaskTools\)/, 'Gemini Live must use the Rumin Agent result as canonical status');

assert.match(html, /window\.onLiveToolCall=async\(callId,functionName,argsJson\)=>/);
assert.match(html, /if\(Object\.prototype\.hasOwnProperty\.call\(visualIntents,functionName\)\)[\s\S]*?const result=await agent\(goal\)/, 'Gemini Live visual intents must route through the Rumin Agent planner');
assert.match(html, /screen_share_first_frame_submitted:screenShareFrameSubmitted/);
assert.match(html, /if\(x\.tool==='start_screen_share'&&r\.permission_prompt_requested&&!r\.screen_share_active\)/);
assert.match(html, /awaitingPermission:'screen_share'/);
assert.match(html, /if\(!visualState\.screen_share_active\|\|!visualState\.screen_share_first_frame_submitted\)/);


assert.match(live, /\.put\("responseModalities", JSONArray\(\)\.put\("AUDIO"\)\)/, 'Gemini 3.8 Live must request AUDIO; TEXT is not a supported response modality');
assert.doesNotMatch(live, /responseModalities"\), JSONArray\(\)\.put\(if \(useElevenLabs\) "TEXT"/, 'ElevenLabs must not switch Gemini Live to unsupported TEXT output');
assert.match(live, /\.put\("outputAudioTranscription", JSONObject\(\)\)/, 'Gemini audio output transcription must always be enabled for ElevenLabs TTS');
assert.doesNotMatch(live, /প্রতিটি Live phone command-এর আগে/, 'Live system guidance must not tell Gemini to request Screen Share for ordinary phone commands');
assert.doesNotMatch(html, /Every phone command issued in Gemini Live automatically requests Rumin-owned/, 'ordinary Live phone commands must not force MediaProjection screen sharing');
assert.match(html, /Screen Share is opt-in: ordinary phone commands use the existing Accessibility\/OCR/, 'ordinary commands must retain Accessibility/OCR without starting screen recording');
assert.match(html, /if\(x\.tool==='start_screen_share'&&r\.permission_prompt_requested&&!r\.screen_share_active\)/, 'an explicit screen-share request must still wait for Android consent');
const activity = fs.readFileSync('app/src/main/java/com/ruminai/app/MainActivity.kt', 'utf8');
assert.match(activity, /@JavascriptInterface fun startScreenShare\(\): Boolean[\s\S]*?requestScreenShareConsent\(\)/, 'Rumin screen-share tool must open the Android consent flow without a separate in-app button');
assert.match(activity, /fun stopLiveVoicePreservingScreenShare\(\)[\s\S]*?ACTION_STOP[\s\S]*?লাইভ ভয়েস সাময়িকভাবে বন্ধ/, 'mic toggle must stop Live Voice without stopping the approved screen-share projection');
assert.match(html, /N\.stopLiveVoicePreservingScreenShare\(\)/, 'mic toggle must preserve the approved screen-share session');
assert.match(html, /on\('homeStop',[\s\S]*?N\.stopLiveVoice\(\)/, 'explicit STOP AI must still stop screen sharing for privacy');
assert.match(activity, /screenShareConsent\.launch\(manager\.createScreenCaptureIntent\(\)\)/, 'Android MediaProjection consent must remain explicit');

console.log('Screen capture contract passed.');
