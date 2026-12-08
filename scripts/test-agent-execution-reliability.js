const fs = require('node:fs');
const vm = require('node:vm');
const assert = require('node:assert/strict');

const html = fs.readFileSync('app/src/main/assets/index.html', 'utf8');
const native = fs.readFileSync('app/src/main/java/com/ruminai/app/MainActivity.kt', 'utf8');

// Exercise the real validator used before a planner response is accepted.
const start = html.indexOf('function isValidAgentPlan(');
const end = html.indexOf('/* ---------- Main flow ---------- */', start);
assert.ok(start >= 0 && end > start, 'agent plan validator must exist before the main flow');
const validator = html.slice(start, end) + '\nthis.validate = isValidAgentPlan;';
const context = { TOOLS: ['open_app', 'inspect_screen', 'click_text'], String, Array };
vm.runInNewContext(validator, context);
assert.equal(context.validate({ done: false, action: { tool: 'open_app', a: 'YouTube' } }), true);
assert.equal(context.validate({ done: true, reply: 'অ্যাপ খোলা হয়েছে' }), true);
assert.equal(context.validate({ done: false, action: { tool: 'not_a_real_tool' } }), false);
assert.equal(context.validate({ done: false, action: 'open_app' }), false);
assert.equal(context.validate({ reply: 'not JSON', _parseFailed: true }), false);

// Provider failover must reject malformed action plans before accepting them.
assert.match(html, /if\(!isValidAgentPlan\(parse\(raw\)\)\)/);
assert.match(html, /for\(let attempt=0;attempt<1&&!o;attempt\+\+\)/, 'one full provider failover pass should not be repeated needlessly');
assert.match(html, /const plannerTimeout=provider==='gemini'\?12000:\(provider==='gemini-lite'\?9000:16000\)/, 'planner requests must fail over within bounded time');

// A restored checkpoint is silent; only an explicit continue/resume request may use it.
assert.match(html, /window\.onNativeAgentCheckpoint=raw=>/);
assert.doesNotMatch(html, /আগের একটি কাজ অসমাপ্ত আছে:/, 'stale checkpoint must not be announced automatically');
assert.match(html, /ব্যবহারকারী স্পষ্টভাবে আগের কাজ চালিয়ে যেতে\/continue\/resume করতে না বললে সেটি চালাবে না/);

// Cancellation must invalidate the current generation and native queued work.
assert.match(html, /function cancelAgentTask\([\s\S]*?agentGeneration\+\+/);
assert.match(html, /if\(!isCurrent\(\)\)return \{ok:false,cancelled:true,message:'কাজ বাতিল করা হয়েছে।'\}/);
assert.match(native, /if \(AgentTaskCancellation\.isCancelled\(taskId\)\)/);
assert.match(native, /if \(AgentTaskCancellation\.isCancelled\(taskId\)\) \{/);

// Simple app launches bypass the AI planner and use the native launcher.
assert.match(html, /const directApp=appLaunchTarget\(text,hist\.slice\(0,-1\)\)/);
assert.match(html, /callTool\('open_app',directApp,'',8000\)/);
assert.match(html, /if\(directRunId!==agentGeneration\)return/);
assert.match(html, /if\(agentRun\|\|busy\)cancelAgentTask\(/, 'a new user instruction must cancel any in-flight request before starting');
assert.match(native, /startActivity\(launch\)/);

// Generic fast app launches must verify the actual foreground package, not only
// trust startActivity/command dispatch. This covers WhatsApp, Facebook, Instagram,
 // YouTube, and any other launcher app discovered by Android PackageManager.
assert.match(html, /async function runVerifiedFastAppByName\\(appName\\)/);
assert.match(html, /const packageMatch=String\\(launched\\.message\\|\\|''\\)\\.match\\(\\/\\\\\\[package=\\(\\[\\^\\]\\\\s\\]\\+\\)\\]\\/\\)/);
assert.match(html, /const snapshot=await callTool\\('inspect_screen'/);
assert.match(html, /String\\(snapshot\\.packageName\\|\\|'\\)===expectedPackage/);
assert.match(native, /\\[package=\\$\\{app\\.first\\}\\]/);
assert.match(native, /startActivity\\(launch\\)/);

// Accessibility gestures report Android's actual dispatch acceptance, not a
// hard-coded success. A dispatch acceptance still requires a fresh-screen check.
const accessibility = fs.readFileSync('app/src/main/java/com/ruminai/app/RuminAccessibilityService.kt', 'utf8');
assert.match(accessibility, /dispatchGesture\\(GestureDescription\\.Builder\\(\\)\\.addStroke\\([\\s\\S]*?\\)\\.build\\(\\), null, null\\)\\s*\\n\\s*\\} catch/);
assert.doesNotMatch(accessibility, /dispatchGesture\\(GestureDescription\\.Builder\\(\\)\\.addStroke\\([\\s\\S]*?\\)\\.build\\(\\), null, null\\)\\s*\\n\\s*true/);

console.log('Agent reliability regression passed: planner schema, failover latency, silent checkpoint restore, cancellation, direct launch, and evidence-gated generic app launch.');

