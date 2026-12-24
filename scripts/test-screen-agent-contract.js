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

const positives = [
  "আমার স্ক্রিনটা কি দেখতে পারতেছো?",
  "আমি যে এখন যে স্ক্রিনটা আছি এইটার যে লেখাগুলো আছে এগুলো আমাকে পড়ে শোনাও",
  "এখন আমি কোন অ্যাপে আছি?",
  "আমি এখন কোন স্ক্রিনে আছি?",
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
assert.match(reader, /if\(!fromLive\)\{reply\(message,emotion\);return;\}/, "non-Live screen reading must keep the normal reply path");
const replyStart = html.indexOf("function reply(text,emotion){");
const replyEnd = html.indexOf("/* ---------- Phone Awareness", replyStart);
assert.ok(replyStart >= 0 && replyEnd > replyStart, "normal reply function must exist");
assert.match(html.slice(replyStart, replyEnd), /if\(voiceMode&&!live\)[\s\S]*?speak\(text\)/, "non-Live voice mode must continue speaking through the normal reply function");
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
assert.match(html, /agentResumeBanner/, "saved unfinished tasks must expose an explicit resume control after WebView recreation");
assert.match(html, /firstAction=\{tool:'inspect_screen'\}/, "interrupted in-flight tasks must inspect the current screen before replanning");
assert.match(html, /messageOutcomeVerified/, "message compose actions must not be reported as sent without screen evidence");
assert.match(html, /deliveryEvidence/, "message completion must require visible send/delivery evidence");

console.log("Screen Agent contract passed: natural Bengali routing, Latin+Bengali OCR, app identification, private model storage, and voice read-out.");
