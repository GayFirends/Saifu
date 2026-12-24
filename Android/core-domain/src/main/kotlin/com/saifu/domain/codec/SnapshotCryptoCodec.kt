package com.saifu.domain.codec

import com.saifu.domain.model.BackupSnapshot
import com.saifu.domain.model.EncryptedBackupEnvelope
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Cross-platform End-to-End Encryption (E2EE) codec for Saifu snapshots and backups.
 * Algorithm: PBKDF2-HMAC-SHA256 (120,000 iterations, 16-byte salt, 256-bit key) + AES-256-GCM (12-byte nonce, 16-byte auth tag).
 * Wire format (`EncryptedBackupEnvelope` JSON) is 100% byte-for-byte interoperable between Android JVM and Apple CryptoKit/CommonCrypto.
 */
object SnapshotCryptoCodec {

    private const val SALT_LENGTH_BYTES = 16
    private const val NONCE_LENGTH_BYTES = 12
    private const val TAG_LENGTH_BYTES = 16
    private const val KEY_LENGTH_BITS = 256

    private val random = SecureRandom()
    private val json = Json {
        prettyPrint = true
        encodeDefaults = true
        ignoreUnknownKeys = true
    }

    fun isEncryptedEnvelope(rawPayload: String): Boolean {
        val trimmed = rawPayload.trim()
        if (!trimmed.startsWith("{")) return false
        return runCatching {
            val env = json.decodeFromString<EncryptedBackupEnvelope>(trimmed)
            env.format == EncryptedBackupEnvelope.FORMAT_V1 &&
                env.ciphertextBase64.isNotBlank() &&
                env.tagBase64.isNotBlank()
        }.getOrDefault(false)
    }

    fun isEncryptedBinary(payload: ByteArray): Boolean {
        if (payload.isEmpty() || payload[0] != '{'.code.toByte()) return false
        val text = runCatching { String(payload, Charsets.UTF_8) }.getOrNull() ?: return false
        return isEncryptedEnvelope(text)
    }

    fun encryptBytes(
        plaintext: ByteArray,
        passphrase: String,
        schemaVersion: Int = BackupSnapshot.CURRENT_SCHEMA_VERSION,
        nowEpochMs: Long = System.currentTimeMillis()
    ): Result<ByteArray> = runCatching {
        val salt = ByteArray(SALT_LENGTH_BYTES).also { random.nextBytes(it) }
        val nonce = ByteArray(NONCE_LENGTH_BYTES).also { random.nextBytes(it) }
        val envelope = encryptBytesDeterministic(
            plaintext = plaintext,
            passphrase = passphrase,
            salt = salt,
            nonce = nonce,
            iterations = EncryptedBackupEnvelope.DEFAULT_ITERATIONS,
            schemaVersion = schemaVersion,
            nowEpochMs = nowEpochMs
        )
        json.encodeToString(envelope).toByteArray(Charsets.UTF_8)
    }

    fun decryptBytes(
        envelopeBytes: ByteArray,
        passphrase: String
    ): Result<ByteArray> = runCatching {
        decryptEnvelopeToBytes(String(envelopeBytes, Charsets.UTF_8), passphrase)
    }

    fun encryptJson(
        plaintextJson: String,
        passphrase: String,
        schemaVersion: Int = BackupSnapshot.CURRENT_SCHEMA_VERSION,
        nowEpochMs: Long = System.currentTimeMillis()
    ): Result<String> = runCatching {
        val bytes = encryptBytes(
            plaintext = plaintextJson.toByteArray(Charsets.UTF_8),
            passphrase = passphrase,
            schemaVersion = schemaVersion,
            nowEpochMs = nowEpochMs
        ).getOrThrow()
        String(bytes, Charsets.UTF_8)
    }

    fun encryptSnapshot(
        snapshot: BackupSnapshot,
        passphrase: String,
        nowEpochMs: Long = System.currentTimeMillis()
    ): Result<String> = runCatching {
        val raw = JsonBackupCodec.encode(snapshot)
        encryptJson(
            plaintextJson = raw,
            passphrase = passphrase,
            schemaVersion = snapshot.schemaVersion,
            nowEpochMs = nowEpochMs
        ).getOrThrow()
    }

    fun decryptJson(
        envelopeJson: String,
        passphrase: String
    ): Result<String> = runCatching {
        String(decryptEnvelopeToBytes(envelopeJson, passphrase), Charsets.UTF_8)
    }

    private fun decryptEnvelopeToBytes(
        envelopeJson: String,
        passphrase: String
    ): ByteArray {
        require(passphrase.isNotEmpty()) { "请输入端到端加密口令" }
        val envelope = json.decodeFromString<EncryptedBackupEnvelope>(envelopeJson)
        require(envelope.format == EncryptedBackupEnvelope.FORMAT_V1) {
            "不支持的加密备份格式：${envelope.format}"
        }
        require(envelope.kdf == EncryptedBackupEnvelope.KDF_PBKDF2_SHA256) {
            "不支持的密钥派生算法：${envelope.kdf}"
        }
        require(envelope.cipher == EncryptedBackupEnvelope.CIPHER_AES_256_GCM) {
            "不支持的加密算法：${envelope.cipher}"
        }
        require(envelope.iterations in 10_000..2_000_000) {
            "无效的 PBKDF2 迭代次数：${envelope.iterations}"
        }

        val salt = Base64.getDecoder().decode(envelope.saltBase64)
        val nonce = Base64.getDecoder().decode(envelope.nonceBase64)
        val ciphertext = Base64.getDecoder().decode(envelope.ciphertextBase64)
        val tag = Base64.getDecoder().decode(envelope.tagBase64)
        require(salt.size == SALT_LENGTH_BYTES) { "加密 Salt 长度无效" }
        require(nonce.size == NONCE_LENGTH_BYTES) { "加密 Nonce 长度无效" }
        require(tag.size == TAG_LENGTH_BYTES) { "加密认证标签长度无效" }

        val keyBytes = deriveKey(passphrase, salt, envelope.iterations)
        val combined = ByteArray(ciphertext.size + tag.size)
        System.arraycopy(ciphertext, 0, combined, 0, ciphertext.size)
        System.arraycopy(tag, 0, combined, ciphertext.size, tag.size)

        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        val spec = GCMParameterSpec(TAG_LENGTH_BYTES * 8, nonce)
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(keyBytes, "AES"), spec)
        return try {
            cipher.doFinal(combined)
        } catch (e: Exception) {
            throw IllegalArgumentException("解密失败：加密口令不正确或数据已被篡改", e)
        }
    }

    fun decryptSnapshot(
        rawPayload: String,
        passphrase: String?
    ): Result<BackupSnapshot> = runCatching {
        if (isEncryptedEnvelope(rawPayload)) {
            val secret = passphrase?.takeIf { it.isNotEmpty() }
                ?: error("该备份已启用端到端加密，请先输入加密口令")
            val decrypted = decryptJson(rawPayload, secret).getOrThrow()
            JsonBackupCodec.decode(decrypted).getOrThrow()
        } else {
            JsonBackupCodec.decode(rawPayload).getOrThrow()
        }
    }

    /**
     * Exposed for deterministic cross-platform interoperability tests (Android JVM <-> Apple CryptoKit).
     */
    fun encryptBytesDeterministic(
        plaintext: ByteArray,
        passphrase: String,
        salt: ByteArray,
        nonce: ByteArray,
        iterations: Int = EncryptedBackupEnvelope.DEFAULT_ITERATIONS,
        schemaVersion: Int = BackupSnapshot.CURRENT_SCHEMA_VERSION,
        nowEpochMs: Long = 0L
    ): EncryptedBackupEnvelope {
        require(passphrase.isNotEmpty()) { "加密口令不能为空" }
        require(iterations in 10_000..2_000_000) { "无效的 PBKDF2 迭代次数：$iterations" }
        require(salt.size == SALT_LENGTH_BYTES) { "Salt 必须为 $SALT_LENGTH_BYTES 字节" }
        require(nonce.size == NONCE_LENGTH_BYTES) { "Nonce 必须为 $NONCE_LENGTH_BYTES 字节" }

        val keyBytes = deriveKey(passphrase, salt, iterations)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        val spec = GCMParameterSpec(TAG_LENGTH_BYTES * 8, nonce)
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(keyBytes, "AES"), spec)
        val combined = cipher.doFinal(plaintext)
        val ctLen = combined.size - TAG_LENGTH_BYTES
        val ciphertext = combined.copyOfRange(0, ctLen)
        val tag = combined.copyOfRange(ctLen, combined.size)

        val encoder = Base64.getEncoder()
        return EncryptedBackupEnvelope(
            format = EncryptedBackupEnvelope.FORMAT_V1,
            kdf = EncryptedBackupEnvelope.KDF_PBKDF2_SHA256,
            iterations = iterations,
            cipher = EncryptedBackupEnvelope.CIPHER_AES_256_GCM,
            saltBase64 = encoder.encodeToString(salt),
            nonceBase64 = encoder.encodeToString(nonce),
            ciphertextBase64 = encoder.encodeToString(ciphertext),
            tagBase64 = encoder.encodeToString(tag),
            schemaVersion = schemaVersion,
            encryptedAtEpochMs = nowEpochMs
        )
    }

    private fun deriveKey(passphrase: String, salt: ByteArray, iterations: Int): ByteArray {
        val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        val spec = PBEKeySpec(passphrase.toCharArray(), salt, iterations, KEY_LENGTH_BITS)
        return try {
            factory.generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }
}
