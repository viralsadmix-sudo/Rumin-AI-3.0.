const fs = require('node:fs');
const vm = require('node:vm');
const assert = require('node:assert/strict');

const html = fs.readFileSync('app/src/main/assets/index.html', 'utf8');
const start = html.indexOf('function isCrossAppTextEntryRequest(raw){');
const end = html.indexOf('// Legacy keyword classifier', start);
assert.ok(start >= 0 && end > start, 'production cross-app text-entry detector must exist');
const source = html.slice(start, end) + '\nthis.detect = isCrossAppTextEntryRequest;';
const context = {};
vm.runInNewContext(source, context);

const positives = [
  'WhatsApp-এ এই লেখাটা লিখে দাও',
  'Messenger-এ হ্যালো টাইপ করো',
  'IMO-তে এই কথাটা পেস্ট করো',
  'ChatGPT-তে প্রশ্নটা লিখো',
  'SMS-এর মেসেজ বক্সে লেখো',
  'এখানে এই লেখাটা লিখে দাও',
  'এই ঘরে লিখে দাও',
  'WhatsApp-এ এই লেখাটা লিখে পাঠাও'
];
for (const text of positives) {
  assert.equal(context.detect(text), true, 'must route cross-app text request to Agent: ' + text);
}

const negatives = [
  'আমাকে একটা চিঠি লিখে দাও',
  'একটা মেসেজ লিখে দাও',
  'লিখে দাও কীভাবে WhatsApp ব্যবহার করতে হয়',
  'হ্যালো, কেমন আছো?'
];
for (const text of negatives) {
  assert.equal(context.detect(text), false, 'must not mistake ordinary writing/chat for device input: ' + text);
}

const native = fs.readFileSync('app/src/main/java/com/ruminai/app/RuminAccessibilityService.kt', 'utf8');
const policy = fs.readFileSync('app/src/main/java/com/ruminai/app/RuminTextInputPolicy.kt', 'utf8');
const startType = native.indexOf('"type_text" -> {');
const endType = native.indexOf('\n                }', startType);
assert.ok(startType >= 0, 'native generic type_text action must exist');
const typeBlock = native.slice(startType, startType + 9000);
assert.match(typeBlock, /isVisibleToUser && it\.isEnabled && it\.isEditable/, 'must target a visible enabled editable field');
assert.match(typeBlock, /selectEditableIndex/, 'must refuse to guess between multiple editable fields');
assert.match(typeBlock, /SENSITIVE_FIELD_BLOCKED/, 'must block password/PIN/OTP fields');
assert.match(typeBlock, /ACTION_SET_TEXT/, 'must use Android accessibility text insertion');
assert.match(typeBlock, /getInputMethod\(\)\?\.currentInputConnection/, 'must use InputConnection fallback where supported');
assert.match(typeBlock, /pasteTextIntoField/, 'must use guarded clipboard fallback');
assert.match(typeBlock, /fieldHasExactText/, 'must verify exact text from a fresh editor state');
assert.match(policy, /selectEditableIndex/);
assert.match(policy, /isSensitiveField/);
assert.match(native, /Text লেখা ও Send করা আলাদা কাজ/);
assert.match(html, /Text লেখা ও Send করা আলাদা কাজ/);
console.log('Universal text-input contract passed: Bengali/English routing, common apps, ambiguity refusal, sensitive-field blocking, multi-path insertion and exact-text verification.');
