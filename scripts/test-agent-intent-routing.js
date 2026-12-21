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
process.stdout.write(`Passed ${utterances.length} semantic-routing gate cases, direct Home variants, and Live Voice bypass checks.\\n`);
