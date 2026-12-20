const fs = require("node:fs");
const vm = require("node:vm");

const html = fs.readFileSync("app/src/main/assets/index.html", "utf8");
const start = html.indexOf("/* Persistent Skill Engine:");
const end = html.indexOf("const MOODS=", start);
if (start < 0 || end < 0) throw new Error("Skill Engine source block not found");

const store = new Map();
const context = {
  LS: {
    get: (key, fallback = "") => store.has(key) ? store.get(key) : fallback,
    set: (key, value) => { store.set(key, String(value)); return true; },
  },
  window: {},
};
vm.runInNewContext(html.slice(start, end) + "\nthis.vault = SkillVault;", context);
const vault = context.vault;

if (!Array.isArray(vault.catalog) || vault.catalog.length !== 7) throw new Error("Built-in Bengali skill catalog must contain seven intents");
const byId = Object.fromEntries(vault.catalog.map(skill => [skill.id, skill]));
for (const id of ["open_app", "youtube_search", "call", "whatsapp_send", "scroll_down", "go_back", "read_screen"]) {
  if (!byId[id] || !byId[id].tool) throw new Error("Missing tool mapping for " + id);
}
if (byId.call.confirm !== true || byId.whatsapp_send.confirm !== true) throw new Error("Side-effect skills must require confirmation");
if (byId.youtube_search.tool !== "youtube" || byId.read_screen.tool !== "inspect_screen" || byId.go_back.tool !== "back") {
  throw new Error("Built-in intents must map to supported runtime tools");
}

if (!vault.save("Daily setup", "Open the daily workspace", [
  { tool: "open_app", a: "Calendar", b: "" },
  { tool: "inspect_screen", a: "", b: "" },
])) throw new Error("A safe reusable workflow should save");

if (!vault.find("daily setup")) throw new Error("Case-insensitive skill lookup failed");
if (vault.context("Daily setup")[0]?.selected !== true) throw new Error("Explicitly selected skill was not prioritized");
if (vault.context("Daily setup")[0]?.mode !== "adaptive_guide_only") throw new Error("Skill must be marked as an adaptive guide");

if (vault.save("Unsafe call", "Must not replay calls", [
  { tool: "call", a: "123", b: "" },
])) throw new Error("Call actions must not be saved");

if (vault.save("Unsafe publish", "Must not replay social commits", [
  { tool: "tap", a: "10,20", b: JSON.stringify({ platform: "facebook", account: "me", target: "post", content: "publish" }) },
])) throw new Error("Social publish approval payload must not be saved");

if (vault.save("Too many", "Invalid workflow", Array.from({ length: 13 }, () => ({ tool: "inspect_screen" })))) {
  throw new Error("Workflows longer than 12 steps must be rejected");
}

if (!vault.save("Daily setup", "Updated workflow", [{ tool: "inspect_screen" }])) throw new Error("Updating an existing skill failed");
if (vault.list().length !== 1 || vault.find("Daily setup").description !== "Updated workflow") {
  throw new Error("Skill update must replace the previous entry, not duplicate it");
}

process.stdout.write("Passed Skill Engine save, lookup, selected-context, adaptive-only, unsafe-action rejection, length-limit and update tests.\n");
