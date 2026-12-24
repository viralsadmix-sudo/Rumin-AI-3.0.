const fs = require('node:fs');
const path = require('node:path');
const assert = require('node:assert/strict');
const root = path.resolve(__dirname, '..');
const read = p => fs.readFileSync(path.join(root, p), 'utf8');

const broker = read('app/src/main/java/com/ruminai/app/RuminSupabaseMemoryBroker.kt');
const worker = read('app/src/main/java/com/ruminai/app/RuminCentralMemorySyncWorker.kt');
const activity = read('app/src/main/java/com/ruminai/app/MainActivity.kt');
const store = read('app/src/main/java/com/ruminai/app/RuminCentralSyncStore.kt');
const restorer = read('app/src/main/java/com/ruminai/app/RuminCentralMemorySnapshotRestorer.kt');
const crypto = read('app/src/main/java/com/ruminai/app/RuminCentralMemoryCrypto.kt');
const gradle = read('app/build.gradle.kts');
const workflow = read('.github/workflows/build-apk.yml');
const html = read('app/src/main/assets/index.html');
const schema = read('supabase/migrations/20261224133915_rumin_app_memory_private_encrypted.sql');
const restrictiveSchema = read('supabase/migrations/20261224135232_rumin_app_memory_anonymous_restrictive_policy.sql');

assert.ok(broker.includes('/auth/v1/signup'), 'first use must create a Supabase anonymous session');
assert.ok(broker.includes('/auth/v1/token?grant_type=refresh_token'), 'background sync must refresh expiring sessions');
assert.ok(broker.includes('/auth/v1/user'), 'memory rows must use the authenticated Supabase user ID');
assert.ok(broker.includes('/rest/v1/$TABLE?on_conflict=user_id') && broker.includes('private const val TABLE = "rumin_app_memory"'), 'memory must be upserted into the private per-user row');
assert.ok(broker.includes('setRequestProperty("apikey", publishableKey())'), 'requests must include the public publishable key');
assert.ok(broker.includes('setRequestProperty("Authorization", "Bearer $accessToken")'), 'database requests must use the Supabase user JWT');
assert.ok(broker.includes('RuminCentralSyncStore.saveSupabaseToken(context, rotatedRefresh)'), 'rotated refresh tokens must be persisted encrypted');
assert.ok(broker.includes('MEMORY_NOT_FOUND'), 'first-use empty memory must be distinguished from a network/auth failure');
assert.ok(broker.includes('.put("syncToken", session.refreshToken)'), 'memory reads must return any rotated refresh token to the worker');
assert.ok(broker.includes('.put("accessToken", session.accessToken)'), 'memory reads must return the matching access token for the upload phase');
assert.ok(broker.includes('@Synchronized\n    private fun refreshSession'), 'concurrent workers must serialize refresh-token rotation');
assert.ok(broker.includes('validateEnvelope(envelope)'), 'only the expected encrypted memory envelope may be uploaded');
assert.doesNotMatch(broker, /service[_-]?role|SUPABASE_SERVICE_ROLE/i, 'service-role credentials must never be embedded in the app');

assert.ok(worker.includes('synchronized(SYNC_LOCK)') && worker.includes('private fun performSync(): Result'), 'periodic and immediate workers must not race and overwrite newer snapshots');
assert.ok(worker.includes('RuminSupabaseMemoryBroker.download(applicationContext, token)'), 'background worker must read from Supabase');
assert.ok(worker.includes('RuminCentralSyncStore.loadSupabaseToken(applicationContext)'), 'background worker must not reuse a legacy Drive broker token');
assert.ok(worker.includes('RuminSupabaseMemoryBroker.upload(applicationContext, activeToken, encrypted, activeAccessToken)'), 'background worker must write encrypted snapshots to Supabase');
assert.ok(worker.includes('RuminCentralMemorySnapshotMerger.merge(mergedSnapshot, remote)'), 'remote and local memory must be merged before upload');
assert.ok(worker.includes('RuminCentralMemorySnapshotRestorer.restore(applicationContext, mergedSnapshot)'), 'background sync must restore all merged native memory domains locally');
assert.ok(activity.includes('RuminCentralMemorySnapshotRestorer.restore(this@MainActivity, mergedSnapshot)'), 'first connect must restore previously saved remote memory locally');
assert.ok(restorer.includes('RuminSavedMemoryStore.save') && restorer.includes('RuminChatHistoryStore.importLegacy') && restorer.includes('RuminTaskMemoryStore.restoreMerge') && restorer.includes('AgentTaskStore.restoreIfEmpty'), 'snapshot restore must include facts, chat history, tasks and agent checkpoint');
assert.ok(worker.includes('val activeToken = download.optString("syncToken").ifBlank { token }'), 'worker must use the rotated refresh token returned by download');
assert.ok(worker.includes('RuminSupabaseMemoryBroker.upload(applicationContext, activeToken, encrypted, activeAccessToken)'), 'upload must reuse the access token from the same refresh cycle');
assert.ok(worker.includes('message.contains("refresh token", ignoreCase = true)'), 'invalid refresh tokens must stop retrying instead of looping forever');
assert.ok(worker.includes('markSynced(applicationContext, mergedSnapshot)'), 'success status must be recorded only after upload succeeds');

assert.ok(activity.includes('executeSupabaseCentralMemoryOperation("central_enroll"'), 'Connect action must use Supabase directly without Google OAuth');
assert.ok(activity.includes('executeSupabaseCentralMemoryOperation("central_restore"'), 'Restore action must use Supabase directly');
assert.ok(activity.includes('RuminSupabaseMemoryBroker.revoke(this@MainActivity, token)'), 'disconnect must revoke the Supabase session');
assert.ok(activity.includes('download.getJSONObject("envelope"), password'), 'existing remote memory must be unlocked before enrollment is saved');
assert.ok(activity.includes('RuminCentralSyncStore.saveSupabaseToken(this@MainActivity, refreshToken)'), 'refresh token must be saved only after the memory password has unlocked the archive');
assert.ok(!activity.includes('RuminCentralSyncStore.saveToken(this@MainActivity, refreshToken)'), 'Supabase must never write its refresh token into the legacy Drive token slot');
assert.ok(activity.includes('window.onRuminDriveMemoryRestored && window.onRuminDriveMemoryRestored('), 'both connect and restore must hydrate browser memory from the saved snapshot');

assert.ok(store.includes('RuminCentralMemoryCrypto.sealLocal'), 'refresh token must be protected by Android Keystore encryption');
assert.ok(store.includes('SUPABASE_TOKEN = "supabase_refresh_token"'), 'Supabase refresh token must have a dedicated storage slot');
assert.ok(store.includes('fun loadSupabaseToken(context: Context)'), 'Supabase broker token must be read separately from the legacy Drive token');
const supabaseTokenSave = store.slice(store.indexOf('fun saveSupabaseToken'), store.indexOf('fun loadSupabaseToken'));
assert.ok(supabaseTokenSave.includes('require(token.isNotBlank())') && !supabaseTokenSave.includes('token.length'), 'opaque Supabase refresh tokens must not be rejected by an undocumented minimum-length assumption');
assert.ok(store.includes('check(saved) { "Supabase refresh token'), 'encrypted refresh-token persistence failures must report a useful error');
assert.ok(store.includes('fun clearSupabaseToken(context: Context)'), 'disconnect must preserve any legacy Drive broker token');
assert.ok(crypto.includes('AES/GCM/NoPadding') && crypto.includes('PBKDF2WithHmacSHA256'), 'cloud memory must remain client-side AES-GCM encrypted with a passphrase-wrapped key');
assert.ok(crypto.includes('fun initializeForEmptySupabase(context: Context, passphrase: String)'), 'an empty Supabase archive must recover from a stale local wrapped key without changing existing remote archives');
assert.ok(activity.includes('RuminCentralMemoryCrypto.initializeForEmptySupabase(this@MainActivity, password)'), 'first-time Supabase enrollment must use the empty-remote key initializer');
assert.ok(gradle.includes('https://jzhrngxneitdbzqtxbdn.supabase.co'), 'app must point at the existing private Supabase project');
assert.ok(gradle.includes('sb_publishable_GP3dDb7FxN9we15tRGTvvg_O3bYH_Vx'), 'app must use the configured publishable key');
assert.doesNotMatch(gradle, /service[_-]?role|SUPABASE_SERVICE_ROLE/i, 'Gradle must not contain a service-role key');
assert.ok(workflow.includes('node scripts/test-supabase-memory.js'), 'APK workflow must run the Supabase memory contract test');
assert.ok(!workflow.includes('RUMIN_CENTRAL_BROKER_URL') && !workflow.includes('Verify deployed Central Drive broker build'), 'APK build must not depend on the old Apps Script broker health check');
assert.ok(html.includes('Private Supabase Memory — Automatic Sync'), 'Settings must identify the private Supabase memory backend');
assert.ok(html.includes('Supabase Memory Restore'), 'Settings must expose a Supabase restore action');
const memoryCapabilitySource = html.match(/const memoryCapabilityIntent=([^;]+);/)?.[1] || '';
assert.ok(memoryCapabilitySource.includes('মেমোরি|স্মৃতি|memory') && memoryCapabilitySource.includes('আছে|নাই|নেই|না|রয়েছে|রয়েছে'), 'deterministic memory capability matcher must recognize Bengali memory availability wording');
const memoryCapabilityMatcher = new RegExp(memoryCapabilitySource.slice(1, memoryCapabilitySource.lastIndexOf('/')), 'i');
for (const phrase of ['তোমার মেমোরি এখন নাই, মানে?', 'তোমার মেমোরি আছে?', 'আমার স্মৃতি নেই']) {
  assert.ok(memoryCapabilityMatcher.test(phrase), 'memory capability matcher must recognize: ' + phrase);
}
assert.ok(html.includes('হ্যাঁ বস, Rumin-এ ফোনের app-private Native Persistent Memory আছে।'), 'memory capability answers must describe the actual local persistent memory instead of blanket-denying memory');
assert.ok(!html.includes('Google Account যাচাই করে Admin Central Drive-এ Automatic Sync'), 'Supabase sync must not require Google OAuth');

assert.ok(schema.includes('enable row level security'), 'memory table must have RLS enabled');
assert.ok(schema.includes('auth.uid()'), 'RLS must scope rows to the authenticated user');
assert.ok(schema.includes("auth.jwt() ->> 'is_anonymous'"), 'only this private anonymous-app identity may access the memory table');
assert.ok(schema.includes('revoke all on table public.rumin_app_memory from anon, authenticated'), 'default client grants must be revoked before least-privilege grants');
assert.ok(schema.includes('grant select, insert, update, delete on table public.rumin_app_memory to authenticated'), 'authenticated user gets only required table operations');
assert.ok(restrictiveSchema.includes('as restrictive') && restrictiveSchema.includes('for all') && restrictiveSchema.includes("auth.jwt() ->> 'is_anonymous'"), 'future permissive policies must not bypass the anonymous-only access guard');

console.log('Supabase private encrypted memory contract checks passed.');
