package com.example.domain

import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

data class EncryptedBackupEnvelope(
    val envelopeJson: String,
    val sha256Checksum: String,
    val sizeBytes: Long
)

/**
 * AES-256-GCM encrypted backup engine with PBKDF2WithHmacSHA256 key derivation and SHA-256 verification.
 * Encryption keys are derived exclusively from the Owner's passphrase and are NEVER stored in the backup file.
 */
object BackupCrypto {
    private const val PBKDF2_ITERATIONS = 100_000
    private const val KEY_LENGTH_BITS = 256
    private const val SALT_BYTES = 16
    private const val IV_BYTES = 12
    private const val GCM_TAG_BITS = 128

    fun sha256Hex(content: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(content)
        return digest.joinToString("") { "%02x".format(it) }
    }

    fun encryptJsonPayload(plainJson: String, passphrase: String): EncryptedBackupEnvelope {
        require(passphrase.length >= 8) { "Encryption passphrase must be at least 8 characters." }

        val random = SecureRandom()
        val salt = ByteArray(SALT_BYTES).also { random.nextBytes(it) }
        val iv = ByteArray(IV_BYTES).also { random.nextBytes(it) }

        val key = deriveKey(passphrase, salt)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))

        val plainBytes = plainJson.toByteArray(Charsets.UTF_8)
        val plainSha256 = sha256Hex(plainBytes)
        val cipherBytes = cipher.doFinal(plainBytes)

        val envelope = buildString {
            appendLine("{")
            appendLine("""  "format": "STOCKLINE_ENCRYPTED_BACKUP_V1",""")
            appendLine("""  "algorithm": "AES-256-GCM",""")
            appendLine("""  "kdf": "PBKDF2WithHmacSHA256",""")
            appendLine("""  "iterations": $PBKDF2_ITERATIONS,""")
            appendLine("""  "saltB64": "${base64Encode(salt)}",""")
            appendLine("""  "ivB64": "${base64Encode(iv)}",""")
            appendLine("""  "plaintextSha256": "$plainSha256",""")
            appendLine("""  "ciphertextB64": "${base64Encode(cipherBytes)}"""")
            append("}")
        }

        val envelopeBytes = envelope.toByteArray(Charsets.UTF_8)
        return EncryptedBackupEnvelope(
            envelopeJson = envelope,
            sha256Checksum = sha256Hex(envelopeBytes),
            sizeBytes = envelopeBytes.size.toLong()
        )
    }

    fun decryptJsonPayload(envelopeJson: String, passphrase: String): String {
        val format = extractJsonString(envelopeJson, "format")
        require(format == "STOCKLINE_ENCRYPTED_BACKUP_V1") {
            "Unrecognized backup file format."
        }
        val iterations = extractJsonInt(envelopeJson, "iterations") ?: PBKDF2_ITERATIONS
        val salt = base64Decode(extractJsonString(envelopeJson, "saltB64") ?: error("Missing saltB64"))
        val iv = base64Decode(extractJsonString(envelopeJson, "ivB64") ?: error("Missing ivB64"))
        val ciphertext = base64Decode(extractJsonString(envelopeJson, "ciphertextB64") ?: error("Missing ciphertextB64"))
        val expectedHash = extractJsonString(envelopeJson, "plaintextSha256") ?: error("Missing plaintextSha256")

        val key = deriveKey(passphrase, salt, iterations)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))

        val plainBytes = cipher.doFinal(ciphertext)
        val actualHash = sha256Hex(plainBytes)
        require(actualHash == expectedHash) {
            "Backup integrity check failed: SHA-256 checksum mismatch."
        }
        return String(plainBytes, Charsets.UTF_8)
    }

    private fun extractJsonString(json: String, key: String): String? {
        val regex = Regex(""""$key"\s*:\s*"([^"]*)"""")
        return regex.find(json)?.groupValues?.getOrNull(1)
    }

    private fun extractJsonInt(json: String, key: String): Int? {
        val regex = Regex(""""$key"\s*:\s*(\d+)""")
        return regex.find(json)?.groupValues?.getOrNull(1)?.toIntOrNull()
    }

    private fun deriveKey(
        passphrase: String,
        salt: ByteArray,
        iterations: Int = PBKDF2_ITERATIONS
    ): SecretKeySpec {
        val spec = PBEKeySpec(passphrase.toCharArray(), salt, iterations, KEY_LENGTH_BITS)
        val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        val keyBytes = factory.generateSecret(spec).encoded
        spec.clearPassword()
        return SecretKeySpec(keyBytes, "AES")
    }

    private const val B64_ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"

    internal fun base64Encode(input: ByteArray): String {
        val sb = StringBuilder(((input.size + 2) / 3) * 4)
        var i = 0
        while (i < input.size) {
            val b0 = input[i].toInt() and 0xFF
            val hasB1 = i + 1 < input.size
            val hasB2 = i + 2 < input.size
            val b1 = if (hasB1) input[i + 1].toInt() and 0xFF else 0
            val b2 = if (hasB2) input[i + 2].toInt() and 0xFF else 0

            sb.append(B64_ALPHABET[(b0 shr 2) and 0x3F])
            sb.append(B64_ALPHABET[((b0 and 0x03) shl 4) or ((b1 shr 4) and 0x0F)])
            sb.append(if (hasB1) B64_ALPHABET[((b1 and 0x0F) shl 2) or ((b2 shr 6) and 0x03)] else '=')
            sb.append(if (hasB2) B64_ALPHABET[b2 and 0x3F] else '=')
            i += 3
        }
        return sb.toString()
    }

    internal fun base64Decode(input: String): ByteArray {
        val cleaned = input.filter { !it.isWhitespace() }
        val out = ByteArrayOutputStream((cleaned.length * 3) / 4)
        var i = 0
        while (i + 3 < cleaned.length) {
            val c0 = decodeChar(cleaned[i])
            val c1 = decodeChar(cleaned[i + 1])
            val c2 = if (cleaned[i + 2] == '=') -1 else decodeChar(cleaned[i + 2])
            val c3 = if (cleaned[i + 3] == '=') -1 else decodeChar(cleaned[i + 3])
            out.write(((c0 shl 2) or (c1 shr 4)) and 0xFF)
            if (c2 >= 0) out.write((((c1 and 0x0F) shl 4) or (c2 shr 2)) and 0xFF)
            if (c3 >= 0) out.write((((c2 and 0x03) shl 6) or c3) and 0xFF)
            i += 4
        }
        return out.toByteArray()
    }

    private fun decodeChar(c: Char): Int {
        val idx = B64_ALPHABET.indexOf(c)
        require(idx >= 0) { "Invalid Base64 character in backup file." }
        return idx
    }
}
