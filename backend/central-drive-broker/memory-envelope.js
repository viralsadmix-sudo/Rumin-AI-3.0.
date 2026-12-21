export function validateEnvelope(value) {
  if (!value || value.format !== "rumin-central-memory-encrypted" || value.version !== 1) return false;
  if (typeof value.iv !== "string" || typeof value.ciphertext !== "string" || !value.wrappedKey) return false;
  const wrapped = value.wrappedKey;
  if (wrapped.kdf !== "PBKDF2WithHmacSHA256" || !Number.isInteger(wrapped.iterations) ||
      wrapped.iterations < 100_000 || wrapped.iterations > 1_000_000) return false;
  const decode = (text) => {
    if (typeof text !== "string" || !/^[A-Za-z0-9+/]+={0,2}$/.test(text)) return Buffer.alloc(0);
    return Buffer.from(text, "base64");
  };
  const iv = decode(value.iv);
  const ciphertext = decode(value.ciphertext);
  const salt = decode(wrapped.salt);
  const wrapIv = decode(wrapped.iv);
  const wrappedKey = decode(wrapped.ciphertext);
  return iv.length === 12 && ciphertext.length >= 16 && ciphertext.length <= 10 * 1024 * 1024 &&
    salt.length === 16 && wrapIv.length === 12 && wrappedKey.length === 48;
}
