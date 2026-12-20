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
requireMatch(main, /RuminChatHistoryStore\.loadRecent\(this@MainActivity, 30\)/,'Live Voice start must load the durable local conversation archive.');
requireMatch(main, /EXTRA_CONVERSATION_HISTORY/,'MainActivity must pass archived history to the Live Voice service.');
requireMatch(service, /conversationHistory = intent\.getStringExtra\(EXTRA_CONVERSATION_HISTORY\)/,'Live Voice service must retain the restored conversation context.');
requireMatch(service, /conversationHistory\s*\n\s*\)/,'Live Voice session and reconnects must receive the retained context.');
requireMatch(live, /initialConversationHistory/,'Gemini Live must accept persisted conversation context.');
requireMatch(live, /recentConversationContext\(\)/,'Gemini Live setup must inject recent conversation context.');
requireMatch(live, /নিজে থেকে কথা শুরু করবে না[\s\S]{0,220}কীভাবে সাহায্য করতে পারি/,'Live Voice system instruction must prohibit unsolicited greetings and generic help prompts.');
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
