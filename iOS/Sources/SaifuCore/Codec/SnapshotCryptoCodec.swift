import Foundation
import CryptoKit
import CommonCrypto

public enum SnapshotCryptoError: Error, LocalizedError {
    case emptyPassphrase
    case invalidParameters(String)
    case unsupportedFormat(String)
    case keyDerivationFailed
    case decryptionFailed
    case invalidUtf8

    public var errorDescription: String? {
        switch self {
        case .emptyPassphrase:
            return "请输入端到端加密口令"
        case .invalidParameters(let msg):
            return msg
        case .unsupportedFormat(let fmt):
            return "不支持的加密备份格式：\(fmt)"
        case .keyDerivationFailed:
            return "密钥派生失败（PBKDF2-HMAC-SHA256）"
        case .decryptionFailed:
            return "解密失败：加密口令不正确或数据已被篡改"
        case .invalidUtf8:
            return "解密后的内容不是有效的 UTF-8 文本"
        }
    }
}

/// Cross-platform End-to-End Encryption (E2EE) codec matching Android `SnapshotCryptoCodec` byte-for-byte.
/// PBKDF2-HMAC-SHA256 (120,000 iterations, 16-byte salt, 256-bit key) + AES-256-GCM (12-byte nonce, 16-byte tag).
public enum SnapshotCryptoCodec {
    private static let saltLength = 16
    private static let nonceLength = 12
    private static let tagLength = 16
    private static let keyLength = 32

    public static func isEncryptedEnvelope(_ rawPayload: String) -> Bool {
        let trimmed = rawPayload.trimmingCharacters(in: .whitespacesAndNewlines)
        guard trimmed.hasPrefix("{"), let data = trimmed.data(using: .utf8) else { return false }
        guard let env = try? JSONDecoder().decode(EncryptedBackupEnvelope.self, from: data) else {
            return false
        }
        return env.format == EncryptedBackupEnvelope.formatV1
            && !env.ciphertextBase64.isEmpty
            && !env.tagBase64.isEmpty
    }

    public static func isEncryptedBinary(_ payload: Data) -> Bool {
        guard payload.first == UInt8(ascii: "{"),
              let text = String(data: payload, encoding: .utf8) else {
            return false
        }
        return isEncryptedEnvelope(text)
    }

    public static func encryptBytes(
        _ plaintext: Data,
        passphrase: String,
        schemaVersion: Int = BackupSnapshot.currentSchemaVersion,
        nowEpochMs: Int64 = Int64(Date().timeIntervalSince1970 * 1000)
    ) throws -> Data {
        let salt = randomBytes(count: saltLength)
        let nonce = randomBytes(count: nonceLength)
        let envelope = try encryptBytesDeterministic(
            plaintext: plaintext,
            passphrase: passphrase,
            salt: salt,
            nonce: nonce,
            iterations: EncryptedBackupEnvelope.defaultIterations,
            schemaVersion: schemaVersion,
            nowEpochMs: nowEpochMs
        )
        let encoder = JSONEncoder()
        encoder.outputFormatting = [.prettyPrinted, .sortedKeys, .withoutEscapingSlashes]
        return try encoder.encode(envelope)
    }

    public static func decryptBytes(
        _ envelopeData: Data,
        passphrase: String
    ) throws -> Data {
        guard !passphrase.isEmpty else {
            throw SnapshotCryptoError.emptyPassphrase
        }
        let envelope = try JSONDecoder().decode(EncryptedBackupEnvelope.self, from: envelopeData)
        guard envelope.format == EncryptedBackupEnvelope.formatV1 else {
            throw SnapshotCryptoError.unsupportedFormat(envelope.format)
        }
        guard envelope.kdf == EncryptedBackupEnvelope.kdfPbkdf2Sha256 else {
            throw SnapshotCryptoError.unsupportedFormat(envelope.kdf)
        }
        guard envelope.cipher == EncryptedBackupEnvelope.cipherAes256Gcm else {
            throw SnapshotCryptoError.unsupportedFormat(envelope.cipher)
        }
        guard (10_000...2_000_000).contains(envelope.iterations) else {
            throw SnapshotCryptoError.invalidParameters("无效的 PBKDF2 迭代次数：\(envelope.iterations)")
        }

        guard let salt = Data(base64Encoded: envelope.saltBase64),
              let nonceData = Data(base64Encoded: envelope.nonceBase64),
              let ciphertext = Data(base64Encoded: envelope.ciphertextBase64),
              let tag = Data(base64Encoded: envelope.tagBase64),
              salt.count == saltLength,
              nonceData.count == nonceLength,
              tag.count == tagLength else {
            throw SnapshotCryptoError.invalidParameters("加密备份字段解码失败或长度无效")
        }

        let keyData = try deriveKey(passphrase: passphrase, salt: salt, iterations: envelope.iterations)
        let key = SymmetricKey(data: keyData)
        do {
            let nonce = try AES.GCM.Nonce(data: nonceData)
            let sealedBox = try AES.GCM.SealedBox(nonce: nonce, ciphertext: ciphertext, tag: tag)
            return try AES.GCM.open(sealedBox, using: key)
        } catch let e as SnapshotCryptoError {
            throw e
        } catch {
            throw SnapshotCryptoError.decryptionFailed
        }
    }

    public static func encryptJson(
        _ plaintextJson: String,
        passphrase: String,
        schemaVersion: Int = BackupSnapshot.currentSchemaVersion,
        nowEpochMs: Int64 = Int64(Date().timeIntervalSince1970 * 1000)
    ) throws -> String {
        guard let plainData = plaintextJson.data(using: .utf8) else {
            throw SnapshotCryptoError.invalidUtf8
        }
        let encoded = try encryptBytes(
            plainData,
            passphrase: passphrase,
            schemaVersion: schemaVersion,
            nowEpochMs: nowEpochMs
        )
        guard let str = String(data: encoded, encoding: .utf8) else {
            throw SnapshotCryptoError.invalidUtf8
        }
        return str
    }

    public static func encryptSnapshot(
        _ snapshot: BackupSnapshot,
        passphrase: String,
        nowEpochMs: Int64 = Int64(Date().timeIntervalSince1970 * 1000)
    ) throws -> String {
        let raw = try JsonBackupCodec.encode(snapshot)
        return try encryptJson(
            raw,
            passphrase: passphrase,
            schemaVersion: snapshot.schemaVersion,
            nowEpochMs: nowEpochMs
        )
    }

    public static func decryptJson(
        _ envelopeJson: String,
        passphrase: String
    ) throws -> String {
        guard !passphrase.isEmpty else {
            throw SnapshotCryptoError.emptyPassphrase
        }
        guard let data = envelopeJson.data(using: .utf8) else {
            throw SnapshotCryptoError.invalidUtf8
        }
        let decrypted = try decryptBytes(data, passphrase: passphrase)
        guard let text = String(data: decrypted, encoding: .utf8) else {
            throw SnapshotCryptoError.invalidUtf8
        }
        return text
    }

    public static func decryptSnapshot(
        _ rawPayload: String,
        passphrase: String?
    ) throws -> BackupSnapshot {
        if isEncryptedEnvelope(rawPayload) {
            guard let secret = passphrase, !secret.isEmpty else {
                throw SnapshotCryptoError.emptyPassphrase
            }
            let decrypted = try decryptJson(rawPayload, passphrase: secret)
            return try JsonBackupCodec.decode(decrypted)
        } else {
            return try JsonBackupCodec.decode(rawPayload)
        }
    }

    public static func encryptBytesDeterministic(
        plaintext: Data,
        passphrase: String,
        salt: Data,
        nonce: Data,
        iterations: Int = EncryptedBackupEnvelope.defaultIterations,
        schemaVersion: Int = BackupSnapshot.currentSchemaVersion,
        nowEpochMs: Int64 = 0
    ) throws -> EncryptedBackupEnvelope {
        guard !passphrase.isEmpty else {
            throw SnapshotCryptoError.emptyPassphrase
        }
        guard (10_000...2_000_000).contains(iterations) else {
            throw SnapshotCryptoError.invalidParameters("无效的 PBKDF2 迭代次数：\(iterations)")
        }
        guard salt.count == saltLength else {
            throw SnapshotCryptoError.invalidParameters("Salt 必须为 \(saltLength) 字节")
        }
        guard nonce.count == nonceLength else {
            throw SnapshotCryptoError.invalidParameters("Nonce 必须为 \(nonceLength) 字节")
        }

        let keyData = try deriveKey(passphrase: passphrase, salt: salt, iterations: iterations)
        let key = SymmetricKey(data: keyData)
        let gcmNonce = try AES.GCM.Nonce(data: nonce)
        let sealed = try AES.GCM.seal(plaintext, using: key, nonce: gcmNonce)

        return EncryptedBackupEnvelope(
            format: EncryptedBackupEnvelope.formatV1,
            kdf: EncryptedBackupEnvelope.kdfPbkdf2Sha256,
            iterations: iterations,
            cipher: EncryptedBackupEnvelope.cipherAes256Gcm,
            saltBase64: salt.base64EncodedString(),
            nonceBase64: nonce.base64EncodedString(),
            ciphertextBase64: sealed.ciphertext.base64EncodedString(),
            tagBase64: sealed.tag.base64EncodedString(),
            schemaVersion: schemaVersion,
            encryptedAtEpochMs: nowEpochMs
        )
    }

    private static func deriveKey(passphrase: String, salt: Data, iterations: Int) throws -> Data {
        let passwordData = Data(passphrase.utf8)
        var derivedKey = Data(count: keyLength)
        let status = derivedKey.withUnsafeMutableBytes { derivedPtr in
            salt.withUnsafeBytes { saltPtr in
                passwordData.withUnsafeBytes { passPtr in
                    CCKeyDerivationPBKDF(
                        CCPBKDFAlgorithm(kCCPBKDF2),
                        passPtr.baseAddress?.assumingMemoryBound(to: Int8.self),
                        passwordData.count,
                        saltPtr.baseAddress?.assumingMemoryBound(to: UInt8.self),
                        salt.count,
                        CCPseudoRandomAlgorithm(kCCPRFHmacAlgSHA256),
                        UInt32(iterations),
                        derivedPtr.baseAddress?.assumingMemoryBound(to: UInt8.self),
                        keyLength
                    )
                }
            }
        }
        guard status == kCCSuccess else {
            throw SnapshotCryptoError.keyDerivationFailed
        }
        return derivedKey
    }

    private static func randomBytes(count: Int) -> Data {
        var bytes = [UInt8](repeating: 0, count: count)
        var rng = SystemRandomNumberGenerator()
        for i in 0..<count {
            bytes[i] = UInt8.random(in: 0...255, using: &rng)
        }
        return Data(bytes)
    }
}
