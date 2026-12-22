/**
 * Rumin AI Central Drive Broker — Google Apps Script edition.
 *
 * Deploy as a Web App: execute as the administrator, access for anyone.
 * All API calls use POST because Apps Script Web Apps do not expose arbitrary
 * request headers and do not support PUT handlers. Tokens are sent in JSON
 * bodies, never query strings.
 */

const MAX_CIPHERTEXT_BYTES = 10 * 1024 * 1024;
const MAX_ENVELOPE_BYTES = Math.ceil(MAX_CIPHERTEXT_BYTES * 4 / 3) + 64 * 1024;
const MAX_REQUEST_BODY_CHARS = MAX_ENVELOPE_BYTES + 64 * 1024;
const REGISTRY_FILE_NAME = "rumin-device-registry-v1.json";
const MEMORY_FILE_NAME = "memory-v1.json.enc";
const MEMORY_FILE_PREFIX = "memory-v1-device-";
const MAX_DEVICE_SNAPSHOTS = 10;
const BROKER_BUILD_ID = "rumin-central-memory-multidevice-v2";

function verifyDriveReadWrite_(root) {
  let probe = null;
  let contentVerified = false;
  let cleanupVerified = false;
  try {
    const expected = "rumin-drive-health-" + Utilities.getUuid();
    probe = root.createFile("rumin-health-probe-" + Utilities.getUuid() + ".txt", expected, MimeType.PLAIN_TEXT);
    contentVerified = probe.getBlob().getDataAsString("UTF-8") === expected;
    if (!contentVerified) return false;
    probe.setTrashed(true);
    cleanupVerified = probe.isTrashed() === true;
    return cleanupVerified;
  } catch (_) {
    return false;
  } finally {
    // A failed trash operation must make the probe fail, not silently report healthy storage.
    if (probe && !cleanupVerified) {
      try {
        probe.setTrashed(true);
        cleanupVerified = probe.isTrashed() === true;
      } catch (_) { /* health remains false */ }
    }
  }
}

function doGet(e) {
  const route = String((e && e.parameter && e.parameter.route) || "");
  if (route === "/healthz") {
    const rootId = PropertiesService.getScriptProperties().getProperty("RUMIN_DRIVE_ROOT_FOLDER_ID");
    let storageReady = false;
    let storageReadWriteReady = false;
    if (rootId) {
      try {
        const root = DriveApp.getFolderById(rootId);
        const registry = JSON.parse(getRegistryFile_(root).getBlob().getDataAsString("UTF-8") || "{}");
        const registryReady = !!registry && typeof registry === "object" && !Array.isArray(registry);
        storageReadWriteReady = registryReady && verifyDriveReadWrite_(root);
        storageReady = root.getId() === rootId && registryReady && storageReadWriteReady;
      } catch (_) {
        storageReady = false;
        storageReadWriteReady = false;
      }
    }
    return json_({
      ok: storageReady,
      service: "rumin-central-drive-broker-apps-script",
      version: 1,
      build: BROKER_BUILD_ID,
      storageReady: storageReady,
      storageReadWriteReady: storageReadWriteReady
    });
  }
  return json_({ ok: false, code: "POST_REQUIRED", message: "Use POST for Rumin broker API requests." });
}

function doPost(e) {
  try {
    const route = String((e && e.parameter && e.parameter.route) || "");
    const body = parseBody_(e);
    if (route === "/v1/devices/enroll") return enroll_(body);
    if (route === "/v1/memory") return memory_(body);
    if (route === "/v1/devices/revoke") return revoke_(body);
    return json_({ ok: false, code: "NOT_FOUND", message: "Unknown Rumin broker route." });
  } catch (err) {
    console.error("Rumin broker request failed: " + String(err && err.message || err));
    return json_({ ok: false, code: "BROKER_ERROR", message: "The central memory service could not process this request." });
  }
}

function setupRuminBroker() {
  const props = PropertiesService.getScriptProperties();
  let rootId = props.getProperty("RUMIN_DRIVE_ROOT_FOLDER_ID");
  let root;
  if (rootId) {
    root = DriveApp.getFolderById(rootId);
  } else {
    root = DriveApp.createFolder("Rumin AI Central Memory");
    props.setProperty("RUMIN_DRIVE_ROOT_FOLDER_ID", root.getId());
  }
  getRegistryFile_(root);
  return "Rumin broker storage is ready. Root folder ID: " + root.getId();
}

function parseBody_(e) {
  const raw = e && e.postData && e.postData.contents ? e.postData.contents : "{}";
  if (raw.length > MAX_REQUEST_BODY_CHARS) throw new Error("Request body too large.");
  const value = JSON.parse(raw);
  if (!value || typeof value !== "object" || Array.isArray(value)) throw new Error("Invalid JSON body.");
  return value;
}

function json_(value) {
  return ContentService.createTextOutput(JSON.stringify(value))
    .setMimeType(ContentService.MimeType.JSON);
}

function sha256_(value) {
  const bytes = Utilities.computeDigest(Utilities.DigestAlgorithm.SHA_256, String(value), Utilities.Charset.UTF_8);
  return bytes.map(function (b) { return ("0" + ((b + 256) % 256).toString(16)).slice(-2); }).join("");
}

function newToken_() {
  return Utilities.getUuid().replace(/-/g, "") +
    Utilities.getUuid().replace(/-/g, "") +
    Utilities.getUuid().replace(/-/g, "") +
    Utilities.getUuid().replace(/-/g, "");
}

function verifyGoogleUser_(accessToken) {
  if (typeof accessToken !== "string" || accessToken.length < 20 || accessToken.length > 8192) {
    throw new Error("A valid Google access token is required.");
  }
  const response = UrlFetchApp.fetch("https://www.googleapis.com/oauth2/v3/userinfo", {
    method: "get",
    headers: { Authorization: "Bearer " + accessToken },
    muteHttpExceptions: true
  });
  if (response.getResponseCode() !== 200) throw new Error("Google account verification failed.");
  const identity = JSON.parse(response.getContentText());
  if (!identity.sub || !identity.email || identity.email_verified !== true) {
    throw new Error("A verified Google account is required.");
  }
  return identity;
}

function getRootFolder_() {
  const id = PropertiesService.getScriptProperties().getProperty("RUMIN_DRIVE_ROOT_FOLDER_ID");
  if (!id) throw new Error("Run setupRuminBroker() once as the administrator before deploying.");
  return DriveApp.getFolderById(id);
}

function getRegistryFile_(root) {
  const props = PropertiesService.getScriptProperties();
  const knownId = props.getProperty("RUMIN_DEVICE_REGISTRY_FILE_ID");
  if (knownId) {
    try { return DriveApp.getFileById(knownId); } catch (_) { /* recreate below */ }
  }
  const files = root.getFilesByName(REGISTRY_FILE_NAME);
  const file = files.hasNext()
    ? files.next()
    : root.createFile(REGISTRY_FILE_NAME, "{}", MimeType.PLAIN_TEXT);
  props.setProperty("RUMIN_DEVICE_REGISTRY_FILE_ID", file.getId());
  return file;
}

function readRegistry_(root) {
  const parsed = JSON.parse(getRegistryFile_(root).getBlob().getDataAsString("UTF-8") || "{}");
  return parsed && typeof parsed === "object" && !Array.isArray(parsed) ? parsed : {};
}

function writeRegistry_(root, registry) {
  getRegistryFile_(root).setContent(JSON.stringify(registry));
}

function withRegistryLock_(callback) {
  const lock = LockService.getScriptLock();
  lock.waitLock(20000);
  try { return callback(getRootFolder_()); } finally { lock.releaseLock(); }
}

function enroll_(body) {
  let identity;
  try { identity = verifyGoogleUser_(body.googleAccessToken); }
  catch (err) {
    return json_({ ok: false, code: "GOOGLE_AUTH_FAILED", message: String(err.message || "Google account verification failed.") });
  }
  const deviceId = String(body.deviceId || "");
  if (!/^[A-Za-z0-9._:-]{8,128}$/.test(deviceId)) {
    return json_({ ok: false, code: "DEVICE_ID_INVALID", message: "A valid installation ID is required." });
  }
  return withRegistryLock_(function (root) {
    const registry = readRegistry_(root);
    const userSubHash = sha256_(identity.sub);
    const active = Object.keys(registry).filter(function (key) {
      return registry[key].userSubHash === userSubHash && registry[key].active === true;
    });
    const sameDevice = active.filter(function (key) { return registry[key].deviceId === deviceId; });
    if (active.length >= 10 && sameDevice.length === 0) {
      return json_({ ok: false, code: "DEVICE_LIMIT_REACHED", message: "This Google account already has 10 active Rumin devices. Revoke an unused device first." });
    }
    sameDevice.forEach(function (key) {
      registry[key].active = false;
      registry[key].revokedAt = new Date().toISOString();
    });
    const token = newToken_();
    registry[sha256_(token)] = {
      userSubHash: userSubHash,
      email: identity.email,
      deviceId: deviceId,
      active: true,
      createdAt: new Date().toISOString(),
      lastSeenAt: new Date().toISOString()
    };
    writeRegistry_(root, registry);
    return json_({ ok: true, syncToken: token, email: identity.email, storage: "admin-google-drive", encryptedAtRest: true });
  });
}

function requireDevice_(body, root, registry) {
  const token = String(body.syncToken || "");
  if (token.length < 32 || token.length > 256) return { error: "AUTH_REQUIRED", message: "A valid Rumin device token is required." };
  const tokenHash = sha256_(token);
  const record = registry[tokenHash];
  if (!record) return { error: "TOKEN_INVALID", message: "This device is not enrolled." };
  if (record.active !== true) return { error: "TOKEN_REVOKED", message: "This device authorization has been revoked." };
  record.lastSeenAt = new Date().toISOString();
  return { tokenHash: tokenHash, record: record };
}

function userFolder_(root, userHash) {
  const name = "u-" + userHash;
  const folders = root.getFoldersByName(name);
  return folders.hasNext() ? folders.next() : root.createFolder(name);
}

function validateEnvelope_(value) {
  if (!value || value.format !== "rumin-central-memory-encrypted" || value.version !== 1) return false;
  if (typeof value.iv !== "string" || typeof value.ciphertext !== "string" || !value.wrappedKey) return false;
  const wrapped = value.wrappedKey;
  if (wrapped.kdf !== "PBKDF2WithHmacSHA256" || !Number.isInteger(wrapped.iterations) ||
      wrapped.iterations < 100000 || wrapped.iterations > 1000000) return false;
  function decode_(text) {
    return typeof text === "string" && /^[A-Za-z0-9+/]+={0,2}$/.test(text)
      ? Utilities.base64Decode(text) : [];
  }
  const iv = decode_(value.iv);
  const ciphertext = decode_(value.ciphertext);
  const salt = decode_(wrapped.salt);
  const wrapIv = decode_(wrapped.iv);
  const wrappedKey = decode_(wrapped.ciphertext);
  return iv.length === 12 && ciphertext.length >= 16 && ciphertext.length <= MAX_CIPHERTEXT_BYTES &&
    salt.length === 16 && wrapIv.length === 12 && wrappedKey.length === 48;
}

function memory_(body) {
  return withRegistryLock_(function (root) {
    const registry = readRegistry_(root);
    const auth = requireDevice_(body, root, registry);
    if (auth.error) return json_({ ok: false, code: auth.error, message: auth.message });
    registry[auth.tokenHash].lastSeenAt = auth.record.lastSeenAt;
    writeRegistry_(root, registry);

    const folder = userFolder_(root, auth.record.userSubHash);
    if (body.operation === "upload") {
      const envelope = body.envelope;
      if (!validateEnvelope_(envelope)) {
        return json_({ ok: false, code: "ENVELOPE_INVALID", message: "Only a valid client-encrypted Rumin memory envelope is accepted." });
      }
      const content = JSON.stringify(envelope);
      const bytes = Utilities.newBlob(content, "application/json").getBytes().length;
      if (bytes > MAX_ENVELOPE_BYTES) {
        return json_({ ok: false, code: "MEMORY_TOO_LARGE", message: "Encrypted memory exceeds the 10 MB limit." });
      }
      // Keep one encrypted snapshot per installation. A device upload must never
      // overwrite another device's newer or unique memory.
      const fileName = MEMORY_FILE_PREFIX + sha256_(auth.record.deviceId) + ".json.enc";
      const files = folder.getFilesByName(fileName);
      const file = files.hasNext()
        ? files.next()
        : folder.createFile(fileName, content, MimeType.PLAIN_TEXT);
      file.setContent(content);
      return json_({ ok: true, modifiedTime: file.getLastUpdated().toISOString(), bytes: bytes, deviceSnapshot: true });
    }

    if (body.operation === "download") {
      const snapshots = [];
      const legacyFiles = folder.getFilesByName(MEMORY_FILE_NAME);
      while (legacyFiles.hasNext()) {
        const file = legacyFiles.next();
        const content = file.getBlob().getDataAsString("UTF-8");
        if (Utilities.newBlob(content).getBytes().length > MAX_ENVELOPE_BYTES) continue;
        const envelope = JSON.parse(content);
        if (validateEnvelope_(envelope)) {
          snapshots.push({ envelope: envelope, modifiedTime: file.getLastUpdated().toISOString(), legacy: true });
        }
      }
      const allFiles = folder.getFiles();
      while (allFiles.hasNext()) {
        const file = allFiles.next();
        if (file.isTrashed() || file.getName().indexOf(MEMORY_FILE_PREFIX) !== 0) continue;
        const content = file.getBlob().getDataAsString("UTF-8");
        if (Utilities.newBlob(content).getBytes().length > MAX_ENVELOPE_BYTES) continue;
        const envelope = JSON.parse(content);
        if (validateEnvelope_(envelope)) {
          snapshots.push({ envelope: envelope, modifiedTime: file.getLastUpdated().toISOString(), legacy: false });
        }
      }
      snapshots.sort(function (a, b) {
        return new Date(b.modifiedTime).getTime() - new Date(a.modifiedTime).getTime();
      });
      const bounded = snapshots.slice(0, MAX_DEVICE_SNAPSHOTS);
      if (bounded.length === 0) {
        return json_({ ok: false, code: "MEMORY_NOT_FOUND", message: "No central memory backup exists for this account yet." });
      }
      // envelope remains for older clients; current clients merge every device snapshot.
      return json_({
        ok: true,
        modifiedTime: bounded[0].modifiedTime,
        envelope: bounded[0].envelope,
        envelopes: bounded.map(function (item) { return item.envelope; }),
        snapshotCount: bounded.length
      });
    }
    return json_({ ok: false, code: "OPERATION_INVALID", message: "Memory operation must be upload or download." });
  });
}

function revoke_(body) {
  return withRegistryLock_(function (root) {
    const registry = readRegistry_(root);
    const auth = requireDevice_(body, root, registry);
    if (auth.error) return json_({ ok: false, code: auth.error, message: auth.message });
    registry[auth.tokenHash].active = false;
    registry[auth.tokenHash].revokedAt = new Date().toISOString();
    writeRegistry_(root, registry);
    return json_({ ok: true, revoked: true });
  });
}
