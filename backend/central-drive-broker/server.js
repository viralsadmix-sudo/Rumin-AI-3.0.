import crypto from "node:crypto";
import express from "express";
import { Firestore, FieldValue } from "@google-cloud/firestore";
import { google } from "googleapis";
import { Readable } from "node:stream";
import { validateEnvelope } from "./memory-envelope.js";

const app = express();
app.disable("x-powered-by");
app.use(express.json({ limit: "12mb", strict: true }));
app.use((req, res, next) => {
  res.setHeader("Cache-Control", "no-store");
  res.setHeader("X-Content-Type-Options", "nosniff");
  res.setHeader("Referrer-Policy", "no-referrer");
  next();
});

const PORT = Number(process.env.PORT || 8080);
const PROJECT_ID = process.env.GOOGLE_CLOUD_PROJECT;
const DRIVE_ROOT_FOLDER_ID = process.env.RUMIN_DRIVE_ROOT_FOLDER_ID;
const OAUTH_CLIENT_ID = process.env.RUMIN_ADMIN_OAUTH_CLIENT_ID;
const OAUTH_CLIENT_SECRET = process.env.RUMIN_ADMIN_OAUTH_CLIENT_SECRET;
const OAUTH_REFRESH_TOKEN = process.env.RUMIN_ADMIN_DRIVE_REFRESH_TOKEN;
const MAX_ENVELOPE_BYTES = 10 * 1024 * 1024;
const firestore = new Firestore(PROJECT_ID ? { projectId: PROJECT_ID } : undefined);
const deviceCollection = firestore.collection("rumin_central_device_tokens");

let driveClientPromise;
function driveClient() {
  if (!driveClientPromise) {
    if (!OAUTH_CLIENT_ID || !OAUTH_CLIENT_SECRET || !OAUTH_REFRESH_TOKEN || !DRIVE_ROOT_FOLDER_ID) {
      throw new Error("Central Drive broker secrets or root folder are not configured.");
    }
    const auth = new google.auth.OAuth2(OAUTH_CLIENT_ID, OAUTH_CLIENT_SECRET);
    auth.setCredentials({ refresh_token: OAUTH_REFRESH_TOKEN });
    driveClientPromise = Promise.resolve(google.drive({ version: "v3", auth }));
  }
  return driveClientPromise;
}

function sha256(value) {
  return crypto.createHash("sha256").update(value).digest("hex");
}
function safeEqual(a, b) {
  const aa = Buffer.from(String(a));
  const bb = Buffer.from(String(b));
  return aa.length === bb.length && crypto.timingSafeEqual(aa, bb);
}
function bearer(req) {
  const value = req.headers.authorization || "";
  return value.startsWith("Bearer ") ? value.slice(7).trim() : "";
}
function driveEscape(value) {
  return String(value).replaceAll("\\", "\\\\").replaceAll("'", "\\'");
}
function sendError(res, status, code, message) {
  return res.status(status).json({ ok: false, code, message });
}

async function googleIdentity(accessToken) {
  if (!accessToken || accessToken.length > 8192) throw new Error("Google access token is missing or invalid.");
  const response = await fetch("https://www.googleapis.com/oauth2/v3/userinfo", {
    headers: { Authorization: `Bearer ${accessToken}` },
    signal: AbortSignal.timeout(10000)
  });
  if (!response.ok) throw new Error("Google account verification failed.");
  const identity = await response.json();
  if (!identity.sub || !identity.email || identity.email_verified !== true) {
    throw new Error("A verified Google account is required.");
  }
  return identity;
}

async function requireDevice(req, res, next) {
  try {
    const token = bearer(req);
    if (!token || token.length < 32 || token.length > 256) return sendError(res, 401, "AUTH_REQUIRED", "A valid Rumin device token is required.");
    const tokenHash = sha256(token);
    const ref = deviceCollection.doc(tokenHash);
    const snapshot = await ref.get();
    if (!snapshot.exists) return sendError(res, 401, "TOKEN_INVALID", "This device is not enrolled.");
    const record = snapshot.data();
    if (record.active !== true) return sendError(res, 401, "TOKEN_REVOKED", "This device authorization has been revoked.");
    req.device = { tokenHash, ref, ...record };
    await ref.update({ lastSeenAt: FieldValue.serverTimestamp() });
    next();
  } catch (error) {
    console.error("device auth failed", error?.message || error);
    sendError(res, 503, "AUTH_UNAVAILABLE", "Device authorization service is temporarily unavailable.");
  }
}

async function findOrCreateUserFolder(userHash) {
  const drive = await driveClient();
  const query = [
    `'${driveEscape(DRIVE_ROOT_FOLDER_ID)}' in parents`,
    "mimeType='application/vnd.google-apps.folder'",
    "trashed=false",
    `name='u-${userHash}'`
  ].join(" and ");
  const found = await drive.files.list({ q: query, pageSize: 1, fields: "files(id,name)" });
  if (found.data.files?.length) return found.data.files[0].id;
  const created = await drive.files.create({
    requestBody: {
      name: `u-${userHash}`,
      mimeType: "application/vnd.google-apps.folder",
      parents: [DRIVE_ROOT_FOLDER_ID],
      appProperties: { app: "rumin-ai", schema: "central-memory-v1" }
    },
    fields: "id,name"
  });
  return created.data.id;
}


async function findMemoryFile(folderId) {
  const drive = await driveClient();
  const result = await drive.files.list({
    q: `'${driveEscape(folderId)}' in parents and name='memory-v1.json.enc' and trashed=false`,
    pageSize: 1,
    fields: "files(id,name,modifiedTime,size)"
  });
  return result.data.files?.[0] || null;
}

async function putEncryptedMemory(userHash, envelope) {
  const drive = await driveClient();
  const folderId = await findOrCreateUserFolder(userHash);
  const existing = await findMemoryFile(folderId);
  const content = JSON.stringify(envelope);
  const media = { mimeType: "application/json", body: Readable.from([content]) };
  if (existing) {
    const updated = await drive.files.update({
      fileId: existing.id,
      media,
      fields: "id,name,modifiedTime,size"
    });
    return updated.data;
  }
  const created = await drive.files.create({
    requestBody: {
      name: "memory-v1.json.enc",
      mimeType: "application/json",
      parents: [folderId],
      appProperties: { app: "rumin-ai", schema: "central-memory-v1" }
    },
    media,
    fields: "id,name,modifiedTime,size"
  });
  return created.data;
}

async function getEncryptedMemory(userHash) {
  const folderId = await findOrCreateUserFolder(userHash);
  const file = await findMemoryFile(folderId);
  if (!file) return null;
  const drive = await driveClient();
  const response = await drive.files.get({ fileId: file.id, alt: "media" }, { responseType: "stream" });
  const chunks = [];
  let total = 0;
  for await (const chunk of response.data) {
    total += chunk.length;
    if (total > MAX_ENVELOPE_BYTES) throw new Error("Stored memory exceeds the configured size limit.");
    chunks.push(Buffer.from(chunk));
  }
  const parsed = JSON.parse(Buffer.concat(chunks).toString("utf8"));
  if (!validateEnvelope(parsed)) throw new Error("Stored memory envelope is invalid.");
  return { envelope: parsed, modifiedTime: file.modifiedTime || null };
}

app.get("/healthz", (_req, res) => res.json({ ok: true, service: "rumin-central-drive-broker", version: 1 }));

app.post("/v1/devices/enroll", async (req, res) => {
  let identity;
  try {
    identity = await googleIdentity(bearer(req));
  } catch (error) {
    return sendError(res, 401, "GOOGLE_AUTH_FAILED", error?.message || "Google account verification failed.");
  }
  try {
    const deviceId = String(req.body?.deviceId || "");
    if (!/^[A-Za-z0-9._:-]{8,128}$/.test(deviceId)) return sendError(res, 400, "DEVICE_ID_INVALID", "A valid installation ID is required.");
    const token = crypto.randomBytes(48).toString("base64url");
    const tokenHash = sha256(token);
    const userSubHash = sha256(identity.sub);
    const candidates = await deviceCollection.where("userSubHash", "==", userSubHash).get();
    const activeDevices = candidates.docs.filter((doc) => doc.data().active === true);
    const sameDevice = activeDevices.filter((doc) => doc.data().deviceId === deviceId);
    if (activeDevices.length >= 10 && sameDevice.length === 0) {
      return sendError(res, 429, "DEVICE_LIMIT_REACHED", "This Google account already has 10 active Rumin devices. Revoke an unused device first.");
    }
    const batch = firestore.batch();
    for (const old of sameDevice) batch.update(old.ref, { active: false, revokedAt: FieldValue.serverTimestamp() });
    batch.set(deviceCollection.doc(tokenHash), {
      userSubHash,
      email: identity.email,
      deviceId,
      active: true,
      createdAt: FieldValue.serverTimestamp(),
      lastSeenAt: FieldValue.serverTimestamp()
    });
    await batch.commit();
    res.json({ ok: true, syncToken: token, email: identity.email, storage: "admin-google-drive", encryptedAtRest: true });
  } catch (error) {
    console.error("enrollment failed", error?.message || error);
    sendError(res, 503, "ENROLLMENT_UNAVAILABLE", "Central enrollment service is temporarily unavailable.");
  }
});

app.put("/v1/memory", requireDevice, async (req, res) => {
  try {
    const envelope = req.body;
    if (!validateEnvelope(envelope)) return sendError(res, 400, "ENVELOPE_INVALID", "Only a valid client-encrypted Rumin memory envelope is accepted.");
    if (Buffer.byteLength(JSON.stringify(envelope), "utf8") > MAX_ENVELOPE_BYTES) return sendError(res, 413, "MEMORY_TOO_LARGE", "Encrypted memory exceeds the 10 MB limit.");
    const result = await putEncryptedMemory(req.device.userSubHash, envelope);
    res.json({ ok: true, modifiedTime: result.modifiedTime || new Date().toISOString(), bytes: Number(result.size || 0) });
  } catch (error) {
    console.error("memory upload failed", error?.message || error);
    sendError(res, 502, "DRIVE_WRITE_FAILED", "Encrypted memory could not be saved to the administrator Drive.");
  }
});

app.get("/v1/memory", requireDevice, async (req, res) => {
  try {
    const result = await getEncryptedMemory(req.device.userSubHash);
    if (!result) return sendError(res, 404, "MEMORY_NOT_FOUND", "No central memory backup exists for this account yet.");
    res.json({ ok: true, modifiedTime: result.modifiedTime, envelope: result.envelope });
  } catch (error) {
    console.error("memory download failed", error?.message || error);
    sendError(res, 502, "DRIVE_READ_FAILED", "Encrypted memory could not be read from the administrator Drive.");
  }
});

app.post("/v1/devices/revoke", requireDevice, async (req, res) => {
  try {
    await req.device.ref.update({ active: false, revokedAt: FieldValue.serverTimestamp() });
    res.json({ ok: true, revoked: true });
  } catch (error) {
    console.error("revoke failed", error?.message || error);
    sendError(res, 503, "REVOKE_FAILED", "Device authorization could not be revoked.");
  }
});

app.use((error, _req, res, _next) => {
  console.error("request failed", error?.message || error);
  sendError(res, 400, "BAD_REQUEST", "Request could not be processed.");
});

app.listen(PORT, "0.0.0.0", () => {
  console.log(`Rumin Central Drive Broker listening on ${PORT}`);
});
