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
]) {
  assert.equal(context.detect(text), true, 'explicit screenshot request must route to Screen Agent: ' + text);
}
for (const text of [
  'স্ক্রিনশট কীভাবে নিতে হয়?',
  'screenshot কী?',
  'আমার স্ক্রিনে কী লেখা আছে?'
]) {
  assert.equal(context.detect(text), false, 'screen explanation/read request must not trigger capture: ' + text);
}

assert.match(html, /const TOOLS=\['open_app','list_apps','screenshot'/, 'screenshot must be exposed to the Planner');
const core = fs.readFileSync('app/src/main/java/com/ruminai/app/AgentCore.kt', 'utf8');
assert.match(core, /"open_app", "list_apps", "screenshot"/, 'screenshot must be registered in native command tools');

const main = fs.readFileSync('app/src/main/java/com/ruminai/app/MainActivity.kt', 'utf8');
const actionStart = main.indexOf('if (action == "screenshot") {');
assert.ok(actionStart >= 0, 'NativeBridge must execute screenshot tool');
const action = main.slice(actionStart, actionStart + 2600);
assert.match(action, /captureActionReportScreenshot/, 'screenshot command must call the Accessibility screenshot capture');
assert.match(action, /shareActionReportScreenshot/, 'saved screenshot must be offered through Android share sheet');
assert.match(action, /screenshotCaptured/, 'success must depend on actual screenshot capture result');
assert.match(action, /screenshotError/, 'capture failures must be surfaced');

const service = fs.readFileSync('app/src/main/java/com/ruminai/app/RuminAccessibilityService.kt', 'utf8');
const captureStart = service.indexOf('private fun captureActionReportScreenshot');
assert.ok(captureStart >= 0, 'Accessibility service screenshot implementation must exist');
const capture = service.slice(captureStart, captureStart + 4300);
assert.match(capture, /Build\.VERSION\.SDK_INT < 30/, 'must disclose unsupported Android screenshot API versions');
assert.match(capture, /hasSensitiveEditableField\(\)/, 'must refuse screenshots while sensitive fields are open');
assert.match(capture, /FileOutputStream\(file\)/, 'must persist captured image bytes');
assert.match(capture, /FileProvider\.getUriForFile/, 'must expose a safe content URI, not a raw filesystem path');
assert.match(capture, /sha256|SHA-256/, 'must hash the saved screenshot for evidence');
console.log('Screen capture contract passed: natural intent, Planner/native tool registration, actual saved image, sensitive-field protection, and share handoff.');
