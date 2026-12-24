/**
 * Rumin AI Web Platform API — Google Apps Script backend.
 * Deploy as Web App (execute as owner, access: anyone). Secrets belong in Script Properties.
 * Public endpoints verify Google identity and issue short-lived opaque sessions.
 */
const WEB_BUILD = "rumin-web-platform-v1";
const WEB_SESSION_TTL = 12 * 60 * 60;
const WEB_MAX_BODY = 900000;
const WEB_MAX_MEMORY = 8 * 1024 * 1024;
const WEB_MEMORY_FILE = "web-memory-v1.json.enc";
const WEB_MODELS = ["gemini-2.5-flash", "gemini-2.0-flash"];

function doGet(e) {
  const route = String(e && e.parameter && e.parameter.route || "");
  if (route !== "/healthz") return webJson_({ok:false, code:"POST_REQUIRED"});
  const p = PropertiesService.getScriptProperties();
  return webJson_({
    ok: !!p.getProperty("RUMIN_WEB_GOOGLE_CLIENT_ID") && !!p.getProperty("RUMIN_WEB_GEMINI_API_KEY") && !!p.getProperty("RUMIN_WEB_DRIVE_ROOT_ID"),
    service: "rumin-web-platform",
    build: WEB_BUILD,
    googleConfigured: !!p.getProperty("RUMIN_WEB_GOOGLE_CLIENT_ID"),
    aiConfigured: !!p.getProperty("RUMIN_WEB_GEMINI_API_KEY"),
    driveConfigured: !!p.getProperty("RUMIN_WEB_DRIVE_ROOT_ID")
  });
}

function doPost(e) {
  try {
    const route = String(e && e.parameter && e.parameter.route || "");
    const body = webParse_(e);
    if (route === "/v1/auth/google") return webGoogleLogin_(body);
    if (route === "/v1/auth/logout") return webLogout_(body);
    if (route === "/v1/chat") return webChat_(body);
    if (route === "/v1/memory") return webMemory_(body);
    if (route === "/v1/admin/config") return webAdminConfig_(body);
    return webJson_({ok:false, code:"NOT_FOUND", message:"Unknown Rumin API route."});
  } catch (err) {
    console.error("Rumin web API error: " + String(err && err.message || err));
    return webJson_({ok:false, code:"SERVER_ERROR", message:"Rumin could not process this request. Please try again."});
  }
}

function webParse_(e) {
  const raw = e && e.postData && e.postData.contents || "{}";
  if (raw.length > WEB_MAX_BODY) throw new Error("Request too large");
  const value = JSON.parse(raw);
  if (!value || typeof value !== "object" || Array.isArray(value)) throw new Error("Invalid request");
  return value;
}
function webJson_(value) {
  return ContentService.createTextOutput(JSON.stringify(value)).setMimeType(ContentService.MimeType.JSON);
}
function webHash_(value) {
  const bytes = Utilities.computeDigest(Utilities.DigestAlgorithm.SHA_256, String(value), Utilities.Charset.UTF_8);
  return bytes.map(b => ("0" + ((b + 256) % 256).toString(16)).slice(-2)).join("");
}
function webToken_() {
  return Utilities.getUuid().replace(/-/g,"") + Utilities.getUuid().replace(/-/g,"") +
    Utilities.getUuid().replace(/-/g,"") + Utilities.getUuid().replace(/-/g,"");
}
function webProps_() { return PropertiesService.getScriptProperties(); }
function webRoot_() {
  const id = webProps_().getProperty("RUMIN_WEB_DRIVE_ROOT_ID");
  if (!id) throw new Error("Run setupRuminWebPlatform() first");
  return DriveApp.getFolderById(id);
}
function setupRuminWebPlatform() {
  const p = webProps_();
  let id = p.getProperty("RUMIN_WEB_DRIVE_ROOT_ID");
  if (!id) {
    id = DriveApp.createFolder("Rumin AI Web Platform Data").getId();
    p.setProperty("RUMIN_WEB_DRIVE_ROOT_ID", id);
  }
  return "Rumin Web Platform Drive folder ready: " + id;
}
function webRegistryFile_(root) {
  const files = root.getFilesByName("rumin-web-registry-v1.json");
  return files.hasNext() ? files.next() : root.createFile("rumin-web-registry-v1.json", "{}", MimeType.PLAIN_TEXT);
}
function webWithLock_(fn) {
  const lock = LockService.getScriptLock();
  lock.waitLock(15000);
  try { return fn(webRoot_()); } finally { lock.releaseLock(); }
}
function webGoogleLogin_(body) {
  const access = String(body.googleAccessToken || "");
  if (access.length < 20 || access.length > 8192) return webJson_({ok:false,code:"GOOGLE_TOKEN_REQUIRED"});
  const p = webProps_();
  const clientId = p.getProperty("RUMIN_WEB_GOOGLE_CLIENT_ID");
  if (!clientId) return webJson_({ok:false,code:"GOOGLE_NOT_CONFIGURED",message:"Google Login is not configured by the administrator yet."});
  const infoResponse = UrlFetchApp.fetch("https://oauth2.googleapis.com/tokeninfo?access_token=" + encodeURIComponent(access), {muteHttpExceptions:true});
  if (infoResponse.getResponseCode() !== 200) return webJson_({ok:false,code:"GOOGLE_TOKEN_INVALID"});
  const tokenInfo = JSON.parse(infoResponse.getContentText());
  if (tokenInfo.aud && tokenInfo.aud !== clientId && tokenInfo.azp !== clientId) return webJson_({ok:false,code:"GOOGLE_CLIENT_MISMATCH"});
  const userResponse = UrlFetchApp.fetch("https://www.googleapis.com/oauth2/v3/userinfo", {
    headers:{Authorization:"Bearer " + access}, muteHttpExceptions:true
  });
  if (userResponse.getResponseCode() !== 200) return webJson_({ok:false,code:"GOOGLE_IDENTITY_FAILED"});
  const user = JSON.parse(userResponse.getContentText());
  if (!user.sub || !user.email || user.email_verified !== true) return webJson_({ok:false,code:"GOOGLE_EMAIL_UNVERIFIED"});
  const owners = (p.getProperty("RUMIN_OWNER_EMAILS") || "").split(",").map(x => x.trim().toLowerCase()).filter(Boolean);
  const role = owners.indexOf(String(user.email).toLowerCase()) >= 0 ? "owner" : "user";
  const token = webToken_();
  const now = Date.now();
  const session = {userHash:webHash_(user.sub),email:String(user.email).toLowerCase(),name:String(user.name || ""),picture:String(user.picture || ""),role:role,expiresAt:now + WEB_SESSION_TTL * 1000};
  return webWithLock_(root => {
    const file = webRegistryFile_(root);
    let registry = {};
    try { registry = JSON.parse(file.getBlob().getDataAsString("UTF-8") || "{}"); } catch (_) {}
    Object.keys(registry).forEach(k => { if (!registry[k].expiresAt || registry[k].expiresAt < now) delete registry[k]; });
    registry[webHash_(token)] = session;
    file.setContent(JSON.stringify(registry));
    return webJson_({ok:true,sessionToken:token,user:{email:session.email,name:session.name,picture:session.picture,role:role},expiresAt:session.expiresAt});
  });
}
function webSession_(body, root) {
  const token = String(body.sessionToken || "");
  if (token.length < 32 || token.length > 256) return null;
  const file = webRegistryFile_(root);
  const registry = JSON.parse(file.getBlob().getDataAsString("UTF-8") || "{}");
  const key = webHash_(token);
  const session = registry[key];
  if (!session || session.expiresAt < Date.now()) {
    if (session) { delete registry[key]; file.setContent(JSON.stringify(registry)); }
    return null;
  }
  return {key:key,session:session,registry:registry,file:file};
}
function webLogout_(body) {
  return webWithLock_(root => {
    const auth = webSession_(body, root);
    if (auth) { delete auth.registry[auth.key]; auth.file.setContent(JSON.stringify(auth.registry)); }
    return webJson_({ok:true,signedOut:true});
  });
}
function webChat_(body) {
  return webWithLock_(root => {
    const auth = webSession_(body, root);
    if (!auth) return webJson_({ok:false,code:"SESSION_EXPIRED",message:"Please sign in again."});
    const prompt = String(body.message || "").trim();
    if (!prompt || prompt.length > 8000) return webJson_({ok:false,code:"PROMPT_INVALID",message:"Message must be between 1 and 8,000 characters."});
    const cache = CacheService.getScriptCache();
    const day = Utilities.formatDate(new Date(), "UTC", "yyyyMMdd");
    const rateKey = "chat:" + auth.session.userHash + ":" + day;
    const used = Number(cache.get(rateKey) || 0);
    if (used >= 60) return webJson_({ok:false,code:"RATE_LIMIT",message:"Daily chat limit reached. Please try later."});
    cache.put(rateKey, String(used + 1), 86400);
    const apiKey = webProps_().getProperty("RUMIN_WEB_GEMINI_API_KEY");
    if (!apiKey) return webJson_({ok:false,code:"AI_NOT_CONFIGURED",message:"AI provider is not configured by the administrator yet."});
    const model = WEB_MODELS.indexOf(String(body.model || "")) >= 0 ? String(body.model) : (webProps_().getProperty("RUMIN_WEB_GEMINI_MODEL") || WEB_MODELS[0]);
    const history = Array.isArray(body.history) ? body.history.slice(-10).filter(m => m && ["user","model"].indexOf(m.role) >= 0 && typeof m.text === "string").map(m => ({role:m.role,parts:[{text:m.text.slice(0,4000)}]})) : [];
    history.push({role:"user",parts:[{text:prompt}]});
    const payload = {systemInstruction:{parts:[{text:"You are Rumin AI, a helpful, careful, Bengali-first personal assistant. Reply in the user's language. Be honest when uncertain, distinguish facts from assumptions, and never ask for passwords, OTPs, recovery codes, or API secrets. Do not claim device actions were performed unless a connected device tool confirms them."}]},contents:history,generationConfig:{temperature:0.6,maxOutputTokens:1200}};
    const response = UrlFetchApp.fetch("https://generativelanguage.googleapis.com/v1beta/models/" + encodeURIComponent(model) + ":generateContent?key=" + encodeURIComponent(apiKey), {
      method:"post",contentType:"application/json",payload:JSON.stringify(payload),muteHttpExceptions:true
    });
    if (response.getResponseCode() !== 200) {
      console.warn("Gemini provider returned HTTP " + response.getResponseCode());
      return webJson_({ok:false,code:"AI_PROVIDER_ERROR",message:"AI Provider এখন উত্তর দিতে পারছে না। কিছুক্ষণ পরে আবার চেষ্টা করুন।"});
    }
    const data = JSON.parse(response.getContentText());
    const answer = data.candidates && data.candidates[0] && data.candidates[0].content && data.candidates[0].content.parts
      ? data.candidates[0].content.parts.map(p => p.text || "").join("") : "";
    if (!answer) return webJson_({ok:false,code:"AI_EMPTY_RESPONSE",message:"AI Provider খালি উত্তর দিয়েছে। আবার চেষ্টা করুন।"});
    return webJson_({ok:true,answer:answer,model:model,remaining:59-used});
  });
}
function webMemory_(body) {
  return webWithLock_(root => {
    const auth = webSession_(body, root);
    if (!auth) return webJson_({ok:false,code:"SESSION_EXPIRED",message:"Please sign in again."});
    const folderName = "web-u-" + auth.session.userHash;
    const folders = root.getFoldersByName(folderName);
    const folder = folders.hasNext() ? folders.next() : root.createFolder(folderName);
    if (body.operation === "save") {
      const envelope = body.envelope;
      if (!webValidEnvelope_(envelope)) return webJson_({ok:false,code:"ENVELOPE_INVALID",message:"Only client-encrypted memory is accepted."});
      const text = JSON.stringify(envelope);
      if (Utilities.newBlob(text).getBytes().length > WEB_MAX_MEMORY) return webJson_({ok:false,code:"MEMORY_TOO_LARGE"});
      const files = folder.getFilesByName(WEB_MEMORY_FILE);
      const file = files.hasNext() ? files.next() : folder.createFile(WEB_MEMORY_FILE,text,MimeType.PLAIN_TEXT);
      file.setContent(text);
      return webJson_({ok:true,modifiedTime:file.getLastUpdated().toISOString()});
    }
    if (body.operation === "load") {
      const files = folder.getFilesByName(WEB_MEMORY_FILE);
      if (!files.hasNext()) return webJson_({ok:false,code:"MEMORY_NOT_FOUND"});
      const file = files.next();
      const text = file.getBlob().getDataAsString("UTF-8");
      if (Utilities.newBlob(text).getBytes().length > WEB_MAX_MEMORY) return webJson_({ok:false,code:"MEMORY_TOO_LARGE"});
      const envelope = JSON.parse(text);
      if (!webValidEnvelope_(envelope)) return webJson_({ok:false,code:"ENVELOPE_INVALID"});
      return webJson_({ok:true,envelope:envelope,modifiedTime:file.getLastUpdated().toISOString()});
    }
    return webJson_({ok:false,code:"OPERATION_INVALID"});
  });
}
function webValidEnvelope_(v) {
  if (!v || v.format !== "rumin-web-memory-encrypted" || v.version !== 1 || typeof v.iv !== "string" || typeof v.ciphertext !== "string") return false;
  const w = v.wrappedKey || {};
  if (w.kdf !== "PBKDF2WithHmacSHA256" || !Number.isInteger(w.iterations) || w.iterations < 100000 || w.iterations > 1000000) return false;
  try {
    return Utilities.base64Decode(v.iv).length === 12 && Utilities.base64Decode(v.ciphertext).length >= 16 &&
      Utilities.base64Decode(w.salt).length === 16 && Utilities.base64Decode(w.iv).length === 12 &&
      Utilities.base64Decode(w.ciphertext).length === 48;
  } catch (_) { return false; }
}
function webAdminConfig_(body) {
  return webWithLock_(root => {
    const auth = webSession_(body, root);
    if (!auth || auth.session.role !== "owner") return webJson_({ok:false,code:"OWNER_REQUIRED",message:"Owner access is required."});
    if (body.action === "get") {
      return webJson_({ok:true,model:webProps_().getProperty("RUMIN_WEB_GEMINI_MODEL") || WEB_MODELS[0],models:WEB_MODELS,aiConfigured:!!webProps_().getProperty("RUMIN_WEB_GEMINI_API_KEY")});
    }
    if (body.action === "set-model") {
      const model = String(body.model || "");
      if (WEB_MODELS.indexOf(model) < 0) return webJson_({ok:false,code:"MODEL_NOT_ALLOWED"});
      webProps_().setProperty("RUMIN_WEB_GEMINI_MODEL",model);
      return webJson_({ok:true,model:model});
    }
    return webJson_({ok:false,code:"ACTION_INVALID"});
  });
}
