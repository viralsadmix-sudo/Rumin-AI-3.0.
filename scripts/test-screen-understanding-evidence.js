const fs = require('node:fs');
const assert = require('node:assert/strict');
// Keep the screen-agent checks independent from APK assembly.

const main = fs.readFileSync('app/src/main/java/com/ruminai/app/MainActivity.kt', 'utf8');
const core = fs.readFileSync('app/src/main/java/com/ruminai/app/AgentCore.kt', 'utf8');
const html = fs.readFileSync('app/src/main/assets/index.html', 'utf8');
const service = fs.readFileSync('app/src/main/java/com/ruminai/app/RuminAccessibilityService.kt', 'utf8');
const gradle = fs.readFileSync('app/build.gradle.kts', 'utf8');
const accessibilityXml = fs.readFileSync('app/src/main/res/xml/rumin_accessibility_service.xml', 'utf8');
const liveVoice = fs.readFileSync('app/src/main/java/com/ruminai/app/GeminiLiveVoice.kt', 'utf8');
const voiceIntent = fs.readFileSync('app/src/main/java/com/ruminai/app/RuminVoiceIntentGuard.kt', 'utf8');

assert.match(core, /"open_app",\s*"list_apps"/, 'list_apps must be registered as a native command');
assert.match(main, /if \(action == "list_apps"\)/, 'MainActivity must implement list_apps');
assert.match(main, /queryIntentActivities\(launcherQuery, 0\)/, 'list_apps must query Android launcher activities');
assert.match(main, /"wabusiness" to "whatsappbusiness"/, 'WA Business alias must normalize to WhatsApp Business');
assert.match(main, /"whatsappbusiness" to "wabusiness"/, 'WhatsApp Business alias must also resolve WA Business label');
assert.match(html, /const BASE_TOOLS=\[[\s\S]*?'open_app','list_apps'/, 'list_apps must be present in the base planner registry');
assert.match(html, /let TOOLS=BASE_TOOLS\.slice\(\)/, 'planner tools must initialize from the base registry');
assert.match(html, /function refreshAgentRegistry\(caps=getAgentCapabilities\(\)\)/, 'planner registry must refresh against native capabilities');
assert.match(html, /\['whatsappbusiness','whatsapp business','wa business','wabusiness'/, 'WA Business must be recognized by the local app router');
assert.match(html, /const asksHomeApps=/, 'home-screen app requests must be routed locally');
assert.match(html, /callTool\('home'/, 'home-screen inspection must navigate to Home first');
assert.match(html, /callTool\('inspect_screen'/, 'home-screen inspection must use live accessibility evidence');
assert.match(html, /!result\|\|!result\.ok\|\|!result\.packageName/, 'screen claims must fail closed without successful native evidence');
assert.match(html, /স্ক্রিন সম্পর্কে কখনো অনুমান করবে না/, 'planner must be instructed not to hallucinate screen visibility');
assert.match(main, /RuminAccessibilityService\.inspectWithOcr/, 'inspect_screen must use the OCR-backed native screen reader');
assert.match(service, /fun inspectScreenWithOcr/, 'Accessibility service must implement screenshot OCR');
assert.match(service, /TextRecognition\.getClient/, 'screen OCR must run through ML Kit');
assert.match(gradle, /com\.google\.mlkit:text-recognition:16\.0\.1/, 'ML Kit Latin text recognition dependency must be present');
assert.match(accessibilityXml, /android:canTakeScreenshot="true"/, 'Accessibility service must declare screenshot capture capability');
assert.match(html, /ocrText:result\.ocrText\|\|''/, 'planner screen evidence must include OCR text');

assert.ok(html.includes('function isScreenReadRequest(raw)'), 'natural language screen-read requests must be detected deterministically');
assert.ok(html.includes('readCurrentScreen(userText,true,false)'), 'Live Voice screen-read requests must use native inspection rather than a generic refusal');
assert.ok(html.includes('readCurrentScreen(text,false,true)'), 'typed screen-read requests must use native inspection');
assert.ok(liveVoice.includes('RuminVoiceIntentGuard.isScreenReadRequest(userText)'), 'Gemini Live must suppress generic audio replies for screen-read requests');
assert.ok(voiceIntent.includes('স্ক্রিন') && voiceIntent.includes('স্কিন') && voiceIntent.includes('screen'), 'native screen-read intent guard must recognize Bengali pronunciation variants and English');
assert.ok(html.includes('স্কিন|screen'), 'web voice router must recognize colloquial Bengali screen pronunciation');

console.log('PASS: native app discovery, WA Business alias, evidence-gated screen inspection, deterministic screen-read routing, and screenshot OCR checks');

// Screen reading must summarize only fresh native OCR/UI evidence; it must not
// silently pretend that OCR text is a complete visual understanding.
assert.match(html, /async function summarizeCurrentScreen\(/, 'screen reads must use a dedicated evidence-grounded summarizer');
assert.match(html, /fresh Android Accessibility snapshot \+ on-device screenshot OCR/, 'screen summary must identify its evidence source');
assert.match(html, /no raw screenshot pixels were sent to the model/, 'screen summary must not imply image vision when only OCR text is provided');
assert.match(html, /await summarizeCurrentScreen\(text,result,app,labels,ocrText\)/, 'explicit screen-read requests must use the evidence-grounded summary');
// The fallback includes an app-name prefix, so assert the two safety clauses
// independently rather than requiring the sentence to start at the first clause.
assert.match(html, /স্ক্রিনের লেখা পড়া যায়নি/, 'the assistant must disclose when screen text could not be read');
assert.match(html, /দৃশ্যমান ছবি বা ভিডিওর বিষয়বস্তু নিশ্চিত করতে পারছি না/, 'the assistant must not guess visual content when OCR evidence is absent');
