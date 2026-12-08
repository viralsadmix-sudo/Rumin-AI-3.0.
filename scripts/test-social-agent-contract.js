const fs = require('node:fs');
const assert = require('node:assert/strict');

const html = fs.readFileSync('app/src/main/assets/index.html', 'utf8');
const store = fs.readFileSync('app/src/main/java/com/ruminai/app/RuminSocialDraftStore.kt', 'utf8');
const activity = fs.readFileSync('app/src/main/java/com/ruminai/app/MainActivity.kt', 'utf8');

for (const fn of ['openSocialAgent', 'composeSocialDraft', 'reviewSocialDraft']) {
  assert.match(html, new RegExp('function ' + fn + '\\('), fn + ' UI entry must exist');
}
for (const type of ['post', 'story', 'comment_reply', 'message']) {
  assert.ok(store.includes('"'+type+'"'), 'draft store must allow '+type);
}
assert.match(store, /put\("target", target\.trim\(\)\)/, 'reply target must be persisted with its draft');
assert.match(activity, /saveSocialDraftForPlatform\(platform: String, type: String, content: String, target: String\)/, 'native bridge must persist platform and exact target');
assert.match(html, /N\.saveSocialDraftForPlatform\(platform,type,content,target\)/, 'UI must persist platform and target-bound drafts');
const plannerStart = html.indexOf("const AGENT_RULES=`");
const plannerEnd = html.indexOf("`;", plannerStart);
const planner = html.slice(plannerStart, plannerEnd);
for (const required of [
  "Facebook/YouTube Search workflow",
  "read-only search task",
  "type_text",
  "Search/অনুসন্ধান",
  "query হুবহু",
  "search query এবং বাস্তবে দৃশ্যমান result list",
  "কোনো result open, follow, like, subscribe, message",
  "ফলাফল কল্পনা করবে না"
]) {
  assert.ok(planner.includes(required), "Social search planner rule missing: " + required);
}
for (const platform of ['facebook', 'instagram', 'youtube']) {
  assert.ok(html.includes("composeSocialDraft('"+platform+"'"), 'Social Agent must expose '+platform+' workflows');
}

for (const action of ['video_upload', 'short_upload', 'media_post', 'pickSocialMedia', 'shareSelectedSocialMedia', 'onSocialMediaPicked']) {
  assert.ok(html.includes(action) || activity.includes(action), 'Social media media handoff must expose '+action);
}
assert.match(activity, /RuminSocialMediaPolicy\.acceptsMime/, 'native picker must validate selected media MIME type');
assert.match(activity, /Intent\.ACTION_SEND/, 'media handoff must use Android ACTION_SEND');
assert.match(activity, /setPackage\(packageName\)/, 'media handoff must target the selected official platform app');
assert.match(activity, /hasSelectedSocialMedia\(platform: String, type: String\)/, 'media approval must be bound to exact selected platform/action');
assert.match(store, /handoff_started/, 'draft store must distinguish official-app handoff from publishing');
assert.match(store, /user_reported_published/, 'user-reported publishing must remain distinct from independently verified publishing');
assert.match(html, /এই খসড়ার জন্য মিডিয়া নির্বাচন করা নেই/, 'media draft approval must fail closed when no matching media is selected');
assert.match(html, /Publish\/Upload এখনো সম্পন্ন নয়/, 'handoff must never be represented as completed publishing');
assert.match(html, /Instagram Personal ও Facebook Personal Profile-এ official publishing API নেই/, 'personal-account API limitations must be explicit');
assert.match(html, /structured Native Safety envelope/, 'social final actions must carry a structured approval envelope');
assert.match(html, /SOCIAL_PACKAGE_NAMES/, 'platform app mapping must be explicit');
assert.match(html, /facebook_message:'com\.facebook\.orca'/, 'Facebook personal inbox must route through Messenger');
assert.match(html, /visibleExactContent/, 'completion must require exact visible content evidence');
assert.match(html, /visibleExactTarget/, 'completion must require exact visible target evidence');
assert.match(html, /খসড়া ও অনুমোদন নিরাপদে রাখা হয়েছে/, 'provider cooldown must preserve an approved draft without claiming it was sent');
assert.match(html, /Facebook ব্যক্তিগত Profile/, 'scope must remain personal-profile-only');
assert.match(html, /এই নির্দিষ্ট/, 'every mutating action must carry explicit per-item approval');
assert.match(html, /কোনো Reply, Like, Delete বা পরিবর্তন করবে না/, 'comment discovery action must remain read-only');
assert.match(html, /কোনো মেসেজ পাঠাবে না/, 'inbox discovery action must remain read-only');
console.log('Social Agent contract checks passed.');
