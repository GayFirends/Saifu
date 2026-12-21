import Foundation
import CryptoKit

public enum PinSecurityHelper {
    public static let minPinLength = 4
    public static let maxPinLength = 6

    public static func isValidPinFormat(_ pin: String) -> Bool {
        pin.count >= minPinLength &&
        pin.count <= maxPinLength &&
        pin.allSatisfy { $0.isASCII && $0.isNumber }
    }

    public static func hashPin(_ pin: String) -> String? {
        guard isValidPinFormat(pin) else { return nil }
        var saltBytes = [UInt8](repeating: 0, count: 16)
        for i in 0..<saltBytes.count {
            saltBytes[i] = UInt8.random(in: 0...255)
        }
        let saltHex = saltBytes.map { String(format: "%02x", $0) }.joined()
        let digestHex = sha256Hex("\(saltHex):\(pin)")
        return "\(saltHex):\(digestHex)"
    }

    public static func verifyPin(_ pin: String, storedHash: String?) -> Bool {
        guard let storedHash, !storedHash.isEmpty, isValidPinFormat(pin) else {
            return false
        }
        let parts = storedHash.split(separator: ":", omittingEmptySubsequences: false)
        guard parts.count == 2 else { return false }
        let saltHex = String(parts[0])
        let expectedDigest = String(parts[1])
        let actualDigest = sha256Hex("\(saltHex):\(pin)")
        return constantTimeEquals(actualDigest, expectedDigest)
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
