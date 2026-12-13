const fs = require('node:fs');
const assert = require('node:assert/strict');

const html = fs.readFileSync('app/src/main/assets/index.html', 'utf8');
const core = fs.readFileSync('app/src/main/java/com/ruminai/app/AgentCore.kt', 'utf8');
const safety = fs.readFileSync('app/src/main/java/com/ruminai/app/NativeSafetyPolicy.kt', 'utf8');
const activity = fs.readFileSync('app/src/main/java/com/ruminai/app/MainActivity.kt', 'utf8');
const accessibility = fs.readFileSync('app/src/main/java/com/ruminai/app/RuminAccessibilityService.kt', 'utf8');

function quotedSet(source, declaration) {
  const start = source.indexOf(declaration);
  assert.ok(start >= 0, 'Native registry declaration must exist: ' + declaration);
  const bodyStart = source.indexOf('(', start) + 1;
  const end = source.indexOf('\n    )', bodyStart);
  assert.ok(bodyStart > 0 && end > bodyStart, 'Native registry declaration must close: ' + declaration);
  return [...source.slice(bodyStart, end).matchAll(/"([^"]+)"/g)].map(item => item[1]);
}

const toolsStart = html.indexOf('const TOOLS=[');
assert.ok(toolsStart >= 0, 'WebView planner tool allowlist must exist');
const toolsBodyStart = html.indexOf('[', toolsStart) + 1;
const toolsEnd = html.indexOf('];', toolsBodyStart);
assert.ok(toolsEnd > toolsBodyStart, 'WebView tool allowlist must close');
const jsTools = [...html.slice(toolsBodyStart, toolsEnd).matchAll(/'([^']+)'/g)].map(item => item[1]);
assert.ok(jsTools.length > 0, 'WebView tool allowlist must not be empty');
assert.equal(new Set(jsTools).size, jsTools.length, 'WebView tool allowlist must not contain duplicates');

const commandTools = quotedSet(core, 'private val commandTools = setOf(');
const accessibilityTools = quotedSet(core, 'private val accessibilityTools = setOf(');
assert.equal(new Set(commandTools).size, commandTools.length, 'Native command registry must not contain duplicates');
assert.equal(new Set(accessibilityTools).size, accessibilityTools.length, 'Native accessibility registry must not contain duplicates');

const nativeTools = new Set([...commandTools, ...accessibilityTools]);
assert.deepEqual(jsTools.filter(tool => !nativeTools.has(tool)), [],
  'Every WebView-plannable tool must be accepted by the native registry');
assert.deepEqual([...nativeTools].filter(tool => !jsTools.includes(tool)), [],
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
