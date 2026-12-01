import * as crypto from "node:crypto";

const PBKDF2_ITERATIONS = 60_000;
const KEY_LENGTH_BYTES = 32; // AES-256
const SALT_BYTES = 16;
const IV_BYTES = 12;
const AUTH_TAG_BYTES = 16;

export interface EncryptedBackupEnvelope {
  format: string;
  algorithm: string;
  kdf: string;
  iterations: number;
  sha256: string;
  saltBase64: string;
  ivBase64: string;
  ciphertextBase64: string;
}

export function sha256Hex(buffer: Buffer): string {
  return crypto.createHash("sha256").update(buffer).digest("hex");
}

/**
 * Encrypts UTF-8 JSON payload using AES-256-GCM + PBKDF2WithHmacSHA256 (60,000 iterations),
 * wire-compatible with Android's BackupCrypto.kt (GCM ciphertext || 16-byte auth tag).
 */
export function encryptBackupPayload(plainJson: string, passphrase: string): EncryptedBackupEnvelope {
  if (!passphrase || passphrase.length < 6) {
    throw new Error("Backup passphrase must be at least 6 characters.");
  }
  const plainBuf = Buffer.from(plainJson, "utf8");
  const checksum = sha256Hex(plainBuf);
  const salt = crypto.randomBytes(SALT_BYTES);
  const iv = crypto.randomBytes(IV_BYTES);
  const key = crypto.pbkdf2Sync(passphrase, salt, PBKDF2_ITERATIONS, KEY_LENGTH_BYTES, "sha256");

  const cipher = crypto.createCipheriv("aes-256-gcm", key, iv);
  const encrypted = Buffer.concat([cipher.update(plainBuf), cipher.final()]);
  const authTag = cipher.getAuthTag();
  const combined = Buffer.concat([encrypted, authTag]);

  return {
    format: "STOCKLINE_ENCRYPTED_BACKUP_V1",
    algorithm: "AES-256-GCM",
    kdf: "PBKDF2WithHmacSHA256",
    iterations: PBKDF2_ITERATIONS,
    sha256: checksum,
    saltBase64: salt.toString("base64"),
    ivBase64: iv.toString("base64"),
    ciphertextBase64: combined.toString("base64"),
  };
}

/**
 * Decrypts and SHA-256 verifies a StockLine encrypted backup envelope.
 */
export function decryptBackupPayload(envelopeJson: string, passphrase: string): string {
  if (!passphrase || passphrase.length < 6) {
    throw new Error("Passphrase must be at least 6 characters.");
  }
  const env = JSON.parse(envelopeJson) as Partial<EncryptedBackupEnvelope>;
  if (env.format !== "STOCKLINE_ENCRYPTED_BACKUP_V1") {
    throw new Error("Unsupported backup file format.");
  }
  const iterations = Number(env.iterations ?? PBKDF2_ITERATIONS);
  const salt = Buffer.from(env.saltBase64 ?? "", "base64");
  const iv = Buffer.from(env.ivBase64 ?? "", "base64");
  const combined = Buffer.from(env.ciphertextBase64 ?? "", "base64");
  if (combined.length <= AUTH_TAG_BYTES) {
    throw new Error("Corrupted ciphertext.");
  }
  const ciphertext = combined.subarray(0, combined.length - AUTH_TAG_BYTES);
  const authTag = combined.subarray(combined.length - AUTH_TAG_BYTES);

  const key = crypto.pbkdf2Sync(passphrase, salt, iterations, KEY_LENGTH_BYTES, "sha256");
  const decipher = crypto.createDecipheriv("aes-256-gcm", key, iv);
  decipher.setAuthTag(authTag);
  const decrypted = Buffer.concat([decipher.update(ciphertext), decipher.final()]);
  const computed = sha256Hex(decrypted);
  if (computed.toLowerCase() !== String(env.sha256 ?? "").toLowerCase()) {
    throw new Error("Backup integrity check failed: SHA-256 checksum mismatch.");
  }
  return decrypted.toString("utf8");
}
