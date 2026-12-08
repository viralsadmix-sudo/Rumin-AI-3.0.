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
if (!html.includes("for(let attempt=0;attempt<2&&!o;attempt++)")) {
  throw new Error("Agent planner must retry once when a provider request fails");
}
if (!html.includes("whatsapp_text")) throw new Error("WhatsApp text native tool must be registered");
if (!html.includes("socialCommitVerified") || !html.includes("socialCommitActions")) {
  throw new Error("Social publishing must require visible result evidence and block duplicate final submissions");
}
if (!html.includes("'whatsapp_voice','whatsapp_business_voice','alarm'")) {
  throw new Error("WhatsApp voice must be treated as a non-repeatable side effect");
}
if (!html.includes("whatsappAudioEvidence") || !html.includes("socialCommitVerifiedCount===socialCommitActions.size")) {
  throw new Error("WhatsApp audio and every social commit must have screen-based delivery verification");
}

const mainActivity = fs.readFileSync("app/src/main/java/com/ruminai/app/MainActivity.kt", "utf8");
const reliability = fs.readFileSync("app/src/main/java/com/ruminai/app/AgentReliability.kt", "utf8");
const requestAiStart = mainActivity.indexOf("fun requestAi(");
const requestAiQueueStart = requestAiStart < 0 ? -1 : mainActivity.indexOf("aiExecutor.execute", requestAiStart);
const requestAiQueueHeader = requestAiStart < 0 || requestAiQueueStart < 0
  ? ""
  : mainActivity.slice(requestAiStart, requestAiQueueStart);
if (!requestAiQueueHeader || requestAiQueueHeader.includes("cancelledAiRequests.remove(requestId)")) {
  throw new Error("Queued AI cancellation race: requestAi must not clear a cancellation token after enqueue");
}
if (!mainActivity.includes("AgentTaskStore.claimSideEffect") ||
    !mainActivity.includes("nonRepeatableNativeAction")) {
  throw new Error("Native non-repeatable actions must be claimed before dispatch");
}
const whatsappVoiceStart = mainActivity.indexOf("private fun shareWhatsAppVoiceAudio(");
const whatsappVoiceEnd = mainActivity.indexOf("@JavascriptInterface fun speakText(", whatsappVoiceStart);
const whatsappVoice = mainActivity.slice(whatsappVoiceStart, whatsappVoiceEnd);
if (whatsappVoiceStart < 0 || whatsappVoiceEnd < 0 ||
    !whatsappVoice.includes("LANG_NOT_SUPPORTED") ||
    !whatsappVoice.includes("audio.length() <= 44L") ||
    !whatsappVoice.includes("audio.delete()")) {
  throw new Error("WhatsApp voice must verify Bengali TTS support and a non-empty completed WAV before sharing");
}
if (!whatsappVoice.includes("val bengaliVoices") ||
    !whatsappVoice.includes("val preferredVoice") ||
    !whatsappVoice.includes('type = "audio/*"') ||
    !whatsappVoice.includes("clipData = android.content.ClipData.newUri") ||
    !whatsappVoice.includes("AgentTaskCancellation.isCancelled(taskId)") ||
    !whatsappVoice.includes("Rumin এখনো নিজে পাঠায়নি")) {
  throw new Error("WhatsApp voice must require a Bengali female TTS voice, grant audio URI access, respect cancellation, and clearly require user Send confirmation");
}
const smsHelpersStart = mainActivity.indexOf("private fun smsResult(");
const smsHelpersEnd = mainActivity.indexOf("private fun notifyVoiceFingerprint(", smsHelpersStart);
const smsHelpers = mainActivity.slice(smsHelpersStart, smsHelpersEnd);
if (smsHelpersStart < 0 || smsHelpersEnd < 0 ||
    !mainActivity.includes('if (action == "sms")') ||
    !mainActivity.includes("resolveAndConfirmSms(effectiveFirst, second.trim().take(4000), taskId)") ||
    !smsHelpers.includes("RuminMessaging.resolveRecipient") ||
    !smsHelpers.includes("RuminMessaging.sendSms(this, phone, message)") ||
    !smsHelpers.includes("SMS পাঠানোর চূড়ান্ত অনুমতি") ||
    !smsHelpers.includes("pendingSmsTaskId = taskId") ||
    !smsHelpers.includes("smsResult(true,") || !smsHelpers.includes("smsResult(false,")) {
  throw new Error("Universal SMS action must resolve the recipient, show final confirmation, send natively, and return the task result");
}
if (!smsHelpers.includes("SEND_SMS") || !smsHelpers.includes("READ_CONTACTS")) {
  throw new Error("SMS native flow must enforce Android runtime permissions");
}
if (!smsHelpers.includes("AgentTaskCancellation.isCancelled(taskId)") ||
    !smsHelpers.includes("SMS পাঠানোর আগে কাজ বাতিল হয়েছে")) {
  throw new Error("Cancelled SMS tasks must stop before the native SMS dispatch");
}

if (!reliability.includes("MessageDigest.getInstance(\"SHA-256\")") ||
    !reliability.includes("SIDE_EFFECT_LEDGER") ||
    !reliability.includes("@Synchronized fun cancel")) {
  throw new Error("Persistent privacy-preserving side-effect ledger or synchronized cancellation is missing");
}
const providerStart = html.indexOf("async function askAgentAI(");
const providerEnd = html.indexOf("function parse(", providerStart);
const providerFlow = html.slice(providerStart, providerEnd);
if (providerStart < 0 || providerEnd < 0 ||
    !providerFlow.includes("providerCoolingDown") ||
    !providerFlow.includes("markProviderCooldown") ||
    !providerFlow.includes("পরের Agent চেষ্টা করছি")) {
  throw new Error("Universal planner provider failover/cooldown path is incomplete");
}
if (!providerFlow.includes("configuredProviders.filter(x=>!providerCoolingDown(x[0]))") ||
    !providerFlow.includes("সব সংরক্ষিত AI Provider cooldown-এ আছে")) {
  throw new Error("Planner must distinguish missing API keys from all providers being in cooldown");
}
const cooldownStart = html.indexOf("function markProviderCooldown(");
const cooldownEnd = html.indexOf("function isTransientProviderError(", cooldownStart);
const cooldownFlow = html.slice(cooldownStart, cooldownEnd);
if (cooldownStart < 0 || cooldownEnd < 0 ||
    !cooldownFlow.includes("state[provider]=Date.now()+Math.max(1000") ||
    cooldownFlow.includes("state.gemini=until;state['gemini-lite']=until")) {
  throw new Error("Cooldowns must be provider/model-specific and bounded");
}
const cancelStart = html.indexOf("function cancelAgentTask(");
const cancelEnd = html.indexOf("function screenEvidence(", cancelStart);
const cancelFlow = html.slice(cancelStart, cancelEnd);
if (!cancelFlow.includes("N.cancelAiRequest") ||
    !cancelFlow.includes("N.cancelAgentTask") ||
    !cancelFlow.includes("N.stopAgentExecution")) {
  throw new Error("Cancel must abort provider requests, queued native actions, and the foreground agent service");
}
if (!html.includes("window.onNativeAgentCheckpoint") ||
    !html.includes("resume_pending:true") ||
    !html.includes("if(resume?.inFlight)")) {
  throw new Error("Checkpoint restore and screen-first resume path is incomplete");
}

const appRouterStart=html.indexOf("const APP_ALIASES=[");
const appRouterEnd=html.indexOf("function looksLikePhoneTask(raw)",appRouterStart);
if(appRouterStart<0||appRouterEnd<0)throw new Error("Native app launch router not found");
const appRouter=html.slice(appRouterStart,appRouterEnd)+"\nthis.resolveAppLaunch=appLaunchTarget;";
const appContext={};
vm.runInNewContext(appRouter,appContext);
const appCases=[
  ["হোয়াটসঅ্যাপ ওপেন করো",[],"whatsapp"],
  ["Open WhatsApp",[],"whatsapp"],
  ["ইউটিউব খোলো",[],"youtube"],
  ["Open Notion",[],"notion"],
  ["Open karo",[{r:"b",t:"বস, আপনি কি চান আমি এখন WhatsApp ওপেন করি?"}],"whatsapp"],
  ["কীভাবে WhatsApp খুলব?",[],""]
];
for(const [utterance,history,expected] of appCases){
  const actual=appContext.resolveAppLaunch(utterance,history);
  if(actual!==expected)throw new Error("Native app launch routing mismatch for "+utterance+": "+actual);
}
const localStart=html.indexOf("function local(raw){");
const localEnd=html.indexOf("async function runNativeFastAction(",localStart);
const localFlow=html.slice(localStart,localEnd);
if(!localFlow.includes("appLaunchTarget(raw,hist)")||!localFlow.includes("runNativeFastAction('open_app',directAppTarget)")){
  throw new Error("Explicit app launches must be routed through the local native lane before any AI provider call");
}
const directLaunchBlock=html.slice(html.indexOf("async function think(text,hidden){"),html.indexOf("/* ---------- Agent:",html.indexOf("async function think(text,hidden){")));
if(!directLaunchBlock.includes("callTool('open_app',directApp")||!directLaunchBlock.includes("appLaunchTarget(text,hist.slice(0,-1))")){
  throw new Error("App launch must call Native open_app before any AI request");
}
process.stdout.write(`Passed ${utterances.length} semantic-routing, social workflow, cancellation, provider recovery, checkpoint resume, and native idempotency checks.\\n`);
