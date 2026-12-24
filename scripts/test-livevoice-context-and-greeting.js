const assert = require('assert');
const vm = require('vm');
const fs = require('fs');
const path = require('path');
const root = path.resolve(__dirname, '..');
const read = p => fs.readFileSync(path.join(root, p), 'utf8');
const html = read('app/src/main/assets/index.html');
const main = read('app/src/main/java/com/ruminai/app/MainActivity.kt');
const service = read('app/src/main/java/com/ruminai/app/RuminLiveVoiceService.kt');
const live = read('app/src/main/java/com/ruminai/app/GeminiLiveVoice.kt');
const store = read('app/src/main/java/com/ruminai/app/RuminChatHistoryStore.kt');
function requireMatch(source, pattern, message) {
  if (!pattern.test(source)) throw new Error(message);
}
function forbidMatch(source, pattern, message) {
  if (pattern.test(source)) throw new Error(message);
}
forbidMatch(html, /add\(['"]আসসালামু আলাইকুম বস! আমি রুমিন AI[\s\S]{0,100}['"]b['"]\)/, 'App/WebView startup must not insert a repeated greeting.');
forbidMatch(html, /কীভাবে সাহায্য করব\?/,'Greeting response must not ask the generic “how can I help?” question.');
requireMatch(html, /reply\('হ্যালো বস, শুনছি[।.]'/,'A user-initiated hello should receive a short acknowledgement.');
requireMatch(html, /function startVoice\(\)[\s\S]{0,180}const key=LS\.get\('rumin_gemini_key',''\)/,'Live Voice must read the Gemini API key through the defined secure-key storage accessor.');
forbidMatch(html, /apiKey\(['"]gemini['"]\)/,'Live Voice must not call an undefined apiKey helper.');
requireMatch(main, /RuminChatHistoryStore\.loadRecent\(this@MainActivity, 30\)/,'Live Voice start must load the durable local conversation archive.');
requireMatch(main, /EXTRA_CONVERSATION_HISTORY/,'MainActivity must pass archived history to the Live Voice service.');
requireMatch(service, /conversationHistory = intent\.getStringExtra\(EXTRA_CONVERSATION_HISTORY\)/,'Live Voice service must retain the restored conversation context.');
requireMatch(service, /conversationHistory\s*,\s*conversationModeInstruction/,'Live Voice session and reconnects must receive both archived context and selected language mode.');
requireMatch(main, /fun sendLiveContextText\(text: String\): Boolean/,'MainActivity must expose a native bridge for returning screen context to Gemini Live.');
requireMatch(main, /@JavascriptInterface fun startLiveVoice\(apiKey: String\)/,'The WebView Live Voice start call must resolve to a real NativeBridge method.');
requireMatch(main, /pendingLiveKey = cleanKey[\s\S]{0,500}startLiveVoiceInternal\(cleanKey\)/,'Live Voice startup must pass the API key through the native microphone-permission flow into the foreground service.');
requireMatch(main, /micPermission\.launch\(Manifest\.permission\.RECORD_AUDIO\)/,'Live Voice must request Android microphone permission before starting AudioRecord.');
requireMatch(service, /fun isLiveVoiceActive\(\): Boolean = !requestedStop && liveSession != null/,'The service must expose whether a Gemini Live session owns audio output.');
requireMatch(service, /fun shouldSuppressDeviceSpeech\(liveSessionActive: Boolean\): Boolean = liveSessionActive/,'Device speech must be suppressed while Gemini Live owns audio.');
requireMatch(main, /if \(shouldSuppressDeviceSpeech\(\)\) return@runOnUiThread/,'The native Android TTS bridge must reject speech while Live Voice is active.');
requireMatch(main, /sendContextText\([\s\S]{0,200}বর্তমান ফোনের স্ক্রিনের পাঠযোগ্য বিবরণ/,'Screen-reader results must be returned to Gemini Live instead of being spoken by Android TTS.');
requireMatch(service, /fun sendContextText\(text: String\): Boolean/,'Foreground Live Voice service must route screen context to its active Gemini session.');
requireMatch(live, /fun sendContextText\(text: String\): Boolean[\s\S]{0,900}realtimeInput[\s\S]{0,180}put\("text"/,'Screen context must be sent as realtime text into the active bidirectional Gemini Live session.');
const screenReadStart = html.indexOf('async function readCurrentScreen(');
const screenReadEnd = html.indexOf('let liveToolCallHandled', screenReadStart);
assert(screenReadStart >= 0 && screenReadEnd > screenReadStart, 'Live screen-reader function must remain present.');
const screenReadFlow = html.slice(screenReadStart, screenReadEnd);
forbidMatch(screenReadFlow, /N\.speakText|speechSynthesis/,'Live-origin screen reading must never fall back to Android or Web Speech TTS.');
requireMatch(screenReadFlow, /sendLiveContextText\(message\)/,'Live-origin screen-reading results must return to Gemini Live for native audio response.');
requireMatch(live, /turnPlaybackStartHead/,'Live playback must capture the start playback-head position for each assistant turn.');
requireMatch(live, /playbackHeadPosition/,'Live microphone must remain muted until queued assistant audio drains from AudioTrack.');
requireMatch(live, /turnFramesWritten/,'Live playback drain must be measured from PCM frames successfully written to AudioTrack.');
requireMatch(live, /initialConversationHistory/,'Gemini Live must accept persisted conversation context.');
requireMatch(live, /recentConversationContext\(\)/,'Gemini Live setup must inject recent conversation context.');
requireMatch(main, /EXTRA_MODE_INSTRUCTION/,'MainActivity must pass the selected conversation mode to Live Voice.');
requireMatch(service, /EXTRA_MODE_INSTRUCTION/,'Live Voice service must retain the selected conversation mode.');
requireMatch(live, /conversationModeInstruction/,'Gemini Live system instruction must receive the selected conversation mode.');
requireMatch(live, /set_conversation_mode/,'Live Voice must expose an explicit mode-switch tool.');
requireMatch(html, /function getModeInstruction\(\)/,'WebView must build the current language-mode instruction.');
requireMatch(html, /ভয়েস কথোপকথনে নিজে থেকে কোনো সম্ভাষণ বা greeting বলবে না/,'Voice mode instruction must prohibit greetings.');
requireMatch(html, /function checkModeCommand\(text\)/,'WebView must only change mode on explicit natural-language commands.');
requireMatch(html, /function afterReply\(\)/,'WebView must persist the daily greeting after an assistant reply.');
requireMatch(live, /ডিফল্টে সম্মানসূচক “আপনি\/আপনার” ব্যবহার করবে/,'Live Voice default must use respectful address.');
requireMatch(live, /ভয়েস কথোপকথনে নিজে থেকে কোনো greeting বা সম্ভাষণ বলবে না/,'Live Voice must never initiate a greeting.');
forbidMatch(live, /রোমান্টিক ও আদুরে কথার ধরন/,'Live Voice must not default to romantic/affectionate mode.');
forbidMatch(live, /ঠিক আছে সোনা, করছি/,'Live Voice action acknowledgements must not use affectionate terms by default.');

requireMatch(live, /নিজে থেকে কথা শুরু করবে না[\s\S]{0,400}কীভাবে সাহায্য করতে পারি/,'Live Voice system instruction must prohibit unsolicited speech and generic help prompts.');
forbidMatch(live, /আজ greeting বাকি থাকলে[\s\S]{0,120}একবার সংক্ষিপ্ত greeting দিতে পারবে/,'Live Voice must not offer a once-per-day greeting.');
requireMatch(live, /rows\.length\(\) - 20/,'Live Voice should restore a useful recent history window.');
requireMatch(store, /ORDER BY id DESC LIMIT \?/,'Conversation archive must retrieve the most recent persisted turns.');
console.log('PASS: no repeated startup greeting; Live Voice restores durable recent conversation context.');

const normalizeStart = html.indexOf('function normalizeAgentPlan(value){');
const validatorStart = html.indexOf('function isValidAgentPlan(value){', normalizeStart);
const mainFlowStart = html.indexOf('/* ---------- Main flow ---------- */', validatorStart);
assert(normalizeStart >= 0 && validatorStart > normalizeStart && mainFlowStart > validatorStart,
  'Planner normalization and validation functions must remain present');
const plannerFunctions = html.slice(normalizeStart, mainFlowStart);
const plannerSandbox = { TOOLS: ['inspect_screen', 'click_text', 'type_text', 'scroll_up', 'scroll_down', 'back', 'home', 'open_app', 'screenshot'] };
vm.runInNewContext(plannerFunctions + String.fromCharCode(10) +
  'this.normalizeAgentPlan = normalizeAgentPlan; this.isValidAgentPlan = isValidAgentPlan;', plannerSandbox);
const compactPlan = plannerSandbox.normalizeAgentPlan({
  agent: true, goal: 'Open requested app', first_action: { tool: 'inspect_screen', a: '', b: '' },
  reply: 'ঠিক আছে বস, দেখছি।'
});
assert.strictEqual(compactPlan.done, false, 'agent:true must normalize to unfinished Agent plan');
assert.strictEqual(compactPlan.action.tool, 'inspect_screen', 'first_action must become native first action');
assert.strictEqual(plannerSandbox.isValidAgentPlan(compactPlan), true, 'Supported first_action must pass validation');
const unsafePlan = plannerSandbox.normalizeAgentPlan({
  agent: true, goal: 'Unsupported action', first_action: { tool: 'delete_all_data', a: '', b: '' }
});
assert.strictEqual(plannerSandbox.isValidAgentPlan(unsafePlan), false, 'Unsupported first_action tools must fail closed');
console.log('PASS: RuminPlanner agent/first_action compatibility and allowlist validation.');


// Conversation-mode migration and encrypted-memory error contract.
requireMatch(html, /RUMIN_MODE_POLICY_VERSION='2'[\s\S]{0,240}LS\.set\('ruminGfMode','0'\)/,
  'Older builds must migrate any stale affectionate mode back to the respectful default once.');
requireMatch(html, /function checkModeCommand\(text\)[\s\S]{0,420}t==='আমারসাথেগার্লফ্রেন্ডেরমতোআচরণকরো'/,
  'Girlfriend mode must require the full explicit command.');
forbidMatch(html, /t\.includes\('আমারসাথেগার্লফ্রেন্ডেরমতোআচরণকরো'\)/,
  'Mentioning or quoting the girlfriend-mode phrase must not enable it.');
const driveBackup = read('app/src/main/java/com/ruminai/app/DriveBackupManager.kt');
const centralCrypto = read('app/src/main/java/com/ruminai/app/RuminCentralMemoryCrypto.kt');
requireMatch(driveBackup, /pageSize=25[\s\S]{0,700}recent backups without modifying them/, 'Restore must search recent backups instead of failing only because the newest backup used another password.');
requireMatch(driveBackup, /Backup-এর Memory Password মিলছে না/,
  'Drive restore must show a readable password/authentication failure instead of a raw crypto error.');
requireMatch(centralCrypto, /Central Memory Password এই recovery key-এর সঙ্গে মিলছে না/,
  'Central Memory must distinguish password/recovery-key authentication failure.');
requireMatch(centralCrypto, /Android Keystore দিয়ে Memory key খোলা যাচ্ছে না/,
  'A damaged local Keystore-wrapped key must give a safe recovery instruction.');
requireMatch(centralCrypto, /encrypted snapshot যাচাই করা যায়নি/,
  'Central snapshot authentication failure must be distinct from a wrong password.');
console.log('PASS: explicit-only affectionate mode and readable encrypted-memory recovery errors.');

// Memory UI must retain the password while an operation is pending or fails, clearing it only on success.
const gmailHandler = html.slice(html.indexOf("on('gmailMemorySync'"), html.indexOf("on('clr'", html.indexOf("on('gmailMemorySync'")));
assert(gmailHandler.includes('N.startGmailMemorySync(buildRuminCloudSnapshot(),query,password);'), 'Gmail sync must invoke the native operation.');
assert(!gmailHandler.includes("$('cloudMemoryPassword').value='';"), 'Gmail sync must not clear the password before a result.');
const centralHandler = html.slice(html.indexOf("on('centralMemoryEnable'"), html.indexOf("on('centralMemoryRevoke'", html.indexOf("on('centralMemoryEnable'")));
assert(!centralHandler.includes("$('cloudMemoryPassword').value='';"), 'Central enrollment must not clear the password before a result.');
requireMatch(html, /if\(ok\)\{const passwordField=\$\('cloudMemoryPassword'\);if\(passwordField\)passwordField\.value='';\}/, 'Memory password should clear only after success.');
const enrollStart = main.indexOf('"central_enroll" -> {');
const enrollEnd = main.indexOf('"central_restore" -> {', enrollStart);
const enrollFlow = main.slice(enrollStart, enrollEnd);
assert.ok(enrollStart >= 0 && enrollEnd > enrollStart, 'Central enrollment flow must remain present.');
assert.ok(enrollFlow.indexOf('RuminCentralMemoryCrypto.decryptSnapshot') >= 0, 'Central enrollment must authenticate an existing envelope.');
assert.ok(enrollFlow.indexOf('RuminCentralSyncStore.saveToken') > enrollFlow.indexOf('RuminCentralMemoryCrypto.decryptSnapshot'), 'Central enrollment token must be saved only after successful decryption.');
console.log('PASS: Gmail/Central Memory preserve password on failure and defer Central enrollment token until authentication.');
