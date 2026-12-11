const fs = require('node:fs');
const assert = require('node:assert/strict');
const html = fs.readFileSync('app/src/main/assets/index.html', 'utf8');
const core = fs.readFileSync('app/src/main/java/com/ruminai/app/AgentCore.kt', 'utf8');
const native = fs.readFileSync('app/src/main/java/com/ruminai/app/MainActivity.kt', 'utf8');
const scheduler = fs.readFileSync('app/src/main/java/com/ruminai/app/RuminReminderScheduler.kt', 'utf8');
const manifest = fs.readFileSync('app/src/main/AndroidManifest.xml', 'utf8');
for (const tool of ['schedule_reminder','cancel_reminder','list_reminders']) {
  assert.ok(html.includes("'" + tool + "'"), tool + ' must be exposed to the planner');
  assert.ok(core.includes('"' + tool + '"'), tool + ' must be allowlisted natively');
  assert.ok(native.includes('action == "' + tool + '"'), tool + ' must have a native implementation');
}
assert.match(scheduler, /setAndAllowWhileIdle/, 'background reminders must use an idle-safe alarm');
assert.match(scheduler, /rescheduleAll/, 'scheduled reminders must recover after reboot');
assert.match(scheduler, /areNotificationsEnabled/, 'reminder delivery must respect notification permission');
assert.match(scheduler, /MAX_FUTURE_MS/, 'reminder dates must be bounded');
assert.match(manifest, /RECEIVE_BOOT_COMPLETED/);
assert.match(manifest, /RuminReminderReceiver/);
assert.doesNotMatch(scheduler, /setExactAndAllowWhileIdle/, 'do not claim exact-alarm capability without permission');
console.log('PASS: reminder tools, permission gate, bounded schedule, reboot recovery and inexact alarm contract');
