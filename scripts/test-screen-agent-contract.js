const fs = require("node:fs");
const vm = require("node:vm");
const assert = require("node:assert/strict");

const html = fs.readFileSync("app/src/main/assets/index.html", "utf8");
const start = html.indexOf("function isScreenReadRequest(raw){");
const end = html.indexOf("async function readCurrentScreen", start);
assert.ok(start >= 0 && end > start, "production screen intent detector must exist");
const detector = html.slice(start, end) + "\nthis.isScreenReadRequest = isScreenReadRequest;";
const context = {};
vm.runInNewContext(detector, context);
const languageStart = html.indexOf("function likelyWrongSpeechLanguage(t){");
const languageEnd = html.indexOf("function onHeard(", languageStart);
assert.ok(languageStart >= 0 && languageEnd > languageStart, "Live Voice language guard must exist");
const languageContext = {};
vm.runInNewContext(html.slice(languageStart, languageEnd) + "\nthis.likelyWrongSpeechLanguage = likelyWrongSpeechLanguage;", languageContext);
assert.equal(languageContext.likelyWrongSpeechLanguage("Ho passato il game."), true, "Italian-like ASR drift must be rejected in Live Voice");
assert.equal(languageContext.likelyWrongSpeechLanguage("আমি এখন স্ক্রিনের লেখা পড়ে শোনাও"), false, "Bengali speech must not be rejected by the language guard");

const positives = [
  "আমার স্ক্রিনটা কি দেখতে পারতেছো?",
  "আমি যে এখন যে স্ক্রিনটা আছি এইটার যে লেখাগুলো আছে এগুলো আমাকে পড়ে শোনাও",
  "এখন আমি কোন অ্যাপে আছি?",
  "আমি এখন কোন স্ক্রিনে আছি?",
  "এখন আমি যে স্কিনটা আছি সেটা বল কি কোথায় আছি আমি সেটা বল দেখি",
  "আমি যে এখন যে স্ক্রিনটা আছি এইটার যে লেখাগুলো আছে এগুলো আমাকে পড়ে শোনাও",
  "এই পেজে কী লেখা আছে?",
  "Read what's on this screen"
];
for (const utterance of positives) {
  assert.equal(context.isScreenReadRequest(utterance), true, "screen request must route natively: " + utterance);
}
for (const utterance of ["হ্যালো, কেমন আছো?", "ইউটিউব খোলো", "স্ক্রিনশট কীভাবে নিতে হয়?"]) {
  assert.equal(context.isScreenReadRequest(utterance), false, "ordinary chat must not trigger screen inspection: " + utterance);
}

const readerStart = html.indexOf("async function readCurrentScreen");
const readerEnd = html.indexOf("let liveToolCallHandled", readerStart);
const reader = html.slice(readerStart, readerEnd);
assert.match(reader, /callTool\('inspect_screen','','',60000\)/, "first-run language model download needs a bounded 60-second inspection timeout");
assert.match(reader, /result\.appLabel/, "unknown app package names must resolve to the Android application label");
assert.match(reader, /else speak\(message\)/, "non-Live voice mode must speak the OCR result");
assert.match(reader, /if\(!result\|\|\(!result\.packageName&&!result\.ocrText&&!\(result\.items\|\|\[\]\)\.length\)\)/, "OCR text must remain readable even if Accessibility cannot identify the package");
assert.match(reader, /slice\(0,50\)/, "reader should return a useful bounded set of visible labels");

const native = fs.readFileSync("app/src/main/java/com/ruminai/app/RuminAccessibilityService.kt", "utf8");
const ocr = fs.readFileSync("app/src/main/java/com/ruminai/app/BengaliScreenOcr.kt", "utf8");
const gradle = fs.readFileSync("app/build.gradle.kts", "utf8");
const guard = fs.readFileSync("app/src/main/java/com/ruminai/app/RuminVoiceIntentGuard.kt", "utf8");
assert.match(gradle, /cz\.adaptech\.tesseract4android:tesseract4android:4\.9\.0/, "maintained Tesseract 5 Android engine must be included");
assert.match(ocr, /tessdata_fast\/main\/script\/Bengali\.traineddata/, "official Bengali script model must be used");
assert.match(ocr, /context\.filesDir/, "trained data must remain in app-private storage");
assert.match(ocr, /MAX_MODEL_BYTES/, "model download must have a strict size limit");
assert.match(ocr, /MODEL_SHA256/, "downloaded language model must be pinned to a SHA-256 digest");
assert.match(ocr, /sha256\(temporary\) != MODEL_SHA256/, "model must be verified before installation");
assert.match(ocr, /temporary\.renameTo\(destination\)/, "model install must be atomic");
assert.match(ocr, /api\.getUTF8Text\(\)/, "Tesseract must return Unicode text");
assert.match(native, /ScreenOcrText\.merge\(latinText, bengali\.text\)/, "Latin and Bengali OCR must be combined");
assert.match(native, /applicationLabel\(snapshot\.packageName\)/, "native screen result must contain the actual app label");
assert.match(guard, /asksCurrentLocation/, "voice detector must handle natural current-app/location questions");
assert.ok(html.includes("if(userText&&likelyWrongSpeechLanguage(userText))"), "Live Voice must reject non-Bengali ASR drift instead of answering the wrong transcript");
assert.ok(html.includes("if(userText&&isScreenReadRequest(userText))"), "screen-read requests must take priority over model-generated refusals even after a Live tool call");
assert.ok(html.includes("status('আগের একটি কাজ বিরতিতে আছে; চাইলে স্বাভাবিক ভাষায় চালিয়ে যেতে বলুন।')"), "restored checkpoints must not inject unsolicited chat messages");
assert.ok(!html.includes("add('বস, আগের একটি কাজ অসমাপ্ত আছে:"), "restored checkpoints must stay resumable without repeating the old task in chat");
assert.match(html, /বাংলা কণ্ঠ আবার শুনতে প্রস্তুত/, "wrong-language Live Voice turns must ask the user to repeat in Bengali");

console.log("Screen Agent contract passed: natural Bengali routing, Latin+Bengali OCR, app identification, private model storage, and voice read-out.");
