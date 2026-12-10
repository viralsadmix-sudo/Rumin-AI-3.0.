// Regression contract for the WhatsApp Business voice and Bengali-first speech flow.
const fs = require('node:fs');
const assert = require('node:assert/strict');

const html = fs.readFileSync('app/src/main/assets/index.html', 'utf8');
const main = fs.readFileSync('app/src/main/java/com/ruminai/app/MainActivity.kt', 'utf8');
const policy = fs.readFileSync('app/src/main/java/com/ruminai/app/NativeSafetyPolicy.kt', 'utf8');
const core = fs.readFileSync('app/src/main/java/com/ruminai/app/AgentCore.kt', 'utf8');
const speechGuard = fs.readFileSync('app/src/main/java/com/ruminai/app/RuminSpeechGuard.kt', 'utf8');
const liveVoice = fs.readFileSync('app/src/main/java/com/ruminai/app/GeminiLiveVoice.kt', 'utf8');
const voiceGuard = fs.readFileSync('app/src/main/java/com/ruminai/app/RuminSpeechGuard.kt', 'utf8');
const whatsappRouting = fs.readFileSync('app/src/main/java/com/ruminai/app/RuminWhatsAppRouting.kt', 'utf8');

assert.match(html, /whatsapp_business_voice/, 'planner and native tool list must expose the WhatsApp Business voice action');
assert.match(html, /WhatsApp Business স্পষ্টভাবে চাইলে/, 'planner must have a separate WhatsApp Business flow');
assert.match(html, /PACKAGE=com\.whatsapp\.w4b/, 'planner must verify the WhatsApp Business package');
assert.match(html, /search field/, 'planner must inspect and use the in-app contact search');
assert.match(html, /exact match/, 'planner must not guess between partial/duplicate contact results');
assert.match(html, /account=WhatsApp Business/, 'final approval must identify the WhatsApp Business account');
assert.match(html, /const nativeTimeout=.*whatsapp_business_voice.*40000:20000/, 'WhatsApp voice generation must have a bounded longer native timeout');
assert.match(html, /const maxSteps=isWhatsAppGoal\?10:20/, 'WhatsApp tasks must have a bounded step budget');
assert.match(html, /whatsapp_business_voice','alarm','timer'/, 'WhatsApp Business voice must be non-repeatable');

assert.match(main, /confirmWhatsAppVoiceTarget\(recipient, spoken, taskId, preferBusiness = true\)/, 'Business contact search must not require the Android Contacts database');
assert.match(main, /RuminWhatsAppRouting\.targetPackage\(preferBusiness\)/, 'voice share must route through the explicit package selector');
assert.match(main, /setPackage\(targetPackage\)/, 'share intent must target only the selected WhatsApp package');
assert.match(main, /RuminVoicePolicy\.isLikelyFemaleBengaliVoice/, 'voice generation must not silently fall back to a male/unknown voice');
assert.match(main, /28_000L/, 'TTS synthesis must have a hard timeout');
assert.match(main, /activeWhatsAppVoiceJobs/, 'native cancellation must stop active TTS jobs and remove partial files');
const nativeLedgerStart = main.indexOf("val nonRepeatableNativeAction =");
const nativeLedgerEnd = main.indexOf("if (taskId.isNotBlank() && nonRepeatableNativeAction", nativeLedgerStart);
const nativeLedger = nativeLedgerStart >= 0 && nativeLedgerEnd > nativeLedgerStart ? main.slice(nativeLedgerStart, nativeLedgerEnd) : "";
assert.match(nativeLedger, /whatsapp_business_voice/, 'Business audio must be claimed in the native side-effect ledger');
assert.match(main, /EXTRA_LANGUAGE, "bn-BD"/, 'speech recognition must request Bengali (Bangladesh)');
assert.match(main, /EXTRA_LANGUAGE_PREFERENCE, "bn-BD"/, 'speech recognition must prefer Bengali (Bangladesh)');
assert.doesNotMatch(main, /EXTRA_ONLY_RETURN_LANGUAGE_PREFERENCE/, 'language-details-only extra must not be sent with ACTION_RECOGNIZE_SPEECH');
assert.match(main, /deliverSpeechRecognition\(text\)/, 'native speech results must pass through the language guard');
assert.match(policy, /whatsapp_business_voice/, 'WhatsApp Business audio requires explicit native approval');
assert.match(core, /whatsapp_business_voice/, 'native Agent registry must accept the Business voice tool');
assert.match(whatsappRouting, /com\.whatsapp\.w4b/, 'WhatsApp Business package ID must be explicit');
assert.ok(speechGuard.includes('0900'), 'Devanagari transcripts must be rejected in Bengali-first mode');
assert.ok(speechGuard.includes('0980'), 'Bengali script must be accepted');
assert.ok(voiceGuard.includes('passato') && voiceGuard.includes('italianHints'), 'Italian recognition drift must be rejected');
assert.ok(liveVoice.includes('RuminVoiceIntentGuard.isScreenReadRequest(userText)'), 'Live Voice must route screen-reading requests to native inspection');
assert.ok(liveVoice.includes("RuminSpeechGuard.isLikelyWrongLanguageTranscript"), 'Gemini Live must guard user transcripts before forwarding turns');
assert.ok(liveVoice.includes('sendToolResponse(callId, functionName, JSONObject().put("ok", false)'), 'Gemini Live must reject wrong-language tool calls');
assert.ok(main.includes("if (RuminSpeechGuard.isLikelyWrongLanguageTranscript(userText))"), 'Live Voice UI must have a final transcript guard');

console.log('WhatsApp Business routing, Bengali speech guard, voice safety, timeout and cancellation contract checks passed.');
