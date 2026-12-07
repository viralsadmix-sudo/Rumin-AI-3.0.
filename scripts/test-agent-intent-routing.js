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
const plannerStart = html.indexOf("const AGENT_RULES=`");
const plannerEnd = html.indexOf("`;", plannerStart);
if (plannerStart < 0 || plannerEnd < 0) throw new Error("Universal Agent planner rules not found");
const plannerRules = html.slice(plannerStart, plannerEnd);
for (const required of ["YouTube", "Facebook", "Instagram", "Native Safety", "সম্পূর্ণ হুবহু লেখা", "account", "whatsapp_voice", "whatsapp_text"]) {
  if (!plannerRules.includes(required)) throw new Error("Social workflow rule missing: " + required);
}
if (html.includes("openWhatsAppVoiceComposer") || html.includes("@waVoice")) {
  throw new Error("WhatsApp voice must not use a separate sheet, tile, or fixed phrase shortcut");
}
if (!plannerRules.includes("whatsapp_voice")) throw new Error("WhatsApp voice must route through the universal Agent tool");
if (!plannerRules.includes("whatsapp_text")) throw new Error("WhatsApp text must route through the universal Agent tool");
if (!plannerRules.includes("লিখে/টেক্সট/মেসেজ করে পাঠাও") || !plannerRules.includes("ভয়েস/ভয়েস নোট/অডিও করে পাঠাও")) throw new Error("Text-versus-voice intent must be explicit");
if (!plannerRules.includes("খসড়া/লিখে দাও") || !plannerRules.includes("পোস্ট করো/প্রকাশ করো")) throw new Error("Draft-versus-publish intent must be explicit");
if (!plannerRules.includes("ব্যবহারকারী প্ল্যাটফর্ম না বললে Facebook ধরে নেবে না")) throw new Error("Agent must not assume a social platform");
if (!plannerRules.includes("Native Safety approval")) throw new Error("Social final actions must retain Native Safety approval");
if (!html.includes("whatsapp_text")) throw new Error("WhatsApp text native tool must be registered");
if (!html.includes("socialCommitVerified") || !html.includes("socialCommitActions")) {
  throw new Error("Social publishing must require visible result evidence and block duplicate final submissions");
}
if (!html.includes("'whatsapp_voice','alarm'")) {
  throw new Error("WhatsApp voice must be treated as a non-repeatable side effect");
}
if (!html.includes("whatsappAudioEvidence") || !html.includes("socialCommitVerifiedCount===socialCommitActions.size")) {
  throw new Error("WhatsApp audio and every social commit must have screen-based delivery verification");
}
process.stdout.write(`Passed ${utterances.length} semantic-routing, integrated WhatsApp voice, and social-safety planner checks.\\n`);
