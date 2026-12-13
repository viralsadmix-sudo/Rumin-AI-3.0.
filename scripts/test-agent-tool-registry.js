const fs = require('node:fs');
const assert = require('node:assert/strict');

const html = fs.readFileSync('app/src/main/assets/index.html', 'utf8');
const core = fs.readFileSync('app/src/main/java/com/ruminai/app/AgentCore.kt', 'utf8');
const safety = fs.readFileSync('app/src/main/java/com/ruminai/app/NativeSafetyPolicy.kt', 'utf8');
const activity = fs.readFileSync('app/src/main/java/com/ruminai/app/MainActivity.kt', 'utf8');
const accessibility = fs.readFileSync('app/src/main/java/com/ruminai/app/RuminAccessibilityService.kt', 'utf8');

function quotedSet(source, name) {
  const escaped = name.replace(/[.*+?^${}()|[\]\\]/g, '\\$&');
  const match = source.match(new RegExp('private val ' + escaped + ' = setOf\\(([\\s\\S]*?)\\n    \\)'));
  assert.ok(match, 'Native registry set must exist: ' + name);
  return [...match[1].matchAll(/"([^"]+)"/g)].map(item => item[1]);
}

const jsMatch = html.match(/const TOOLS=\\[([\\s\\S]*?)\\];/);
assert.ok(jsMatch, 'WebView planner tool allowlist must exist');
const jsTools = [...jsMatch[1].matchAll(/'([^']+)'/g)].map(item => item[1]);
assert.ok(jsTools.length > 0, 'WebView tool allowlist must not be empty');
assert.equal(new Set(jsTools).size, jsTools.length, 'WebView tool allowlist must not contain duplicates');

const commandTools = quotedSet(core, 'commandTools');
const accessibilityTools = quotedSet(core, 'accessibilityTools');
assert.equal(new Set(commandTools).size, commandTools.length, 'Native command registry must not contain duplicates');
assert.equal(new Set(accessibilityTools).size, accessibilityTools.length, 'Native accessibility registry must not contain duplicates');

const nativeTools = new Set([...commandTools, ...accessibilityTools]);
const missingNative = jsTools.filter(tool => !nativeTools.has(tool));
const missingWeb = [...nativeTools].filter(tool => !jsTools.includes(tool));
assert.deepEqual(missingNative, [], 'Every WebView-plannable tool must be accepted by the native registry');
assert.deepEqual(missingWeb, [], 'Every native registered tool must be exposed in the WebView allowlist');

const approvalMatch = safety.match(/private val approvalActions = setOf\\(([\\s\\S]*?)\\n    \\)/);
assert.ok(approvalMatch, 'Native approval policy must expose its protected action set');
const approvalActions = [...approvalMatch[1].matchAll(/"([^"]+)"/g)].map(item => item[1]);
for (const action of [
  'call', 'sms', 'reply_sms',
  'whatsapp_text', 'whatsapp_business_text',
  'whatsapp_voice', 'whatsapp_business_voice',
  'power', 'writesettings'
]) {
  assert.ok(approvalActions.includes(action), 'Consequential action must require native approval: ' + action);
}

assert.match(activity, /actualAction == "type_text" && RuminAccessibilityService\.hasSensitiveEditableField\(\)/,
  'Sensitive editable fields must be guarded before generic text insertion');
assert.match(accessibility, /RuminTextInputPolicy\.isSensitiveField/,
  'Accessibility text insertion must block password/PIN/OTP fields');
assert.match(accessibility, /fieldHasExactText/,
  'Text insertion must verify the exact value from a refreshed editor node');
assert.match(activity, /structuredSocialCommit/,
  'Social publish/send actions must use the structured native approval gate');

console.log(
  'Agent tool registry contract passed: ' + jsTools.length +
  ' WebView tools match the native registry; consequential actions retain native approval; text entry and social commits remain guarded.'
);
