const fs = require('node:fs');
const path = require('node:path');
const root = path.resolve(__dirname, '..');
const assert = require('node:assert/strict');

const read = filePath => fs.readFileSync(path.join(root, filePath), 'utf8');
const broker = read('app/src/main/java/com/ruminai/app/RuminCentralMemoryBroker.kt');
const worker = read('app/src/main/java/com/ruminai/app/RuminCentralMemorySyncWorker.kt');
const store = read('app/src/main/java/com/ruminai/app/RuminCentralSyncStore.kt');
const activity = read('app/src/main/java/com/ruminai/app/MainActivity.kt');
const html = read('app/src/main/assets/index.html');
const script = read('backend/apps-script-drive-broker/Code.gs');

assert.ok(broker.includes('.put("envelope", JSONObject(envelope.toString()))'), 'Android upload must nest the encrypted payload in body.envelope');
assert.ok(script.includes('const envelope = body.envelope;'), 'Apps Script must read the nested envelope');
assert.ok(script.includes('MAX_CIPHERTEXT_BYTES = 10 * 1024 * 1024'), 'ciphertext limit must match Android decryption limit');
assert.ok(script.includes('MAX_ENVELOPE_BYTES = Math.ceil(MAX_CIPHERTEXT_BYTES * 4 / 3)'), 'stored envelope limit must account for base64 expansion');
assert.ok(script.includes('MAX_REQUEST_BODY_CHARS = MAX_ENVELOPE_BYTES + 64 * 1024'), 'request guard must include JSON wrapper overhead');
assert.ok(worker.includes('if (!response.optBoolean("ok"))'), 'worker must not mark a broker rejection as synced');
assert.ok(worker.includes('TOKEN_INVALID", "TOKEN_REVOKED'), 'invalid/revoked device tokens must stop retrying');
assert.ok(worker.includes('markSyncStarted(applicationContext)'), 'worker must persist active state');
assert.ok(worker.includes('markSyncRetrying(applicationContext, message)'), 'worker must persist retry state');
assert.ok(worker.includes('markSyncFailed(applicationContext, message)'), 'worker must persist terminal failure');
const unchangedSnapshotBranch = worker.split('if (RuminCentralSyncStore.isSnapshotAlreadySynced(applicationContext, snapshot)) {')[1].split('RuminCentralSyncStore.markSyncStarted(applicationContext)')[0];
assert.ok(unchangedSnapshotBranch.includes('markSnapshotAlreadySynced(applicationContext)'), 'unchanged snapshots must clear stale state');
assert.ok(!unchangedSnapshotBranch.includes('markSynced(applicationContext, snapshot)'), 'skipped uploads must not advance the last successful upload timestamp');
assert.ok(store.includes('fun syncStatus(context: Context): String'), 'store must expose current sync state');
assert.ok(store.includes('fun lastSyncError(context: Context): String'), 'store must expose last sync error');
assert.ok(store.includes('putString(SYNC_STATUS, "synced")'), 'successful upload must persist success state');
assert.ok(store.includes('fun markSnapshotAlreadySynced(context: Context)'), 'unchanged snapshots must clear stale pending state');
assert.ok(worker.includes('markSnapshotAlreadySynced(applicationContext)'), 'unchanged snapshots must not change last upload time but must clear stale state');
assert.ok(activity.includes('প্রথম encrypted Memory Upload queue-তে রাখা হয়েছে'), 'enrollment must report queued upload, not completed sync');
assert.ok(!activity.includes('Central Admin Drive-এ স্বয়ংক্রিয় Memory Sync চালু হয়েছে'), 'old false-success message must be removed');
assert.ok(activity.includes('fun getCentralMemorySyncStatus(): String'), 'native bridge must expose sync state');
assert.ok(html.includes("syncState==='retrying'"), 'Settings must show retry state');
assert.ok(html.includes("syncState==='failed'"), 'Settings must show terminal failure');

console.log('Central Drive broker contract and honest sync-state regression tests passed.');
