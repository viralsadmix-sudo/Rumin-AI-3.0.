import test from "node:test";
import assert from "node:assert/strict";
import { validateEnvelope } from "../memory-envelope.js";

const valid = {
  format: "rumin-central-memory-encrypted",
  version: 1,
  wrappedKey: {
    kdf: "PBKDF2WithHmacSHA256",
    iterations: 210000,
    salt: Buffer.alloc(16, 1).toString("base64"),
    iv: Buffer.alloc(12, 2).toString("base64"),
    ciphertext: Buffer.alloc(48, 3).toString("base64")
  },
  iv: Buffer.alloc(12, 4).toString("base64"),
  ciphertext: Buffer.alloc(64, 5).toString("base64")
};

test("accepts a structurally valid encrypted envelope", () => {
  assert.equal(validateEnvelope(valid), true);
});

test("rejects plaintext or unsupported envelope formats", () => {
  assert.equal(validateEnvelope({ format: "rumin-ai-backup", version: 1 }), false);
});

test("rejects malformed or short GCM ciphertext", () => {
  assert.equal(validateEnvelope({ ...valid, ciphertext: Buffer.alloc(4).toString("base64") }), false);
});

test("rejects weak or excessive PBKDF2 iteration counts", () => {
  assert.equal(validateEnvelope({ ...valid, wrappedKey: { ...valid.wrappedKey, iterations: 1 } }), false);
});

test("rejects wrong wrapped key size", () => {
  assert.equal(validateEnvelope({ ...valid, wrappedKey: { ...valid.wrappedKey, ciphertext: Buffer.alloc(32).toString("base64") } }), false);
});
