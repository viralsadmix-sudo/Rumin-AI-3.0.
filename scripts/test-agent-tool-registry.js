const fs = require('node:fs');
const assert = require('node:assert/strict');

const html = fs.readFileSync('app/src/main/assets/index.html', 'utf8');
const core = fs.readFileSync('app/src/main/java/com/ruminai/app/AgentCore.kt', 'utf8');
const safety = fs.readFileSync('app/src/main/java/com/ruminai/app/NativeSafetyPolicy.kt', 'utf8');
const activity = fs.readFileSync('app/src/main/java/com/ruminai/app/MainActivity.kt', 'utf8');
const accessibility = fs.readFileSync('app/src/main/java/com/ruminai/app/RuminAccessibilityService.kt', 'utf8');
const liveVoice = fs.readFileSync('app/src/main/java/com/ruminai/app/GeminiLiveVoice.kt', 'utf8');

function quotedSet(source, declaration) {
  const start = source.indexOf(declaration);
  assert.ok(start >= 0, 'Native registry declaration must exist: ' + declaration);
  const bodyStart = source.indexOf('(', start) + 1;
  const end = source.indexOf('\n    )', bodyStart);
  assert.ok(bodyStart > 0 && end > bodyStart, 'Native registry declaration must close: ' + declaration);
  return [...source.slice(bodyStart, end).matchAll(/"([^"]+)"/g)].map(item => item[1]);
}

const toolsStart = html.indexOf('const BASE_TOOLS=[');
assert.ok(toolsStart >= 0, 'WebView planner tool allowlist must exist');
const toolsBodyStart = html.indexOf('[', toolsStart) + 1;
const toolsEnd = html.indexOf('];', toolsBodyStart);
assert.ok(toolsEnd > toolsBodyStart, 'WebView tool allowlist must close');
const jsTools = [...html.slice(toolsBodyStart, toolsEnd).matchAll(/'([^']+)'/g)].map(item => item[1]);
assert.ok(jsTools.length > 0, 'WebView tool allowlist must not be empty');
assert.match(html, /let TOOLS=BASE_TOOLS\\.slice\\(\\)/, 'runtime planner registry must initialize from the base tools');
assert.match(html, /TOOLS=BASE_TOOLS\\.filter\\(tool=>!ACC\\.includes\\(tool\\)\\|\\|accessibility\\)/, 'runtime planner registry must hide Accessibility-only tools when service is unavailable');
assert.equal(new Set(jsTools).size, jsTools.length, 'WebView tool allowlist must not contain duplicates');

const commandTools = quotedSet(core, 'private val commandTools = setOf(');
const accessibilityTools = quotedSet(core, 'private val accessibilityTools = setOf(');
assert.equal(new Set(commandTools).size, commandTools.length, 'Native command registry must not contain duplicates');
assert.equal(new Set(accessibilityTools).size, accessibilityTools.length, 'Native accessibility registry must not contain duplicates');

// Visual lifecycle tools are intentionally executed by the WebView visual dispatcher,
// not the generic AgentCore native registry. Verify that routing explicitly and
// compare only the remaining tools against the native registry.
const visualTools = [
  'get_rumin_visual_capabilities', 'start_live_camera', 'capture_camera_photo',
  'analyze_camera_photo', 'stop_live_camera'
];
assert.deepEqual(jsTools.filter(tool => visualTools.includes(tool)).sort(), [...visualTools].sort(),
  'All visual lifecycle tools must be exposed in the WebView planner');
assert.match(html, /if\(agentRun\)\{pendingUserCommands\.push\(String\(goal\|\|''\)\);return \{ok:false,queued:true,verified:false/,
  'A queued task must never be reported as successful before it starts');
assert.ok(liveVoice.includes('modelName = "models/gemini-4-live"'),
  'Gemini Live Voice must use the current Gemini 4 Live model');
assert.ok(!liveVoice.includes('start_screen_share') && !liveVoice.includes('stop_screen_share'),
  'Gemini Live must not expose disabled Screen Share tools');
assert.ok(liveVoice.includes('realtimeInput').valueOf() && liveVoice.includes('put("video", video)'),
  'Gemini Live must receive actual JPEG video frames, not only OCR summaries');
assert.ok(!fs.existsSync('app/src/main/java/com/ruminai/app/RuminScreenShareService.kt') &&
  !activity.includes('MediaProjectionManager') &&
  !html.includes('start_screen_share') && !html.includes('stop_screen_share'),
  'Screen Share implementation, permission bridge, and planner tools must be fully disabled');
assert.ok(liveVoice.includes('কথার ভঙ্গি হবে নরম, যত্নশীল, স্বাভাবিক ও সংক্ষিপ্ত'),
  'Gemini Live must use a warm and gentle Bengali response style');
assert.ok(html.includes("function system(extra='',role='intent')"),
  'AI system prompt must distinguish Intent Router and Agent Planner modes');
assert.ok(html.includes('Agent Planner mode: এই অনুরোধে শুধু Agent Planner schema অনুসরণ করবে'),
  'Planner requests must not receive the conflicting Intent Router JSON schema');
assert.ok(html.includes('nativeAiRequest(provider,key,msgs,extra,plannerTimeout,role)'),
  'The planner role must be preserved through provider requests');
assert.ok(html.includes('value.verified===true'),
  'A completed Agent plan must include explicit verification evidence');
assert.ok(html.includes('if(normalized.done===undefined)'),
  'A single explicit legacy action must be normalized without inventing an action');
assert.ok(html.includes('function callRuminVisualTool('),
  'Visual lifecycle tools must have a dedicated local dispatcher');
assert.ok(html.includes('id="visualRuntimeDom" style="display:none!important"') &&
  !html.includes('id="cameraPanel"') &&
  !html.includes('id="startRuminCamera" type="button" style='),
  'Camera controls must not be exposed as Home-screen buttons; runtime nodes stay hidden');
assert.match(html, /if\(Object\.prototype\.hasOwnProperty\.call\(visualIntents,functionName\)\)[\s\S]*?const result=await agent\(goal\)[\s\S]*?sendLiveToolResult\(callId,functionName,result/,
  'Gemini Live visual intents must be executed by Rumin Agent before Live speaks the result');
assert.match(html, /if\(\['get_rumin_visual_capabilities'[\s\S]*?'stop_live_camera'\]\.includes\(tool\)\)return callRuminVisualTool\(tool,a,b\)/,
  'Visual lifecycle tools must route through the dedicated dispatcher');
const nativeTools = new Set([...commandTools, ...accessibilityTools]);
const nativePlannerTools = jsTools.filter(tool => !visualTools.includes(tool));
assert.deepEqual(nativePlannerTools.filter(tool => !nativeTools.has(tool)), [],
  'Every native WebView-plannable tool must be accepted by the native registry');
assert.deepEqual([...nativeTools].filter(tool => !nativePlannerTools.includes(tool)), [],
  'Every native registered tool must be exposed in the WebView allowlist');

const approvalActions = quotedSet(safety, 'private val approvalActions = setOf(');
for (const action of [
  'call', 'sms', 'reply_sms',
  'whatsapp_text', 'whatsapp_business_text',
  'whatsapp_voice', 'whatsapp_business_voice',
  'power', 'writesettings'
]) {
  assert.ok(approvalActions.includes(action), 'Consequential action must require native approval: ' + action);
}

assert.ok(activity.includes('actualAction == "type_text" && RuminAccessibilityService.hasSensitiveEditableField()'),
  'Sensitive editable fields must be guarded before generic text insertion');
assert.ok(accessibility.includes('RuminTextInputPolicy.isSensitiveField'),
  'Accessibility text insertion must block password/PIN/OTP fields');
assert.ok(accessibility.includes('fieldHasExactText'),
  'Text insertion must verify the exact value from a refreshed editor node');
assert.ok(activity.includes('structuredSocialCommit'),
  'Social publish/send actions must use the structured native approval gate');

console.log(
  'Agent tool registry contract passed: ' + jsTools.length +
  ' WebView tools match the native registry; consequential actions retain native approval; text entry and social commits remain guarded.'
);
