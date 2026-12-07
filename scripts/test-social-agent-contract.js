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
assert.match(activity, /saveSocialDraft\(type: String, content: String, target: String\)/, 'native bridge must pass exact target');
assert.match(html, /N\.saveSocialDraft\(type,content,target\)/, 'UI must persist target-bound drafts');
assert.match(html, /visibleExactContent/, 'completion must require exact visible content evidence');
assert.match(html, /Facebook ব্যক্তিগত Profile/, 'scope must remain personal-profile-only');
assert.match(html, /ব্যবহারকারী এই নির্দিষ্ট/, 'every mutating action must carry explicit per-item approval');
assert.match(html, /কোনো Reply পাঠাবে না/, 'comment discovery action must remain read-only');
assert.match(html, /কোনো মেসেজ পাঠাবে না/, 'inbox discovery action must remain read-only');
console.log('Social Agent contract checks passed.');
