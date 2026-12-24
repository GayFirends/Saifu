import Foundation
import CryptoKit
import CommonCrypto

public enum PinSecurityHelper {
    public static let minPinLength = 4
    public static let maxPinLength = 6

    private static let pbkdf2Prefix = "pbkdf2_sha256"
    private static let defaultIterations = 120_000
    private static let saltLength = 16
    private static let keyLength = 32

    public static func isValidPinFormat(_ pin: String) -> Bool {
        pin.count >= minPinLength &&
        pin.count <= maxPinLength &&
        pin.allSatisfy { $0.isASCII && $0.isNumber }
    }

    public static func hashPin(_ pin: String) -> String? {
        guard isValidPinFormat(pin) else { return nil }
        var saltBytes = [UInt8](repeating: 0, count: saltLength)
        var rng = SystemRandomNumberGenerator()
        for i in 0..<saltBytes.count {
            saltBytes[i] = UInt8.random(in: 0...255, using: &rng)
        }
        let saltData = Data(saltBytes)
        guard let derived = pbkdf2Sha256(pin: pin, salt: saltData, iterations: defaultIterations) else {
            return nil
        }
        let saltHex = saltBytes.map { String(format: "%02x", $0) }.joined()
        let digestHex = derived.map { String(format: "%02x", $0) }.joined()
        return "\(pbkdf2Prefix):\(defaultIterations):\(saltHex):\(digestHex)"
    }

    public static func needsRehash(_ storedHash: String?) -> Bool {
        guard let storedHash, !storedHash.isEmpty else { return false }
        let parts = storedHash.split(separator: ":", omittingEmptySubsequences: false)
        guard parts.count == 4,
              String(parts[0]) == pbkdf2Prefix,
              let iterations = Int(parts[1]) else {
            return true
        }
        return iterations < defaultIterations
    }

    public static func verifyPin(_ pin: String, storedHash: String?) -> Bool {
        guard let storedHash, !storedHash.isEmpty, isValidPinFormat(pin) else {
            return false
        }
        let parts = storedHash.split(separator: ":", omittingEmptySubsequences: false)
        if parts.count == 4, String(parts[0]) == pbkdf2Prefix {
            guard let iterations = Int(parts[1]),
                  (10_000...2_000_000).contains(iterations),
                  let saltData = hexToData(String(parts[2])),
                  saltData.count == saltLength else {
                return false
            }
            let expectedDigest = String(parts[3]).lowercased()
            guard let derived = pbkdf2Sha256(pin: pin, salt: saltData, iterations: iterations) else {
                return false
            }
            let actualDigest = derived.map { String(format: "%02x", $0) }.joined()
            return constantTimeEquals(actualDigest, expectedDigest)
        }
        // Backward compatibility for legacy v1 "<saltHex>:<sha256Hex>" hashes
        guard parts.count == 2 else { return false }
        let saltHex = String(parts[0])
        let expectedDigest = String(parts[1]).lowercased()
        let actualDigest = sha256Hex("\(saltHex):\(pin)")
        return constantTimeEquals(actualDigest, expectedDigest)
    }

    private static func pbkdf2Sha256(pin: String, salt: Data, iterations: Int) -> Data? {
        let passwordData = Data(pin.utf8)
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
        return status == kCCSuccess ? derivedKey : nil
    }

    private static func hexToData(_ hex: String) -> Data? {
        guard hex.count % 2 == 0 else { return nil }
        var data = Data(capacity: hex.count / 2)
        var idx = hex.startIndex
        while idx < hex.endIndex {
            let next = hex.index(idx, offsetBy: 2)
            guard let byte = UInt8(hex[idx..<next], radix: 16) else { return nil }
            data.append(byte)
            idx = next
        }
        return data
    }

    private static func sha256Hex(_ input: String) -> String {
        let digest = SHA256.hash(data: Data(input.utf8))
        return digest.map { String(format: "%02x", $0) }.joined()
    }

    private static func constantTimeEquals(_ a: String, _ b: String) -> Bool {
        let aBytes = Array(a.utf8)
        let bBytes = Array(b.utf8)
        guard aBytes.count == bBytes.count else { return false }
        var diff: UInt8 = 0
        for i in 0..<aBytes.count {
            diff |= aBytes[i] ^ bBytes[i]
        }
        return diff == 0
    }
}
