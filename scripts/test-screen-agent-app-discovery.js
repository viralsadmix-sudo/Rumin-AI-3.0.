const fs = require('node:fs');
const assert = require('node:assert/strict');

const main = fs.readFileSync('app/src/main/java/com/ruminai/app/MainActivity.kt', 'utf8');
const core = fs.readFileSync('app/src/main/java/com/ruminai/app/AgentCore.kt', 'utf8');
const html = fs.readFileSync('app/src/main/assets/index.html', 'utf8');

assert.match(core, /"open_app",\s*"list_apps"/, 'list_apps must be registered as a native command');
assert.match(main, /if \(action == "list_apps"\)/, 'MainActivity must implement list_apps');
assert.match(main, /queryIntentActivities\(launcherQuery, 0\)/, 'list_apps must query Android launcher activities');
assert.match(main, /"wabusiness" to "whatsappbusiness"/, 'WA Business alias must normalize to WhatsApp Business');
assert.match(main, /"whatsappbusiness" to "wabusiness"/, 'WhatsApp Business alias must also resolve WA Business label');
assert.match(html, /const TOOLS=\['open_app','list_apps'/, 'list_apps must be available to the planner');
assert.match(html, /\['whatsappbusiness','whatsapp business','wa business','wabusiness'/, 'WA Business must be recognized by the local app router');
assert.match(html, /const asksHomeApps=/, 'home-screen app requests must be routed locally');
assert.match(html, /callTool\('home'/, 'home-screen inspection must navigate to Home first');
assert.match(html, /callTool\('inspect_screen'/, 'home-screen inspection must use live accessibility evidence');
assert.match(html, /!result\|\|!result\.ok\|\|!result\.packageName/, 'screen claims must fail closed without successful native evidence');
assert.match(html, /স্ক্রিন সম্পর্কে কখনো অনুমান করবে না/, 'planner must be instructed not to hallucinate screen visibility');

console.log('PASS: native app discovery, WA Business alias, and evidence-gated screen inspection checks');
