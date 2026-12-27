const fs = require("node:fs");
const vm = require("node:vm");

const html = fs.readFileSync("app/src/main/assets/index.html", "utf8");
const start = html.indexOf("function looksLikePhoneTask(raw){");
const end = html.indexOf("async function think(text,hidden){", start);
if (start < 0 || end < 0) throw new Error("Could not locate the production intent gate");

const detector = html.slice(start, end) + "\nthis.detectPhoneTask = looksLikePhoneTask;";
const context = {
  bn2en: (value) => String(value).replace(/[০-৯]/g, (digit) => String(digit.charCodeAt(0) - 0x09e6)),
};
vm.runInNewContext(detector, context);

// No fixed phrase list may decide whether speech is a phone command.
// The semantic intent router must classify intent from the complete utterance and context.
const utterances = [
  "হোম স্ক্রিনে নিয়ে যাও",
  "Notion অ্যাপে একটা নোট বানিয়ে দাও",
  "আমার ফোনের আলোটা একটু কমাও",
  "Spotify-তে আমার পছন্দের গান চালাও",
  "একটা কবিতা লিখে দাও",
  "আজ আমার মন খারাপ",
  "কীভাবে hotspot চালু করব?",
  "Open an unfamiliar app and find my document",
];
for (const input of utterances) {
  if (context.detectPhoneTask(input) !== false) {
    throw new Error("Fixed keyword gate intercepted utterance: " + input);
  }
}

const routerStart = html.indexOf("const intentRules = `");
const routerEnd = html.indexOf("`;", routerStart);
if (routerStart < 0 || routerEnd < 0) throw new Error("Semantic intent router prompt not found");
const router = html.slice(routerStart, routerEnd);
if (!router.includes("কোনো fixed keyword") || !router.includes("অ্যাপের নাম") || !router.includes("শুধু লেখা/ব্যাখ্যা/সাধারণ আলাপ")) {
  throw new Error("Semantic router must support arbitrary phone tasks while protecting ordinary conversation");
}
const homeRule = html.split("\n").find(line => line.includes("const asksHome=")) || "";
if (!homeRule.includes("হোম") || /[\u0900-\u097F]/.test(homeRule)) {
  throw new Error("Home fast action must use Bengali/English, not Hindi/Devanagari phrases");
}
// Exercise the same deterministic predicate used by normal voice and Live Voice.
const homeStart = html.indexOf("function isDirectHomeNavigationRequest(raw){");
const homeEnd = html.indexOf("\n}", homeStart) + 2;
if (homeStart < 0 || homeEnd < 2) throw new Error("Direct Home navigation predicate not found");
const homeContext = { bn2en: context.bn2en };
vm.runInNewContext(html.slice(homeStart, homeEnd) + "\nthis.isDirectHomeNavigationRequest = isDirectHomeNavigationRequest;", homeContext);
for (const phrase of ["হোম স্ক্রিনে যাও", "হোমে নিয়ে যাও", "হোম স্ক্রিনে ফিরে যাও", "go to home screen", "return to home"]) {
  if (!homeContext.isDirectHomeNavigationRequest(phrase)) throw new Error("Direct Home command was not recognized: " + phrase);
}
for (const phrase of ["হোম স্ক্রিনে কী আছে?", "হোম স্ক্রিনের রং কেমন?", "আমি বাড়ি যাচ্ছি"]) {
  if (homeContext.isDirectHomeNavigationRequest(phrase)) throw new Error("Non-navigation phrase was incorrectly routed: " + phrase);
}
const liveHandlerStart = html.indexOf("window.onLiveToolCall=async(callId,functionName,argsJson)=>{");
const liveHandlerEnd = html.indexOf("function startRuminCamera", liveHandlerStart);
const liveHandler = html.slice(liveHandlerStart, liveHandlerEnd > liveHandlerStart ? liveHandlerEnd : liveHandlerStart + 8000);
if (!liveHandler.includes("isDirectHomeNavigationRequest(goal)") || !liveHandler.includes("callTool('home'")) {
  throw new Error("Live Voice start_agent_task must bypass the AI planner for direct Home navigation");
}
const handleStart = html.indexOf("function handle(text){");
const handleEnd = html.indexOf("/* ---------- Views", handleStart);
if (!html.slice(handleStart, handleEnd).includes("isDirectHomeNavigationRequest(text)")) {
  throw new Error("Normal voice handler must route direct Home navigation locally");
}
// Conversation mode must be persistent, explicit, and default to respectful Bengali.
const modeStart = html.indexOf("function getModeInstruction(){");
const modeEnd = html.indexOf("function modeExtra(){", modeStart);
if (modeStart < 0 || modeEnd < 0) throw new Error("Conversation mode helpers not found");
const modeStore = new Map();
const modeContext = {
  LS: {
    get: (key, fallback = "") => modeStore.has(key) ? modeStore.get(key) : fallback,
    set: (key, value) => { modeStore.set(key, value); return true; }
  },
  window: {}
};
vm.runInNewContext(html.slice(modeStart, modeEnd) +
  "\nthis.getModeInstruction=getModeInstruction; this.checkModeCommand=checkModeCommand; this.afterReply=afterReply;", modeContext);
if (!modeContext.getModeInstruction().includes("ডিফল্ট সম্মানসূচক")) throw new Error("Default mode must be respectful");
if (modeContext.checkModeCommand("গার্লফ্রেন্ডের মতো আচরণ করো") !== "") throw new Error("A casual mention must not enable girlfriend mode");
if (modeContext.checkModeCommand("আমার সাথে গার্লফ্রেন্ডের মতো আচরণ করো") !== "girlfriend") throw new Error("Explicit girlfriend-mode command was not recognized");
if (modeStore.get("ruminGfMode") !== "1") throw new Error("Girlfriend mode was not persisted");
if (!modeContext.getModeInstruction().includes("গার্লফ্রেন্ড মোড")) throw new Error("Girlfriend-mode instruction missing");
if (modeContext.checkModeCommand("আগের মতো কথা বলো") !== "default") throw new Error("Natural-language reset command was not recognized");
if (modeStore.get("ruminGfMode") !== "0") throw new Error("Default mode was not persisted");
modeContext.afterReply();
if (modeStore.has("ruminGreetDate")) throw new Error("Voice replies must not persist a daily greeting state");
if (!modeContext.getModeInstruction().includes("ভয়েস কথোপকথনে নিজে থেকে কোনো সম্ভাষণ")) throw new Error("Voice greeting prohibition is missing");
if (modeContext.getModeInstruction().includes("আজ greeting")) throw new Error("Daily greeting prompt must be removed from voice mode");

// A follow-up request to play a numbered video after opening YouTube must reach the screen Agent.
const ytStart = html.indexOf("function isYouTubePlaybackRequest(raw){");
const ytEnd = html.indexOf("async function think(text,hidden){", ytStart);
if (ytStart < 0 || ytEnd < 0) throw new Error("YouTube playback routing helpers not found");
const ytContext = { hist: [{ r: "u", t: "YouTube খোলো" }] };
vm.runInNewContext(html.slice(ytStart, ytEnd) +
  "\nthis.isYouTubePlaybackRequest=isYouTubePlaybackRequest; this.buildYouTubePlaybackGoal=buildYouTubePlaybackGoal;", ytContext);
if (!ytContext.isYouTubePlaybackRequest("দুই নম্বর ভিডিওটা চালাও")) throw new Error("Numbered YouTube playback request was not recognized from recent context");
if (!ytContext.isYouTubePlaybackRequest("YouTube স্ক্রিনের দ্বিতীয় ভিডিওটি ওপেন করো")) throw new Error("Opening the second visible YouTube video must use the ordinal screen-agent route");
const ytOpenGoal = ytContext.buildYouTubePlaybackGoal("YouTube স্ক্রিনের দ্বিতীয় ভিডিওটি ওপেন করো");
if (!ytOpenGoal.includes("দ্বিতীয় দৃশ্যমান ভিডিও কার্ড")) throw new Error("YouTube open request must preserve the requested second-video ordinal");

const appStart = html.indexOf("const APP_ALIASES=[");
const appEnd = html.indexOf("// Writing into the currently open or named third-party app", appStart);
if (appStart < 0 || appEnd < 0) throw new Error("App launch alias resolver not found");
const appContext = {};
vm.runInNewContext(html.slice(appStart, appEnd) + "\nthis.appLaunchTarget=appLaunchTarget;", appContext);
if (appContext.appLaunchTarget("Instagram অ্যাপটি ওপেন করো", []) !== "instagram") {
  throw new Error("Natural Bengali Instagram launch request must resolve to the native app fast lane");
}
const directAppCases = [
  ["Open Facebook", "facebook"],
  ["Facebook app open", "facebook"],
  ["ফেসবুক খোলো", "facebook"],
  ["Instagram app open", "instagram"],
  ["ইনস্টাগ্রাম খুলে দাও", "instagram"],
  ["facebook kholo", "facebook"],
  ["instagram kholo", "instagram"]
];
for (const [command, expected] of directAppCases) {
  if (appContext.appLaunchTarget(command, []) !== expected) {
    throw new Error("Direct app launch did not resolve without the AI planner: " + command);
  }
}
const appFastStart = html.indexOf("// App launches are local Android actions");
const appFastEnd = html.indexOf("if(/(নোটিফিকেশন", appFastStart);
const appFastLane = html.slice(appFastStart, appFastEnd);
if (!appFastLane.includes("runNativeFastAction('open_app',directAppTarget)")) {
  throw new Error("Instagram launch must use the native open_app fast lane instead of the AI planner");
}
const verifyFastStart = html.indexOf("async function runVerifiedFastAppByName");
const verifyFastEnd = html.indexOf("async function runNativeFastAction", verifyFastStart);
const verifyFast = html.slice(verifyFastStart, verifyFastEnd);
if (!verifyFast.includes("snapshot.packageName") || !verifyFast.includes("expectedPackage")) {
  throw new Error("Fast app launch must verify the foreground package before reporting success");
}

const ytGoal = ytContext.buildYouTubePlaybackGoal("দুই নম্বর ভিডিওটা চালাও");
if (!ytGoal.includes("দ্বিতীয় দৃশ্যমান ভিডিও কার্ড") || !ytGoal.includes("Pause control")) throw new Error("YouTube playback goal must select the requested ordinal and verify playback");

const handleRoutingStart = html.indexOf("function handle(text){");
const localGateIndex = html.indexOf("if(local(text)){", handleRoutingStart);
const youtubePriorityIndex = html.indexOf("if(isYouTubePlaybackRequest(text)){think(text);return}", handleRoutingStart);
if (handleRoutingStart < 0 || localGateIndex < 0 || youtubePriorityIndex < 0 || youtubePriorityIndex > localGateIndex) {
  throw new Error("YouTube ordinal video requests must bypass generic local app launch before the local intent gate");
}
if (!html.includes("isYouTubePlaybackRequest(text))return agent(buildYouTubePlaybackGoal(text),{tool:'inspect_screen'})")) {
  throw new Error("YouTube playback request must route directly to inspect_screen Agent");
}
const toolRegistryStart = html.indexOf("const BASE_TOOLS=[") >= 0
  ? html.indexOf("const BASE_TOOLS=[")
  : html.indexOf("const TOOLS=[");
const toolRegistryEnd = html.indexOf("];", toolRegistryStart);
if (toolRegistryStart < 0 || toolRegistryEnd < 0) throw new Error("Native tool registry not found");
const toolRegistry = html.slice(toolRegistryStart, toolRegistryEnd);
for (const tool of ["inspect_screen", "click_text", "tap", "type_text"]) {
  if (!toolRegistry.includes("'" + tool + "'")) throw new Error("YouTube playback requires registered screen tool: " + tool);
}
const agentRulesStart = html.indexOf("const AGENT_RULES=`");
const agentRulesEnd = html.indexOf("`;", agentRulesStart);
if (agentRulesStart < 0 || agentRulesEnd < 0 || !html.slice(agentRulesStart, agentRulesEnd).includes("দ্বিতীয় দৃশ্যমান video card")) {
  throw new Error("Agent planner must have an explicit ordinal YouTube playback rule");
}
const liveSource = fs.readFileSync("app/src/main/java/com/ruminai/app/GeminiLiveVoice.kt", "utf8");
const serviceSource = fs.readFileSync("app/src/main/java/com/ruminai/app/RuminLiveVoiceService.kt", "utf8");
const activitySource = fs.readFileSync("app/src/main/java/com/ruminai/app/MainActivity.kt", "utf8");
if (!liveSource.includes("set_conversation_mode") || !liveSource.includes("conversationModeInstruction")) throw new Error("Live Voice must persist and receive explicit conversation-mode changes");
if (!serviceSource.includes("EXTRA_MODE_INSTRUCTION") || !activitySource.includes("getRuminConversationModeInstruction")) throw new Error("Android Live Voice service must receive the selected mode from WebView");
process.stdout.write("Passed conversation mode, daily greeting, YouTube ordinal playback routing, and Live Voice mode bridge checks.\n");

process.stdout.write(`Passed ${utterances.length} semantic-routing gate cases, direct Home variants, and Live Voice bypass checks.\n`);


// Cross-app text entry must be routed to the screen-aware Agent before the chat classifier.
const textEntryStart = html.indexOf("function isCrossAppTextEntryRequest(raw){");
const textEntryEnd = html.indexOf("// Direct messages in Messenger/IMO", textEntryStart);
if (textEntryStart < 0 || textEntryEnd <= textEntryStart) {
  throw new Error("Cross-app text-entry intent detector not found");
}
const textEntryContext = {};
vm.runInNewContext(
  html.slice(textEntryStart, textEntryEnd) + "\nthis.detect = isCrossAppTextEntryRequest;",
  textEntryContext
);
for (const input of [
  "WhatsApp-এ লিখে দাও হ্যালো",
  "Messenger-এ এই কথাটা টাইপ করো",
  "ChatGPT-তে paste করো",
  "এই অ্যাপের ভেতরে লিখে দাও",
  "এই লেখাটা এখানে বসাও",
  "এই লেখাটা এখানে বসিয়ে দাও",
]) {
  if (!textEntryContext.detect(input)) {
    throw new Error("Cross-app text-entry request was not recognized: " + input);
  }
}
for (const input of [
  "একটা মেসেজ লিখে দাও",
  "WhatsApp খুলে দাও",
  "কীভাবে ChatGPT-তে লিখব?",
]) {
  if (textEntryContext.detect(input)) {
    throw new Error("Ordinary writing, app launch, or how-to question was misrouted: " + input);
  }
}
const thinkStart = html.indexOf("async function think(text,hidden){");
const thinkEnd = html.indexOf("/* ---------- Agent: multi-step phone tasks ---------- */", thinkStart);
const thinkBody = html.slice(thinkStart, thinkEnd);
const textEntryRoute = thinkBody.indexOf("if(isCrossAppTextEntryRequest(text))");
const intentClassifier = thinkBody.indexOf("const intentRules = `");
if (textEntryRoute < 0 || intentClassifier < 0 || textEntryRoute > intentClassifier ||
    !thinkBody.slice(textEntryRoute, intentClassifier).includes("agent(text,{tool:'inspect_screen'})")) {
  throw new Error("Cross-app text entry must enter the screen-aware Agent before the cloud intent classifier");
}
const accessibilitySource = fs.readFileSync("app/src/main/java/com/ruminai/app/RuminAccessibilityService.kt", "utf8");
const nativeTypeStart = accessibilitySource.indexOf('"type_text" -> {');
const nativeTypeEnd = accessibilitySource.indexOf('"scroll_down", "scroll_up"', nativeTypeStart);
const nativeTypeBody = accessibilitySource.slice(nativeTypeStart, nativeTypeEnd);
for (const required of [
  "AccessibilityNodeInfo.ACTION_SET_TEXT",
  "getInputMethod()?.currentInputConnection",
  "pasteTextIntoField(target, value)",
  "fieldHasExactText(verifyField)",
  "SENSITIVE_FIELD_BLOCKED",
]) {
  if (!nativeTypeBody.includes(required)) {
    throw new Error("Native text entry must retain verified safe fallback: " + required);
  }
}
process.stdout.write("Passed Bengali/English cross-app text-entry routing and native exact-text verification contract checks.\\n");
