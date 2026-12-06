const fs = require("node:fs");
const vm = require("node:vm");

const html = fs.readFileSync("app/src/main/assets/index.html", "utf8");
const start = html.indexOf("function looksLikePhoneTask(raw){");
const end = html.indexOf("\nasync function think(text,hidden){", start);
if (start < 0 || end < 0) throw new Error("Could not locate the production phone-task detector");

const detector = html.slice(start, end) + "\nthis.detectPhoneTask = looksLikePhoneTask;";
const context = {
  bn2en: (value) => String(value).replace(/[০-৯]/g, (digit) => String(digit.charCodeAt(0) - 0x09e6)),
};
vm.runInNewContext(detector, context);

const cases = [
  ["Notion অ্যাপে নতুন একটা নোট বানিয়ে দাও", true],
  ["Spotify-তে আমার playlist shuffle করে দাও", true],
  ["আমার ফোনে hotspot অন করো", true],
  ["ফোনের brightness ৫০% করো", true],
  ["Open Obsidian and find my project note", true],
  ["হোম স্ক্রিনে নিয়ে যাও", true],
  ["আমাকে হোমে ফিরিয়ে দাও", true],
  ["Organize my downloads by size", true],
  ["Take a screenshot", true],
  ["Long press the item", true],
  ["Drag this item to the folder", true],
  ["একটা গান প্লে করো", true],

  ["একটা কবিতা লিখে দাও", false],
  ["একটা গান সাজেস্ট করো", false],
  ["কীভাবে hotspot চালু করব?", false],
  ["Explain how to set up a timer", false],
];

const failures = [];
for (const [input, expected] of cases) {
  const actual = context.detectPhoneTask(input);
  if (actual !== expected) failures.push({ input, expected, actual });
}
if (failures.length) {
  process.stderr.write(JSON.stringify(failures, null, 2) + "\n");
  process.exit(1);
}
process.stdout.write(`Passed ${cases.length} natural-language intent routing cases.\n`);
