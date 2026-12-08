const fs = require('node:fs');
const assert = require('node:assert/strict');

const activity = fs.readFileSync('app/src/main/java/com/ruminai/app/MainActivity.kt', 'utf8');
const html = fs.readFileSync('app/src/main/assets/index.html', 'utf8');
const manifest = fs.readFileSync('app/src/main/AndroidManifest.xml', 'utf8');
const paths = fs.readFileSync('app/src/main/res/xml/rumin_share_paths.xml', 'utf8');
const gradle = fs.readFileSync('app/build.gradle.kts', 'utf8');
const workflow = fs.readFileSync('.github/workflows/build-apk.yml', 'utf8');

for (const bridge of ['checkForAppUpdate', 'downloadAndInstallUpdate']) {
  assert.ok(activity.includes(bridge), 'Native update bridge missing: ' + bridge);
}
assert.ok(activity.includes('signerDigests'), 'Downloaded APK signer fingerprint comparison missing');
assert.ok(activity.includes('MessageDigest.getInstance("SHA-256")'), 'Certificate SHA-256 fingerprint missing');
assert.ok(activity.includes('signerDigests(installed) != signerDigests(archive)'), 'Update must reject a mismatched signing certificate');
assert.ok(activity.includes('archive.packageName != packageName'), 'Update must reject a different application ID');
assert.ok(activity.includes('newCode <= oldCode'), 'Update must reject downgrade/equal versionCode');
assert.ok(activity.includes('ACTION_MANAGE_UNKNOWN_APP_SOURCES'), 'Unknown-app install permission flow missing');
assert.ok(activity.includes('FileProvider.getUriForFile'), 'Installer must receive a scoped content URI');
assert.ok(activity.includes('waitingForInstallPermission'), 'Installer permission resume path missing');
for (const id of ['checkRuminUpdate', 'downloadRuminUpdate', 'ruminUpdateStatus', 'ruminUpdateNotes']) {
  assert.ok(html.includes(id), 'Settings update UI missing: ' + id);
}
assert.ok(html.includes('onRuminUpdateCheck'), 'Update check callback missing');
assert.ok(html.includes('onRuminUpdateDownload'), 'Update download callback missing');
assert.ok(manifest.includes('android.permission.REQUEST_INSTALL_PACKAGES'), 'APK install permission declaration missing');
assert.ok(paths.includes('name="rumin_updates"') && paths.includes('path="updates/"'), 'Scoped update cache path missing');
assert.ok(gradle.includes('RUMIN_VERSION_CODE') && gradle.includes('RUMIN_VERSION_NAME'), 'Gradle release version injection missing');
assert.ok(workflow.includes('RUMIN_KEYSTORE_BASE64'), 'Release keystore secret validation missing');
assert.ok(workflow.includes('EXPECTED_CERT') && workflow.includes('ACTUAL_CERT'), 'CI APK certificate fingerprint pin missing');
assert.ok(workflow.includes('Refusing to publish an APK that cannot update the installed app.'), 'Release must fail closed when the production signing certificate changes');
assert.ok(workflow.includes('exit 1'), 'Signing incompatibility must stop artifact publication');
assert.ok(workflow.includes('RUMIN_VERSION_CODE=') && workflow.includes('RUMIN_VERSION_NAME='), 'CI monotonic version injection missing');
assert.ok(workflow.includes('s/.*certificate SHA-256 digest:'), 'CI must parse the actual apksigner Signer #1 certificate output format');

console.log('Updater contract passed: release metadata, package/version guard, SHA-256 signing-certificate match, FileProvider handoff and install-permission resume.');
