const fs = require('node:fs');
const vm = require('node:vm');
const assert = require('node:assert/strict');

const html = fs.readFileSync('app/src/main/assets/index.html', 'utf8');
assert.ok(html.includes("function nativeAiRequest(provider,key,msgs,extra,timeoutMs=35000,role='answer')"),
  'native AI requests must declare the role used to construct the provider system prompt');
assert.ok(html.includes("conversation.unshift({role:'system',content:system(extra,role)})"),
  'the provider request must receive its explicitly scoped role instead of an undefined identifier');
assert.ok(html.includes("async function requestProviderWithRecovery(provider,key,msgs,extra,label,timeoutMs=35000,role='answer')") && html.includes("nativeAiRequest(provider,key,msgs,extra,timeoutMs,role)"),
  'provider retry wrapper must preserve the request role');
assert.ok(html.includes("N.requestAi(provider,key,JSON.stringify(conversation),current,id,role)"),
  'native bridge call must carry the answer/planner role');
assert.ok(html.includes('“বাবু”, “সোনা”, “জান”') && html.includes('গার্লফ্রেন্ডের মতো ব্যবহার করো') && html.includes('স্বাভাবিকভাবে কথা বলতে বললে'),
  'WebView prompt must only enable affectionate mode after an explicit request');
const native = fs.readFileSync('app/src/main/java/com/ruminai/app/MainActivity.kt', 'utf8');
const merger = fs.readFileSync('app/src/main/java/com/ruminai/app/RuminCentralMemorySnapshotMerger.kt', 'utf8');
const chatStore = fs.readFileSync('app/src/main/java/com/ruminai/app/RuminChatHistoryStore.kt', 'utf8');
const syncWorker = fs.readFileSync('app/src/main/java/com/ruminai/app/RuminCentralMemorySyncWorker.kt', 'utf8');
const snapshotRestorer = fs.readFileSync('app/src/main/java/com/ruminai/app/RuminCentralMemorySnapshotRestorer.kt', 'utf8');
assert.ok(native.includes("@JavascriptInterface fun requestAi(provider: String, key: String, historyJson: String, currentText: String, requestId: String, role: String)"),
  'native AI bridge must accept the request role');
assert.ok(native.includes('if (role.equals("planner", ignoreCase = true))'),
  'structured output must be limited to planner requests, not normal chat');
assert.ok(native.includes('.put("mime_type", "application/json")') && native.includes('.put("schema", plannerSchema)'),
  'Gemini Interactions planner requests must use the documented JSON schema response format');
assert.ok(native.includes('.put("type", "json_schema")') && native.includes('.put("strict", true)') && native.includes('.put("name", "rumin_agent_plan")'),
  'Groq GPT-OSS planner requests must enforce the strict JSON schema');
assert.ok(native.includes('.put("additionalProperties", false)') && native.includes('JSONArray().put("done").put("verified").put("reply").put("action")'),
  'Gemini and Groq planner schemas must require the complete validated plan envelope');
assert.ok(native.includes('“বাবু”, “সোনা”, “জান”') && native.includes('গার্লফ্রেন্ডের মতো ব্যবহার করো') && native.includes('স্বাভাবিক কথায় ফিরতে বললে'),
  'native prompt must only enable affectionate mode after an explicit request');
const guard = fs.readFileSync('app/src/main/java/com/ruminai/app/RuminSpeechGuard.kt', 'utf8');
const store = fs.readFileSync('app/src/main/java/com/ruminai/app/RuminTaskMemoryStore.kt', 'utf8');
const live = fs.readFileSync('app/src/main/java/com/ruminai/app/GeminiLiveVoice.kt', 'utf8');
const liveService = fs.readFileSync('app/src/main/java/com/ruminai/app/RuminLiveVoiceService.kt', 'utf8');
const elevenValidationStart = native.indexOf('@JavascriptInterface fun verifyElevenLabsKey(');
const elevenValidationEnd = native.indexOf('@JavascriptInterface fun speakElevenLabs(', elevenValidationStart);
assert.ok(elevenValidationStart >= 0 && elevenValidationEnd > elevenValidationStart, 'ElevenLabs key validation bridge must exist');
const elevenValidationBody = native.slice(elevenValidationStart, elevenValidationEnd);
assert.ok(elevenValidationBody.includes('voiceOutputExecutor.execute {'), 'ElevenLabs key validation must not block the AI Planner executor');
assert.ok(!elevenValidationBody.includes('aiExecutor.execute {'), 'ElevenLabs network validation must use its isolated executor');
const elevenClient = fs.readFileSync('app/src/main/java/com/ruminai/app/ElevenLabsSpeechClient.kt', 'utf8');
assert.ok(elevenClient.includes('fun createSynthesisCall(') && elevenClient.includes('fun readSynthesisPcm(call: Call)'), 'ElevenLabs synthesis must expose a cancellable OkHttp Call');
assert.ok(native.includes('elevenLabsSynthesisCall?.cancel()'), 'stop/replacement must cancel an in-flight ElevenLabs HTTP request');
assert.ok(native.includes('if (elevenLabsSynthesisCall === synthesisCall) elevenLabsSynthesisCall = null'), 'completed or failed synthesis must clear the active call reference');
assert.ok(!native.includes('proactiveCameraPermission'), 'camera permission must not be requested automatically at app startup');
assert.ok(!native.includes('proactiveCompanion.start()'), 'visual companion must not auto-start on app startup');
assert.ok(native.includes('Camera/visual companion is never started or permission-requested on app launch'), 'camera access must remain user-initiated');

// Exercise the real validator used before a planner response is accepted.
const start = html.indexOf('function isValidAgentPlan(');
const end = html.indexOf('/* ---------- Main flow ---------- */', start);
assert.ok(start >= 0 && end > start, 'agent plan validator must exist before the main flow');
const validator = html.slice(start, end) + '\nthis.validate = isValidAgentPlan;';
const context = { TOOLS: ['open_app', 'inspect_screen', 'click_text'], String, Array };
vm.runInNewContext(validator, context);
assert.equal(context.validate({ done: false, action: { tool: 'open_app', a: 'YouTube' } }), true);
assert.equal(context.validate({ done: true, reply: 'অ্যাপ খোলা হয়েছে' }), false, 'completion without explicit verification must be rejected');
assert.equal(context.validate({ done: true, verified: true, reply: 'অ্যাপ খোলা হয়েছে' }), true, 'verified completion must be accepted');
assert.equal(context.validate({ done: false, action: { tool: 'not_a_real_tool' } }), false);
assert.equal(context.validate({ done: false, action: 'open_app' }), false);
assert.equal(context.validate({ reply: 'not JSON', _parseFailed: true }), false);

// Conversation archive questions must be answered before pending/active agent work or provider routing.
const archiveStart = html.indexOf('function answerChatArchiveQuestion(raw){');
const archiveEnd = html.indexOf('function local(raw){', archiveStart);
assert.ok(archiveStart >= 0 && archiveEnd > archiveStart, 'standalone deterministic archive responder must exist');
const archiveSource = html.slice(archiveStart, archiveEnd) + '\nthis.answer = answerChatArchiveQuestion;';
let archiveReply = '';
const archiveContext = {
  N: {
    getChatHistoryStats: () => JSON.stringify({ count: 42 }),
    isCentralMemorySyncEnabled: () => false
  },
  reply: (message) => { archiveReply = message; },
  Number, JSON
};
vm.runInNewContext(archiveSource, archiveContext);
for (const phrase of [
  'আমাদের কথোপকথনগুলো কি দীর্ঘমেয়াদী সংরক্ষণ করার উপায় আছে',
  'আমাদের কথোপকথন সংরক্ষণ করে রাখার কোনো উপায় আছে কি না?',
  'পুরোনো চ্যাট কি সেভ থাকে',
  'আমাদের chat history কোথায়',
  'conversation archive কি আছে'
]) {
  archiveReply = '';
  assert.equal(archiveContext.answer(phrase), true, 'archive question not handled: ' + phrase);
  assert.match(archiveReply, /৪২|42/, 'archive answer must report native archive count');
}
assert.equal(archiveContext.answer('আজ আবহাওয়া কেমন'), false, 'ordinary questions must not be intercepted');
const handleIndex = html.indexOf('function handle(text){');
const earlyArchiveIndex = html.indexOf('if(answerChatArchiveQuestion(text))', handleIndex);
const busyIndex = html.indexOf('if(agentRun||busy)', handleIndex);
assert.ok(earlyArchiveIndex > handleIndex && earlyArchiveIndex < busyIndex,
  'archive questions must bypass pending/active agent work before busy queueing');
assert.ok(html.includes('loadAllChatHistory()') && html.includes('সম্পূর্ণ SQLite কথোপকথন Archive'),
  'encrypted cloud snapshots must export the complete local chat archive, not only the newest 200 messages');
assert.ok(native.includes('fun loadAllChatHistory(): String') && native.includes('RuminChatHistoryStore.loadAll(this@MainActivity)'),
  'native bridge must expose the complete chat archive for cloud backup');
assert.ok(merger.includes('if (key == "chatHistory") Int.MAX_VALUE'),
  'cross-device snapshot merge must not silently truncate chat history at 500 entries');
assert.ok(chatStore.includes('fun loadAll(context: Context): String') &&
  chatStore.includes('val createdAt = item.optLong("at", System.currentTimeMillis() + i)') &&
  !chatStore.includes('if (hasRows) return true'),
  'chat restore must merge timestamped remote rows into a non-empty local archive without duplicate rows');
assert.ok(syncWorker.includes('RuminCentralMemorySnapshotRestorer.restore(applicationContext, mergedSnapshot)') &&
  snapshotRestorer.includes('RuminChatHistoryStore.importLegacy(context, chatHistory)'),
  'background central sync must restore merged conversations and all native memory domains into the local archive');
assert.ok(native.includes('RuminChatHistoryStore.stats(this@MainActivity)') &&
  native.includes('if (saved) requestCentralMemorySnapshotFlush()'),
  'native chat append must expose archive stats and queue a cloud snapshot');
assert.ok(html.includes('window.queueRuminCentralMemorySnapshotFlush=queue'),
  'native chat append must use the debounced central sync queue');

// A Planner's done:true claim must be backed by a successful native action,
// not merely by the initial screen inspection or another inspect_screen call.
const actionEvidenceStart = html.indexOf('function hasSuccessfulNativeAction(');
const actionEvidenceEnd = html.indexOf('async function agent(', actionEvidenceStart);
assert.ok(actionEvidenceStart >= 0 && actionEvidenceEnd > actionEvidenceStart, 'native action evidence verifier must exist');
const evidenceContext = { Array, String };
vm.runInNewContext(html.slice(actionEvidenceStart, actionEvidenceEnd) + '\nthis.verify = hasSuccessfulNativeAction;', evidenceContext);
assert.equal(evidenceContext.verify(['প্রাথমিক স্ক্রিন যাচাই → সফল', 'inspect_screen() → সফল']), false,
  'screen inspection alone must never count as a completed native action');
assert.equal(evidenceContext.verify(['open_app(YouTube) → সফল']), true,
  'a successful native app action should count as action evidence');
assert.equal(evidenceContext.verify(['type_text() → ব্যর্থ: composer পাওয়া যায়নি']), false,
  'a failed native action must not count as completion evidence');


// Safely normalize one unambiguous action when a provider uses an actions[] or args wrapper.
const normalizeStart = html.indexOf('function normalizeAgentPlan(');
const normalizeEnd = html.indexOf('function isValidAgentPlan(', normalizeStart);
assert.ok(normalizeStart >= 0 && normalizeEnd > normalizeStart, 'planner schema normalizer must exist');
const normalizerContext = { TOOLS: ['open_app', 'inspect_screen', 'click_text'], String, Array };
vm.runInNewContext(html.slice(normalizeStart, normalizeEnd) + '\nthis.normalize = normalizeAgentPlan;', normalizerContext);
const recoveredPlan = normalizerContext.normalize({ done: false, actions: [{ tool: 'open_app', args: { app: 'CCTV 2' } }] });
assert.equal(JSON.stringify(recoveredPlan), JSON.stringify({ done: false, action: { tool: 'open_app', a: 'CCTV 2' } }));
assert.equal(context.validate(recoveredPlan), true, 'a single allowlisted action may be recovered from actions[]');
assert.equal(context.validate(normalizerContext.normalize({ done: false, actions: [{ tool: 'unknown_tool' }] })), false, 'schema recovery must not allow unknown tools');
const normalizedToolCase = normalizerContext.normalize({ done: false, action: { tool: 'OPEN_APP', args: { app: 'YouTube' } } });
assert.equal(normalizedToolCase.action.tool, 'open_app', 'tool names should be canonicalized before allowlist validation');
assert.equal(context.validate(normalizedToolCase), true, 'case-only provider formatting must not reject an otherwise allowlisted tool');

// Legacy classifier is deliberately disabled; direct app routing is tested below.
// Keep ordinary task detection out of this obsolete keyword-classifier hook.
const taskStart = html.indexOf('function looksLikePhoneTask(raw)');
const taskEnd = html.indexOf('async function think(text,hidden)', taskStart);
assert.ok(taskStart >= 0 && taskEnd > taskStart, 'legacy disabled classifier hook must remain explicit');
const taskContext = {};
vm.runInNewContext(html.slice(taskStart, taskEnd) + '\nthis.detect = looksLikePhoneTask;', taskContext);
assert.equal(taskContext.detect('WhatsApp-এ সাব্বিরকে মেসেজ পাঠাও'), false);
assert.equal(taskContext.detect('Facebook-এ পোস্ট করো'), false);
assert.equal(taskContext.detect('ইনস্টাগ্রাম খুলে দাও'), false);
assert.equal(taskContext.detect('আমাকে একটা মেসেজ লিখে দাও'), false);
assert.equal(taskContext.detect('আজকে আবহাওয়া কেমন'), false);
 
// A direct Android Home navigation request must bypass the AI planner.
assert.ok(html.includes("const asksDirectHomeNavigation="), 'direct Home navigation intent must be recognized before the AI planner');
assert.ok(html.includes("if(asksDirectHomeNavigation){") && html.includes("const result=await callTool('home','','',9000);"), 'Home navigation must execute through the native Android Home action');
assert.ok(html.indexOf("if(asksDirectHomeNavigation){") < html.indexOf("const directApp=appLaunchTarget"), 'direct Home navigation must run before any AI planner/classifier route');

// App-targeted writing requests must bypass the conversational classifier
// and start the screen-aware Agent, including ChatGPT and generic app composers.
const entryStart = html.indexOf('function isCrossAppTextEntryRequest(raw)');
const entryEnd = html.indexOf('// Legacy keyword classifier intentionally stays disabled', entryStart);
assert.ok(entryStart >= 0 && entryEnd > entryStart, 'cross-app text entry detector must exist');
const entryContext = {};
vm.runInNewContext(html.slice(entryStart, entryEnd) + '\nthis.detect = isCrossAppTextEntryRequest;', entryContext);
assert.equal(entryContext.detect('ChatGPT-তে তুমি লেখো যে আমাদের Rumin AI আপডেট কিভাবে করব'), true);
assert.equal(entryContext.detect('মেসেঞ্জার অ্যাপে এই লেখাটা টাইপ করো'), true);
assert.equal(entryContext.detect('WhatsApp-এ এই বার্তাটি লিখে দাও'), true);
assert.equal(entryContext.detect('একটা কবিতা লিখে দাও'), false);
assert.match(html, /if\(isCrossAppTextEntryRequest\(text\)\)[\s\S]*?agent\(text,\{tool:'inspect_screen'\}\)/);
assert.match(html, /“আমি ওই অ্যাপে লিখতে পারি না” বলে প্রত্যাখ্যান করবে না/);

// Romanized Bengali/Hindi app-navigation phrases must use the deterministic
// native launcher rather than falling through to the AI planner.
const aliasesStart = html.indexOf('const APP_ALIASES=[');
const aliasesEnd = html.indexOf('function looksLikePhoneTask(raw)', aliasesStart);
assert.ok(aliasesStart >= 0 && aliasesEnd > aliasesStart, 'app aliases and direct app target must exist');
const appTargetSource = html.slice(aliasesStart, aliasesEnd) + '\nthis.target = appLaunchTarget;';
const appTargetContext = {};
vm.runInNewContext(appTargetSource, appTargetContext);
assert.equal(appTargetContext.target('Achha, tum WhatsApp pe dhuke', []), 'whatsapp');
assert.equal(appTargetContext.target('WhatsApp mein jao', []), 'whatsapp');
assert.equal(appTargetContext.target('WhatsApp kholo', []), 'whatsapp');
assert.equal(appTargetContext.target('open WhatsApp', []), 'whatsapp');
assert.equal(appTargetContext.target('Chat GPT', []), 'chatgpt');
assert.equal(appTargetContext.target('চ্যাট জিপিটি', []), 'chatgpt');
assert.equal(appTargetContext.target('open Chat GPT', []), 'chatgpt');
assert.equal(appTargetContext.target('Open Facebook', []), 'facebook');
assert.equal(appTargetContext.target('Facebook অ্যাপ খোলো', []), 'facebook');
assert.equal(appTargetContext.target('ফেসবুক ওপেন করো', []), 'facebook');
assert.equal(appTargetContext.target('Open Facebook', []), 'facebook');
assert.equal(appTargetContext.target('Facebook অ্যাপ খোলো', []), 'facebook');
assert.equal(appTargetContext.target('ফেসবুক ওপেন করো', []), 'facebook');
// A launch followed by another task must bypass the one-step fast-launch path and reach the Agent planner.
assert.equal(appTargetContext.target('CCTV 2 খোলো, তারপর অসমাপ্ত কাজ শেষ করো', []), '');
assert.equal(appTargetContext.target('WhatsApp', []), '');

const screenStart = html.indexOf('function isScreenReadRequest(raw)');
const screenEnd = html.indexOf('async function readCurrentScreen', screenStart);
assert.ok(screenStart >= 0 && screenEnd > screenStart, 'screen-read intent detector must exist');
const screenSource = html.slice(screenStart, screenEnd) + '\nthis.detect = isScreenReadRequest;';
const screenContext = {};
vm.runInNewContext(screenSource, screenContext);
assert.equal(screenContext.detect('screen dekhao'), true);
assert.equal(screenContext.detect('current screen batao'), true);
assert.equal(screenContext.detect('WhatsApp kholo'), false);


// Live Voice persona and turn responsiveness must remain explicit and regression-tested.
assert.match(live, /রুমিন—সাব্বির আহমেদ রুবেলের তৈরি ব্যক্তিগত বাংলা ভয়েস অ্যাসিস্ট্যান্ট/);
for (const address of ['“বাবু”', '“সোনা”', '“জান”', '“পাগল”', '“ডেভেলপার সাহেব”']) {
  assert.ok(live.includes(address), 'Live Voice must retain the requested affectionate address: ' + address);
}
assert.match(live, /সাধারণত এক বা দুইটি ছোট বাক্যে উত্তর দেবে/);
assert.match(live, /অপ্রয়োজনীয় ভূমিকা, পুনরাবৃত্তি, তালিকা, বুলেট, নম্বর, তারকা বা ইমোজি মুখে বলবে না/);
assert.ok(live.includes('.put("silenceDurationMs", 500)'), 'Live Voice end-of-turn silence should stay responsive');
assert.ok(live.includes('.put("endOfSpeechSensitivity", "END_SENSITIVITY_HIGH")'), 'Live Voice should detect end of speech promptly');
assert.ok(live.includes('Screen Share এই সংস্করণে সমর্থিত নয়; স্ক্রিনের লেখা পড়তে Accessibility-এর inspect_screen ব্যবহার করবে।'), 'Live Voice prompt must clearly state that Screen Share is unavailable and direct screen reading to Accessibility');

// Planner responses must be normalized and validated; malformed schemas get one bounded
// same-provider repair attempt, then fail over rather than being accepted as completion.
assert.ok(html.includes("let normalizedPlan=normalizeAgentPlan(parse(raw));") && html.includes("if(isValidAgentPlan(normalizedPlan))return JSON.stringify(normalizedPlan);"), "only a normalized schema-valid plan may be accepted");
assert.ok(html.includes("const repairedRaw=await nativeAiRequest(provider,key,repairMessages,extra,Math.min(6000,repairBudget),role);"), "invalid planner output must receive one bounded same-provider repair attempt within the remaining planner deadline");
assert.ok(html.includes("আগের উত্তর: '+String(raw||'').slice(0,3500)"), "repair must include the malformed response as context");
assert.ok(html.includes("throw new Error('Planner-এর JSON-এ বৈধ done/action structure নেই')"), "unrepairable schema must fail over, never imply task completion");
assert.doesNotMatch(html, /for\(let schemaAttempt=0;schemaAttempt<2;schemaAttempt\+\+\)/, 'planner must not repeat an unbounded full provider request');
assert.ok(html.includes("const plannerDeadline=Date.now()+45000;"), 'planner must allow a bounded total 45-second budget for primary, repair, and fallback');
assert.ok(html.includes("const plannerTimeout=Math.min(16000,Math.max(1500,remainingBudget));"), 'Gemini and Groq planner requests must allow up to 16 seconds within the total planner deadline');
assert.ok(html.includes("Math.min(6000,repairBudget)"), 'invalid JSON must receive a bounded 6-second schema repair before provider failover');
assert.ok(html.includes("for(let attempt=0;attempt<4;attempt++)"), 'fast app launch verification must use a bounded short polling loop');
assert.ok(html.includes("callTool('inspect_screen','','',1500)"), 'fast app launch verification must not wait 2.5 seconds per poll');
assert.ok(html.includes("const raw=await nativeAiRequest(provider,key,msgs,extra,plannerTimeout,role)"), 'planner must fail over instead of retrying the same slow provider');
assert.ok(html.includes("const maxCooldown=dailyQuota?24*60*60*1000:60*60*1000"), 'daily quota cooldown must honor retry windows longer than six hours');
const speechGuardStart=html.indexOf('function likelyWrongSpeechLanguage(t)');
const speechGuardEnd=html.indexOf('\nfunction ',speechGuardStart+20);
assert.ok(speechGuardStart>=0&&speechGuardEnd>speechGuardStart,'JS Bengali speech guard must exist');
const speechContext={};
vm.runInNewContext(html.slice(speechGuardStart,speechGuardEnd)+'\nthis.detect=likelyWrongSpeechLanguage;',speechContext);
assert.equal(speechContext.detect('¿Sí?'),true,'short Spanish ASR output must not trigger a Spanish reply');
assert.equal(speechContext.detect('por si por si'),true,'repeated Spanish ASR noise must be rejected');
assert.equal(speechContext.detect('Hello'),false,'ordinary English greeting must remain allowed');
assert.equal(speechContext.detect('ইউটিউব খোলো'),false,'Bengali speech must pass the language guard');

// A restored checkpoint is silent; only an explicit continue/resume request may use it.
assert.match(html, /window\.onNativeAgentCheckpoint=raw=>/);
assert.doesNotMatch(html, /আগের একটি কাজ অসমাপ্ত আছে:/, 'stale checkpoint must not be announced automatically');
assert.match(html, /ব্যবহারকারী স্পষ্টভাবে আগের কাজ চালিয়ে যেতে\/continue\/resume করতে না বললে সেটি চালাবে না/);

// Cancellation must invalidate the current generation and native queued work.
assert.match(html, /function cancelAgentTask\([\s\S]*?agentGeneration\+\+/);
const cancelImplementation = html.slice(html.indexOf('function cancelAgentTask('), html.indexOf('window.onGeminiImageAnalysis='));
assert.ok(cancelImplementation.includes("N.stopAgentExecution(true)"), 'explicit cancellation must request native checkpoint removal');
const stopExecution = native.slice(native.indexOf('@JavascriptInterface fun stopAgentExecution'), native.indexOf('@JavascriptInterface fun saveAgentCheckpoint'));
assert.ok(stopExecution.includes('AgentTaskCancellation.cancel()'), 'native cancellation must invalidate all active task IDs');
assert.ok(stopExecution.includes('if (clearCheckpoint) AgentTaskStore.clear(this@MainActivity)'), 'durable checkpoint must be cleared synchronously before the bridge returns');
assert.ok(native.includes('@JavascriptInterface fun cancelAgentTask(taskId: String)'), 'JavaScript cancellation must reach the native task cancellation registry');
assert.ok(native.includes('@JavascriptInterface fun cancelAiRequest(requestId: String)') && native.includes('activeAiConnections[requestId]?.disconnect()'), 'JavaScript cancellation must abort queued and active provider HTTP requests');
assert.match(html, /if\(!isCurrent\(\)\)return \{ok:false,cancelled:true,message:'কাজ বাতিল করা হয়েছে।'\}/);
assert.match(native, /if \(AgentTaskCancellation\.isCancelled\(taskId\)\)/);
assert.match(native, /if \(AgentTaskCancellation\.isCancelled\(taskId\)\) \{/);

// Simple app launches bypass the AI planner and use the native launcher.
assert.ok(html.includes("const directApp=appLaunchTarget(text,hist.slice(0,-1))"));
assert.ok(html.includes("await runVerifiedFastAppByName(directApp)"));
assert.ok(html.includes("pendingUserCommands.push(text)"), 'new user instructions must be queued while an Agent task is running');
assert.ok(html.includes("if(agentRun||busy){"), 'busy Agent state must route new commands into the queue');
assert.ok(html.includes("drainQueuedUserCommands"), 'queued commands must drain after the active task becomes idle');
assert.ok(!html.includes("if(agentRun||busy||window.__ruminPendingCheckpoint)cancelAgentTask("), 'a new user instruction must not silently cancel the active task');
assert.ok(html.includes("if(resumeBanner)resumeBanner.remove()"), "cancelling stale work must remove its resume banner");
assert.ok(native.includes("startActivity(launch)"));

// Generic fast app launches must verify the actual foreground package, not only
// trust startActivity/command dispatch. This covers any installed launcher app.
assert.ok(html.includes("async function runVerifiedFastAppByName(appName)"));
assert.ok(html.includes("match(/\\[package="));
assert.ok(html.includes("callTool('inspect_screen'"));
assert.ok(html.includes("const sc=await callTool('inspect_screen','fast','',8000);"), "post-action verification must use the fast snapshot path rather than rerun OCR on every step");
assert.ok(html.includes("expectedPackage"));
assert.ok(html.includes("dynamicExpectedPackage"));
assert.ok(html.includes("actionResultDetail"));
assert.ok(html.includes("screenPackage===dynamicExpectedPackage"));
assert.ok(native.includes("[package=${app.first}]"));

// Accessibility gestures report Android's actual dispatch acceptance, not a
// hard-coded success. A dispatch acceptance still requires a fresh-screen check.
const accessibility = fs.readFileSync('app/src/main/java/com/ruminai/app/RuminAccessibilityService.kt', 'utf8');
// Generic text entry must verify exact text in the fresh live field.
assert.ok(accessibility.includes("TEXT_SET_VERIFIED"), "text entry must expose a verified success state");
assert.ok(accessibility.includes("TEXT_NOT_VERIFIED"), "ACTION_SET_TEXT acceptance alone must not count as success");
assert.ok(accessibility.includes("TEXT_PASTE_VERIFIED"), "clipboard fallback must also verify the exact live text");
assert.ok(accessibility.includes("pasteTextIntoField(target, value)"), "third-party editors need a paste fallback when ACTION_SET_TEXT is unsupported");
assert.ok(accessibility.includes("ACTION_ARGUMENT_SELECTION_START_INT"), "paste fallback must replace existing composer text rather than append blindly");
assert.ok(accessibility.includes("clipboard.setPrimaryClip(previousClip)"), "paste fallback must restore the user's previous clipboard");
assert.ok(accessibility.includes("candidate?.text?.toString() == value"), "text entry must compare the live field against the requested text");
assert.ok(accessibility.includes("val expectedPackage = target.packageName?.toString().orEmpty()"), "text verification must retain the original editor package");
assert.ok(accessibility.includes("candidateBounds != expectedBounds"), "text verification must reject a different editor in the same app");
assert.ok(accessibility.includes("matchesOriginalEditor(it) && it.isFocused"), "read-back must reacquire the same focused editor");
assert.ok(accessibility.includes('candidateBounds == bounds'), "text insertion must reacquire the original editor bounds before writing");
assert.ok(accessibility.includes('status", "EDITOR_FOCUS_CHANGED"'), "text insertion must fail closed if focus moved to another editor");
assert.ok(accessibility.includes('val targetMetadata = listOf('), "the reacquired editor must be checked again for sensitive-field metadata before writing");
assert.ok(accessibility.includes("Do not require AccessibilityNodeInfo.refresh()"), "OEM editor refresh false must not reject exact read-back");
assert.ok(accessibility.includes("SENSITIVE_FIELD_BLOCKED"), "PIN/password fields must be left to the user");
assert.ok(accessibility.includes("dispatchGesture"));
assert.ok(accessibility.includes("dispatchGesture returns whether Android accepted the gesture"));
assert.ok(!accessibility.includes(").build(), null, null)\n            true"));

// WhatsApp text sending is gated by the exact foreground package, visible
// recipient, exact composer content, and a post-send fresh-screen verification.
assert.ok(accessibility.includes("sendWhatsAppTextIfVerified"));
assert.ok(accessibility.includes("RECIPIENT_NOT_VERIFIED"));
assert.ok(accessibility.includes("MESSAGE_MISMATCH"));
assert.ok(accessibility.includes("COMPOSER_NOT_READY"), "loading WhatsApp composer must be retried rather than treated as an immediate mismatch");
assert.ok(native.includes('result.optString("status") == "SEND_FAILED"'), "only an explicit failed Send dispatch should terminate polling immediately");
assert.ok(!native.includes('result.optString("status") == "MESSAGE_MISMATCH" ||'), "temporary composer text mismatch must be polled until ready or timeout");
assert.ok(accessibility.includes("SEND_CONTROL_NOT_FOUND"));
assert.ok(accessibility.includes("verifyWhatsAppTextSent"));
assert.ok(accessibility.includes("SENT_VISIBLE_IN_CHAT"));
assert.ok(accessibility.includes("previousMatchingMessageCount"), "post-send verification must compare against the pre-send chat state");
assert.ok(accessibility.includes("outgoingMessageCount > previousMatchingMessageCount"), "an older identical message must not prove the new send succeeded");
assert.ok(accessibility.includes("node.isVisibleToUser && !node.isEditable"), "the editable composer must not be counted as an existing outgoing message");
assert.ok(native.includes("previousMatchingMessageCount = result.optInt"), "the pre-send message count must be carried into post-send verification");
assert.ok(accessibility.includes("whatsappRecipientHeaderMatches"), "recipient identity must be verified in the conversation header");
assert.ok(accessibility.includes("normalizedUiText(it) == recipientKey"), "recipient header must match exactly, not by substring");
assert.ok(accessibility.includes("bounds.centerY() <= headerBottom"), "a matching name elsewhere in chat must not authorize sending");
assert.ok(native.includes("verifyAndSendWhatsAppTextWhenReady"), "WhatsApp text flow must wait on fresh UI state");
assert.ok(native.includes("handler.postDelayed({ poll() }, 250L)"), "WhatsApp flow must poll rather than trust fixed sleeps");
assert.ok(native.includes("if (sendDispatched)"), "after one Send dispatch, retries must only verify and never tap Send twice");
const cancelGuard = native.indexOf("if (!sendDispatched && taskId.isNotBlank() && AgentTaskCancellation.isCancelled(taskId))");
const verifyAfterDispatch = native.indexOf("if (sendDispatched)", cancelGuard);
assert.ok(cancelGuard >= 0 && verifyAfterDispatch > cancelGuard, "cancellation before Send must stop; after dispatch it must continue read-only verification");
assert.ok(accessibility.includes("previousMatchingMessageCount: Int = 0"), "service verification method must accept the pre-send message baseline");
assert.ok(accessibility.includes("expectedPackage, expectedRecipient, expectedMessage, previousMatchingMessageCount"), "companion wrapper must forward the baseline to the service instance");
// WhatsApp Business text must use its own package all the way through composer and post-send verification.
assert.ok(html.includes("'whatsapp_business_text'"), "WhatsApp Business text must be a first-class planner tool");
assert.match(html, /WhatsApp Business-এ text পাঠাতে অবশ্যই whatsapp_business_text tool ব্যবহার করবে/);
assert.ok(native.includes('"whatsapp_business_text" ->'), "Business text needs its own native confirmation path");
assert.ok(native.includes('preferBusiness = true'), "Business text must select the Business package explicitly");
assert.ok(native.includes('RuminWhatsAppRouting.targetPackage(preferBusiness)'), "selected app package must be carried to the composer");
assert.ok(native.includes('setPackage(targetPackage)'), "Business text must open the selected package rather than hard-code personal WhatsApp");
assert.ok(native.includes('verifyAndSendWhatsAppTextWhenReady(match.name, message, taskId, targetPackage)'), "post-send verification must use the same selected package");
assert.ok(native.includes("sendWhatsAppTextIfVerified("));
assert.ok(native.includes("verifyWhatsAppTextSent("));
assert.ok(native.includes("এই বার্তাটি পাঠাও"));
assert.ok(native.includes("চ্যাটে প্রেরিত মেসেজ হিসেবে দেখা যাচ্ছে"));
assert.ok(native.includes("চ্যাটে Send এখনো করা/যাচাই করা হয়নি"), "audio share sheet must never be reported as an actual WhatsApp send");
assert.ok(native.includes("showPreparedWhatsAppAudioApproval"), "actual generated audio must be prepared before final approval");
assert.ok(native.includes("MediaPlayer"), "user must be able to listen to the generated audio before approval");
assert.ok(native.includes("অনুমতি দিয়ে WhatsApp খুলুন"), "final approval must be explicit and occur after audio preparation");
assert.ok(native.includes("প্রস্তুত WAV ফাইল"), "approval dialog must disclose the actual prepared audio file");

// OCR model download and Tesseract initialization are prewarmed off the UI
// thread and the native engine is reused on its single-thread executor.
const bengaliOcr = fs.readFileSync('app/src/main/java/com/ruminai/app/BengaliScreenOcr.kt', 'utf8');
assert.ok(bengaliOcr.includes("fun prepareAsync(context: Context)"));
assert.ok(bengaliOcr.includes("private var cachedApi: TessBaseAPI?"));
assert.ok(bengaliOcr.includes("private fun getOrCreateApi"));
assert.ok(native.includes("BengaliScreenOcr.prepareAsync(applicationContext)"));
const ocrService = fs.readFileSync('app/src/main/java/com/ruminai/app/RuminAccessibilityService.kt', 'utf8');
assert.ok(ocrService.includes('.put("ocrLatinEngineAvailable", true)'), "OCR must report Latin engine availability separately");
assert.ok(ocrService.includes('.put("ocrLatinTextDetected", latinAvailable)'), "OCR must report Latin text detection separately");
assert.ok(ocrService.includes('.put("ocrLatinAvailable", latinAvailable)'), "legacy OCR text-detected field must remain compatible");
assert.ok(ocrService.includes('.put("ocrBengaliEngineAvailable", bengali.available)'), "OCR must report Bengali engine availability separately");
assert.ok(ocrService.includes('.put("ocrBengaliTextDetected", bengaliTextDetected)'), "OCR must report Bengali text detection separately");
assert.ok(ocrService.includes('if (latinAvailable) add("Latin")') && ocrService.includes('if (bengaliTextDetected) add("Bengali")'), "OCR language labels must reflect detected text, not just installed engines");
assert.ok(ocrService.includes('base.put("ocrAvailable", merged.isNotBlank())'), "OCR availability must require actual recognized text");

// Screen reading is package-agnostic and has explicit routes for the three
// requested third-party apps, while preserving both accessibility and OCR text.
assert.ok(html.includes("'com.facebook.katana':'Facebook'"));
assert.ok(html.includes("'com.instagram.android':'Instagram'"));
assert.ok(html.includes("'com.google.android.youtube':'YouTube'"));
assert.ok(html.includes("callTool('inspect_screen'"));

// WhatsApp Business text must be treated as a non-repeatable send and
// included in the same completion-verification gate as Personal WhatsApp.
assert.ok(html.includes("const nonRepeatable=['call','sms','reply_sms','whatsapp_text','whatsapp_business_text'"), "WhatsApp text sends must not be blindly repeated");
assert.ok(html.includes(String.raw`/^(sms|whatsapp_text|whatsapp_business_text|type_text)\(/i.test(entry)`), "Generic cross-app text compose must enter the send-verification gate");
assert.ok(html.includes("['whatsapp_text','whatsapp_business_text','type_text'].includes(item.tool)"), "Business message payload must be checked against the final screen");

assert.ok(html.includes(`const nativeVerifiedSend=recipe.some(item=>item&&['whatsapp_text','whatsapp_business_text'].includes(item.tool));`), "Live completion must trust the native verified-send result, not only OCR delivery wording");
const taskMemory = fs.readFileSync('app/src/main/java/com/ruminai/app/RuminTaskMemoryStore.kt', 'utf8');
assert.ok(taskMemory.includes('getSharedPreferences(PREFS'), "Persistent task memory must survive process restarts through durable preferences");
assert.ok(taskMemory.includes('.commit()'), "Task memory writes must be committed before reporting persistence success");
assert.ok(taskMemory.includes('STATUS_BLOCKED') && taskMemory.includes('STATUS_COMPLETED'), "Task memory must distinguish blocked from completed work");
assert.ok(taskMemory.includes('evidence.isNotBlank()'), "Task completion must require verification evidence");
const reliabilityStore = fs.readFileSync('app/src/main/java/com/ruminai/app/AgentReliability.kt', 'utf8');
assert.ok(reliabilityStore.includes('internal object AgentUserTaskPolicy'), 'persistent user task completion must have a shared evidence policy');
assert.ok(reliabilityStore.includes('status != "completed" || evidence.isNotBlank()'), 'persistent tasks must not become completed without verification evidence');
assert.ok(reliabilityStore.includes('status !in allowed || !AgentUserTaskPolicy.canApplyStatus(status, evidence)'), 'persistent task upsert must enforce evidence policy');
assert.ok(reliabilityStore.includes('!AgentUserTaskPolicy.canApplyStatus(status, evidence)) return false'), 'persistent task status updates must enforce evidence policy');
assert.ok(html.includes('window.onRuminTaskMemoryLoaded'), "WebView must receive unfinished tasks on startup");
assert.ok(html.includes("t.status!=='completed'&&t.status!=='cancelled'"), "Cancelled persistent tasks must not be presented to the planner as unfinished work");
assert.ok(html.includes('N.listPersistentTasks(true)'), "Bengali task recall must read the persistent native store");
assert.ok(html.includes('N.createPersistentTask'), "Users must be able to save a task explicitly");
assert.ok(html.includes('messageSendAttempted'), "Generic text sending must block a second Send attempt");
assert.ok(html.includes("'messenger','imo'"), "Messenger and IMO must use structured recipient/content verification");
assert.ok(native.includes('actualAction in setOf("click_text", "tap", "long_press")'), "structured recipient/content approval must gate label clicks as well as coordinate taps");
assert.ok(native.includes('actualAction == "click_text" && sensitiveTarget(first) && !structuredSocialCommit'), "structured message approval must not trigger a duplicate generic confirmation dialog");
assert.ok(html.includes("visibleScreen.includes(normalizeSocialText(pendingSocialCommit.target))"), "Chat sends must verify the exact recipient in the resulting screen");
assert.ok(html.includes("shareActionReportScreenshot"), "Saved screenshots must have an explicit Android share route");
assert.ok(html.includes("user_screenshot"), "Users must be able to request a screenshot directly");



// Android 13+ cross-app typing must try the focused editor's InputConnection
// between ACTION_SET_TEXT and clipboard paste, and report success only after read-back.
assert.ok(accessibility.includes("onCreateInputMethod(): InputMethod = InputMethod(this)"), "AccessibilityService must expose its InputMethod bridge");
assert.ok(accessibility.includes("getInputMethod()?.currentInputConnection"), "custom chat composers need the editor InputConnection fallback");
assert.ok(accessibility.includes("inputConnection.commitText(value, 1, null)"), "text must be committed through the target editor, not simulated keyboard taps");
assert.ok(accessibility.includes("TEXT_INPUT_CONNECTION_VERIFIED"), "InputConnection success must have a distinct verified result");
assert.ok(accessibility.includes("verified = fieldHasExactText(verifyField)"), "InputConnection must be read back before reporting success");
const a11yConfig = fs.readFileSync('app/src/main/res/xml/rumin_accessibility_service.xml', 'utf8');
assert.ok(a11yConfig.includes("flagInputMethodEditor"), "Android 13+ InputConnection access requires flagInputMethodEditor");
assert.ok(accessibility.includes("inspectScreenSmart"), "agent startup must use adaptive semantic-first inspection");
assert.ok(accessibility.includes("readableCount >= 6 && readableChars >= 70"), "full OCR should be skipped only when the accessibility tree already has enough text");
assert.ok(native.includes('if (first == "smart")'), "native bridge must expose adaptive screen inspection");
assert.ok(html.includes("callTool('inspect_screen','smart','',25000)"), "every agent command must use a fresh adaptive screen inspection within seven seconds");

console.log('Agent reliability regression passed: planner schema, provider recovery, cancellation, evidence-gated app launch, WhatsApp text verification, and warmed Bengali OCR.');



// Maps and shopping app aliases are deterministic app targets; unknown apps still use generic open_app.
const commerceAliasSource = html.slice(aliasesStart, aliasesEnd) + '\nthis.target = appLaunchTarget;';
const commerceAliasContext = {};
vm.runInNewContext(commerceAliasSource, commerceAliasContext);
assert.equal(commerceAliasContext.target('দারাজ খুলে দাও', []), 'daraz');
assert.equal(commerceAliasContext.target('Amazon app open', []), 'amazon');
assert.equal(commerceAliasContext.target('Google Maps খুলে দাও', []), 'maps');
assert.match(html, /বিশেষ কাজের নির্দেশনা—Maps\/Navigation/);
assert.match(html, /বিশেষ কাজের নির্দেশনা—Shopping\/Search/);
assert.match(html, /Navigation Start চাপবে না/);
assert.match(html, /Payment কখনো চাপবে না/);


const mapsStart = html.indexOf('function isMapsRouteRequest(raw)');
const mapsEnd = html.indexOf('async function think(text,hidden)', mapsStart);
assert.ok(mapsStart >= 0 && mapsEnd > mapsStart, 'Maps route request detector must exist');
const mapsContext = {};
vm.runInNewContext(html.slice(mapsStart, mapsEnd) + '\nthis.detect = isMapsRouteRequest;', mapsContext);
assert.equal(mapsContext.detect('ঢাকা থেকে গাইবান্ধা কত কিলোমিটার?'), true);
assert.equal(mapsContext.detect('গাইবান্ধা থেকে ঢাকা যেতে গাড়িতে কতক্ষণ লাগে?'), true);
assert.equal(mapsContext.detect('আজ আবহাওয়া কেমন'), false);
const shoppingStart = html.indexOf('function isShoppingSearchRequest(raw)');
const shoppingEnd = html.indexOf('async function think(text,hidden)', shoppingStart);
assert.ok(shoppingStart >= 0 && shoppingEnd > shoppingStart, 'shopping request detector must exist');
const shoppingContext = {};
vm.runInNewContext(html.slice(shoppingStart, shoppingEnd) + '\nthis.detect = isShoppingSearchRequest;', shoppingContext);
assert.equal(shoppingContext.detect('দারাজে একটা লাল শাড়ি খুঁজে দাও'), true);
assert.equal(shoppingContext.detect('Amazon-এ একটা ঘড়ির দাম দেখো'), true);
assert.equal(shoppingContext.detect('একটা কবিতা লিখে দাও'), false);
assert.match(html, /if\(isMapsRouteRequest\(text\)\|\|isShoppingSearchRequest\(text\)\)/, 'Maps and shopping tasks must bypass generic chat classification');
assert.match(html, /'daraz','amazon'/, 'Daraz and Amazon must be registered as planner openers');

// Core reliability regressions: WhatsApp Business must not be shadowed by Personal WhatsApp;
// slow app launches must be polled; Bengali recognition alternatives are preferred.
assert.match(html, /whatsapp\\s\*business[\s\S]*?com\.whatsapp\.w4b/);
assert.ok(html.includes("for(let attempt=0;attempt<4;attempt++)"), "app launch verification must use a bounded short polling interval");
assert.ok(!native.includes("EXTRA_ONLY_RETURN_LANGUAGE_PREFERENCE"), "language-details-only extra must not be sent with speech recognition intents");
assert.ok(native.includes("RuminSpeechGuard.selectBestTranscript(candidates, confidence)"), "Bengali-script recognition alternatives must use the confidence-aware selector");
assert.ok(native.includes("RecognizerIntent.EXTRA_MAX_RESULTS, 5"), "Android speech recognition must return multiple hypotheses for Bengali selection");
assert.ok(guard.includes("fun selectBestTranscript(candidates: List<String>"), "speech guard must expose the tested Bengali hypothesis selector");
assert.ok(guard.includes("পরিষ্কারভাবে শনাক্ত করতে পারিনি"), "speech mismatch response must not blame the user or tell them to speak Bengali again");

// Screen verification waits for a bounded fresh snapshot and explicitly says that
// a UI change is not proof that the requested task itself completed.
const verification = fs.readFileSync('app/src/main/java/com/ruminai/app/RuminAccessibilityService.kt', 'utf8');
assert.ok(verification.includes('handler.postDelayed(this, 250L)'), 'action verification must poll for delayed screen transitions');
assert.ok(verification.includes('attempts >= 12'), 'screen settling poll must have a hard upper bound');
assert.ok(verification.includes('stablePolls >= 2'), 'screen verification must wait for repeated stable fingerprints');
assert.ok(verification.includes('SCREEN_SETTLED'), 'screen verification must distinguish a settled screen from a transient change');
assert.ok(verification.includes('স্ক্রিন পরিবর্তন হওয়া নিজে কাজ সম্পন্ন হওয়ার প্রমাণ নয়'), 'screen change alone must not equal task completion');
assert.ok(verification.includes('"screenSettled", settled'), 'screen settling evidence must be returned to the caller');
assert.ok(verification.includes('স্ক্রিন পরিবর্তন হওয়া নিজে কাজ সম্পন্ন হওয়ার প্রমাণ নয়'), 'screen change must not be reported as task completion');
assert.ok(html.includes("type:'agent_action_report'"), 'each completed or paused agent run must create a structured action report');
assert.ok(html.includes('captureActionReportScreenshot'), 'action report must request a real screenshot');
assert.ok(native.includes('fun captureActionReportScreenshot(reportJson: String, taskId: String)'), 'native bridge must persist the screenshot report');
assert.ok(verification.includes('Bitmap.CompressFormat.PNG'), 'real screenshot image must be saved as PNG');
assert.ok(verification.includes('FileProvider.getUriForFile'), 'screenshot must have a content URI');
assert.ok(verification.includes('hasSensitiveEditableField()'), 'sensitive input screens must not be captured');
assert.ok(native.includes('AgentTaskStore.appendAudit(this@MainActivity, captured.toString())'), 'combined report must be persisted in native audit history');
assert.ok(fs.readFileSync('app/src/main/res/xml/rumin_share_paths.xml', 'utf8').includes('action_reports/'), 'FileProvider must expose the private report image directory');
assert.ok(html.includes("N.appendAgentAuditEvent"), 'structured action reports must be persisted in the native audit history');
assert.ok(html.includes("screenEvidence:(screen||'').slice(0,4000)"), 'action reports must retain bounded screen evidence');
const auditStore = fs.readFileSync('app/src/main/java/com/ruminai/app/AgentReliability.kt', 'utf8');
assert.ok(auditStore.includes('fun appendAudit(context: Context, raw: String)'), 'native audit history must persist report events');
assert.ok(auditStore.includes('old.length() - 99'), 'native audit history must remain bounded to 100 entries');

assert.match(html, /function cancelAllUnfinishedTasks\(\)/, 'explicit cancel-all request must clear queued and persistent unfinished tasks');
assert.match(html, /pendingUserCommands\.length=0/, 'cancel-all must clear queued user commands');
assert.match(html, /অসমাপ্ত\|বাকি\|সব\|সমস্ত/, 'natural Bengali cancel-all wording must be recognized');
assert.match(html, /N\.updatePersistentTask\(String\(task\.id\),'cancelled'/, 'persistent unfinished tasks must receive a terminal blocked/cancelled audit state');

assert.match(html, /হ্যালো রুমিন\|হাই\|নমস্কার\|hello\|hi\|hey/, 'standalone greetings must be answered immediately even while another task is busy');

assert.match(store, /STATUS_CANCELLED = "cancelled"/, 'persistent task store must distinguish cancelled tasks from blocked tasks');
assert.match(store, /STATUS_CANCELLED\)\)/, 'cancelled tasks must not remain in unfinished task listings');
assert.match(html, /cancelled:'বাতিল'/, 'Today Tasks UI must display cancelled status distinctly');

assert.match(guard, /por si por si/, 'native speech guard must reject the observed Spanish ASR hallucination');
assert.match(live, /কঠোর ভাষা-লক/, 'Gemini Live must keep Bengali as the default response language');
assert.match(live, /ক্যামেরা-সত্যতা/, 'Live Voice must not claim camera success without real tool evidence');
assert.match(live, /স্থায়ীভাবে সংরক্ষিত কাজের তালিকা/, 'Live Voice must distinguish conversation context from durable memory');
assert.match(live, /silenceDurationMs", 500/, 'Live Voice should reduce end-of-speech silence wait to 500ms');
assert.match(live, /put\("speechConfig"/, 'Gemini Live must use its configured streaming voice');
assert.match(live, /getString\("live_voice_name", RuminLiveVoiceProfile\.VOICE_NAME\)/, 'Live Voice must honor the saved selected voice');
assert.doesNotMatch(live, /ElevenLabsSpeechClient\.synthesize/, 'Live Voice must not wait for a second post-turn TTS network request');
assert.doesNotMatch(live, /rumin_elevenlabs_key/, 'ElevenLabs must not override the selected streaming Live Voice');

// A transient WebSocket close must request a fresh Live session, while explicit stop
// cancels retries and automatic recovery remains bounded with exponential backoff.
assert.match(live, /\.put\("behavior", "NON_BLOCKING"\)/, 'long-running phone Agent calls must not silence the Live conversation');
assert.match(live, /\.put\("scheduling", if \(functionName == "cancel_agent_task"\) "SILENT" else "WHEN_IDLE"\)/, 'Agent results must be delivered when the conversation is idle; cancellation acknowledgement stays silent');
assert.match(live, /"name", "cancel_agent_task"/, 'Live Voice must expose an explicit task cancellation tool');
assert.match(html, /if\(functionName==='cancel_agent_task'\)/, 'Live Voice cancellation tool must invoke the Agent cancellation path');
assert.match(html, /cancelAgentTask\('বসের নির্দেশে চলমান কাজ বাতিল করা হয়েছে'\)/, 'explicit Live cancellation must cancel active native and planner work');
assert.match(live, /start_agent_task NON_BLOCKING/, 'Live Voice instructions must require a brief in-progress acknowledgement without claiming completion');
assert.match(live, /\.put\("clientContent"/, 'Live Voice must explicitly prompt one spoken progress acknowledgement while Agent work runs asynchronously');
assert.match(live, /কাজটা শুরু করেছি—শেষ হলে জানাব।/, 'progress acknowledgement must not claim task completion');

assert.match(live, /নেটওয়ার্ক\/API সংযোগ ত্রুটি"\), "connecting"\)/, 'recoverable WebSocket failures must not mark the voice UI stopped before retries');
assert.match(live, /সার্ভার কারণ দেয়নি" \}, "connecting"\)/, 'server-initiated close must preserve the reconnecting UI state');
assert.doesNotMatch(live, /private val authoritativeTaskTools = setOf\([\s\S]{0,100}"start_agent_task"/, 'asynchronous Agent results must not overwrite an unrelated conversation turn');
assert.match(live, /onRecoverableDisconnect: \(\) -> Unit = \{\}/, 'Live session must expose a recoverable-disconnect callback');
assert.match(live, /onRecoverableDisconnect\(\)/, 'unexpected WebSocket failure/close must notify the foreground service');
assert.match(live, /Live setup-এর উত্তর ১২ সেকেন্ডেও আসেনি[\s\S]*?onRecoverableDisconnect\(\)[\s\S]*?stop\(\)/, 'a stalled Live setup must enter the same bounded reconnect path');

assert.match(liveService, /Handler\(Looper\.getMainLooper\(\)\)/, 'reconnect scheduling must be serialized on the service main thread');
assert.match(liveService, /longArrayOf\(1_000L, 3_000L, 6_000L\)/, 'reconnect must use bounded increasing delays');
assert.match(liveService, /reconnectAttempt >= 3/, 'reconnect must stop after three consecutive attempts');
assert.match(liveService, /reconnectHandler\.removeCallbacksAndMessages\(null\)/, 'manual stop/service destroy must cancel pending reconnects');
assert.match(liveService, /failedGeneration == sessionGeneration/, 'stale socket callbacks must not restart an obsolete session');
assert.match(liveService, /30_000L/, 'retry budget must reset only after a stable connected period');
assert.ok(live.includes('.takeIf { it in setOf("Sulafat", "Zephyr", "Achernar", "Vindemiatrix", "Pulcherrima") }'), 'Live Voice selection must be restricted to the approved female voice choices');


assert.match(html, /async function startRuminCamera\(facingMode='environment'\)/, 'camera start must accept an explicit front/rear facing choice');
assert.match(html, /requestedFacing==='user'\?\{exact:'user'\}/, 'front camera selection must request the user-facing camera explicitly');
assert.match(html, /camera_facing_mode:/, 'camera state must expose the actual selected lens');
assert.match(live, /facing_mode/, 'Live Voice camera tool must accept front/rear camera selection');

assert.match(html, /updatePersistentTaskMemory\(activePersistentTaskId,'cancelled'/, 'explicitly cancelled active tasks must be stored as cancelled, not blocked');

assert.match(html, /if\(existingTrack&&existingTrack\.readyState==='live'&&existingFacing===requestedFacing\)return true/, 'starting an already active camera must reuse the stream instead of leaking another one');
assert.match(html, /if\(ruminCameraStream\)stopRuminCamera\(\)/, 'switching camera lenses must stop the previous stream first');

assert.match(html, /requestedFacing==='user'&&actualFacing!=='user'/, 'front camera success must require Android WebView to report the actual user-facing lens');

assert.match(html, /timeoutError=.*সেকেন্ডে উত্তর দেয়নি/, 'provider timeouts must receive a short cooldown so repeated commands skip an unhealthy model');

assert.match(html, /স্মৃতি ও ইতিহাসের সত্যতা/, 'planner must distinguish chat archive, saved facts, and task memory');
assert.match(live, /Live Voice session-এ আলাদা saved-facts তালিকা/, 'Live Voice must not claim facts that were not passed into the session');


// Execute the real askAgentAI function with mocked provider responses. This proves
// malformed JSON is repaired once on the same provider, validated, and never accepted
// as done unless the returned plan satisfies the production schema.
(async () => {
  const plannerStart = html.indexOf('async function askAgentAI(');
  const plannerEnd = html.indexOf('\nfunction parse(s)', plannerStart);
  const normalizerStart = html.indexOf('function normalizeAgentPlan(');
  const validatorEnd = html.indexOf('/* ---------- Main flow ---------- */', normalizerStart);
  assert.ok(plannerStart >= 0 && plannerEnd > plannerStart && normalizerStart > plannerEnd && validatorEnd > normalizerStart,
    'planner, parser, normalizer and validator source ranges must exist');
  const plannerSource = html.slice(plannerStart, plannerEnd) + '\n' +
    html.slice(html.indexOf('function parse(s)', plannerEnd), validatorEnd) +
    '\nthis.ask = askAgentAI;';
  const calls = [];
  const replies = [
    'not-json-from-provider',
    JSON.stringify({ done: false, action: { tool: 'open_app', a: 'YouTube' } })
  ];
  const plannerContext = {
    LS: { get: key => key === 'rumin_gemini_key' ? 'test-gemini-key' : '' },
    providerCoolingDown: () => false,
    status: () => {},
    nativeAiRequest: async (provider, key, messages, extra, timeout, role) => {
      calls.push({ provider, key, messages, timeout, role });
      return replies.shift();
    },
    markProviderCooldown: () => {},
    isProviderCredentialError: () => false,
    add: () => {},
    TOOLS: ['open_app']
  };
  vm.runInNewContext(plannerSource, plannerContext);
  const repaired = await plannerContext.ask([{ r: 'u', t: 'YouTube খোলো' }], 'rules', 'planner');
  const accepted = JSON.parse(repaired);
  assert.equal(accepted.done, false);
  assert.equal(accepted.action.tool, 'open_app');
  assert.equal(accepted.action.a, 'YouTube');
  assert.equal(calls.length, 2, 'exactly one repair request must follow malformed JSON');
  assert.equal(calls[0].provider, 'gemini');
  assert.equal(calls[1].provider, 'gemini', 'repair must stay on the original provider');
  assert.equal(calls[0].role, 'planner');
  assert.equal(calls[1].role, 'planner', 'schema repair must preserve the planner role');
  assert.ok(calls[1].timeout <= 7000, 'repair request must have a hard 7-second timeout');
  assert.ok(calls[1].messages.at(-1).t.includes('not-json-from-provider'), 'repair prompt must retain the malformed output');

  const fallbackCalls = [];
  const fallbackReplies = [
    JSON.stringify({ done: false, action: { tool: 'unknown_tool' } }),
    JSON.stringify({ done: false, action: { tool: 'still_unknown' } }),
    JSON.stringify({ done: true, verified: true, reply: 'Fallback provider returned a valid response.' })
  ];
  const fallbackContext = {
    LS: { get: key => key === 'rumin_gemini_key' ? 'gemini-key' : key === 'rumin_groqcloud_key' ? 'groq-key' : '' },
    providerCoolingDown: () => false,
    status: () => {},
    nativeAiRequest: async (provider, key, messages, extra, timeout, role) => {
      fallbackCalls.push({ provider, timeout, role });
      return fallbackReplies.shift();
    },
    markProviderCooldown: () => {},
    isProviderCredentialError: () => false,
    add: () => {},
    TOOLS: ['open_app']
  };
  vm.runInNewContext(plannerSource, fallbackContext);
  const fallback = JSON.parse(await fallbackContext.ask([{ r: 'u', t: 'Open app' }], 'rules', 'planner'));
  assert.equal(fallback.done, true);
  assert.equal(fallback.reply, 'Fallback provider returned a valid response.');
  assert.deepEqual(fallbackCalls.map(call => call.provider), ['groq', 'groq', 'gemini'],
    'task planning must prefer Groq, repair invalid JSON once on Groq, then fail over to Gemini');
  assert.ok(html.includes("const providerEntries=[\n    ['groq',LS.get('rumin_groqcloud_key')],\n\n    ['gemini',LS.get('rumin_gemini_key')]\n  ];"),
    'task planner provider order must not make Gemini the fixed primary planner');
  console.log('Planner runtime regression passed: same-provider schema repair, bounded timeout, strict validation and provider failover.');
})().catch(error => {
  console.error(error);
  process.exitCode = 1;
});
