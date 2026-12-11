const fs = require('node:fs');
const assert = require('node:assert/strict');

const html = fs.readFileSync('app/src/main/assets/index.html', 'utf8');
assert.match(html, /function isInAppSearchRequest\\(raw\\)/, 'in-app search requests need a deterministic route');
assert.match(html, /return agent\\(buildInAppSearchGoal\\(text\\),\\{tool:'inspect_screen'\\}\\)/, 'search must start with a fresh screen inspection');
assert.match(html, /Accessibility label, hint, viewId ও editable বৈশিষ্ট্য দেখে সার্চ ইনপুট নির্ধারণ করো/, 'search field must be identified from accessibility evidence');
assert.match(html, /একাধিক সম্ভাব্য ইনপুট থাকলে অনুমান না করে ব্যবহারকারীকে জিজ্ঞেস করো/, 'ambiguous search fields must fail closed');
assert.match(html, /সর্বোচ্চ ৩ বার ৫০০ms ব্যবধানে পুনরায় পরীক্ষা করো/, 'search results must be polled after submission');
assert.match(html, /ফলাফলে query বা প্রাসঙ্গিক ফল দৃশ্যমান না হলে সফল বলবে না/, 'success requires visible result evidence');
assert.match(html, /কোনো ফলাফলে প্রবেশ, লাইক, মেসেজ, পোস্ট বা অন্য side effect কোরো না/, 'search-only commands must not trigger side effects');
assert.match(html, /return asksSearch && targetsApp && !isShoppingSearchRequest\\(text\\)/, 'web shopping searches must not be intercepted as in-app searches');

console.log('PASS: in-app search intent routing, initial screen inspection, ambiguity guard, result verification, and no-side-effect policy');
