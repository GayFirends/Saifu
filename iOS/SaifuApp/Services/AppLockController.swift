import Foundation
import LocalAuthentication
import Observation
import Security
import SaifuCore

@Observable
final class AppLockController {
    private let legacyPinHashKey = "saifu_app_lock_pin_hash"
    private let biometricKey = "saifu_app_lock_biometric"
    private let failedAttemptsKey = "saifu_app_lock_failed_attempts"
    private let lockoutUntilKey = "saifu_app_lock_lockout_until"
    private let keychainService = "com.saifu.ios.applock"
    private let keychainPinAccount = "app_lock_pin_hash"
    private let backgroundTimeoutSeconds: TimeInterval = 10

    private(set) var isLocked: Bool = false
    private(set) var isLockEnabled: Bool = false
    var biometricEnabled: Bool {
        didSet { UserDefaults.standard.set(biometricEnabled, forKey: biometricKey) }
    }
    var lockErrorMessage: String?

    private var lastBackgroundDate: Date?
    private var failedAttempts: Int = 0
    private var lockoutUntil: Date?

    init() {
        let defaults = UserDefaults.standard
        // Migrate any legacy UserDefaults PIN hash into Keychain and scrub UserDefaults
        if let legacyHash = defaults.string(forKey: legacyPinHashKey), !legacyHash.isEmpty {
            if Self.readPinFromKeychain(service: keychainService, account: keychainPinAccount) == nil {
                _ = Self.savePinToKeychain(legacyHash, service: keychainService, account: keychainPinAccount)
            }
            defaults.removeObject(forKey: legacyPinHashKey)
        }
        let savedHash = Self.readPinFromKeychain(service: keychainService, account: keychainPinAccount)
        self.isLockEnabled = !(savedHash?.isEmpty ?? true)
        self.biometricEnabled = defaults.bool(forKey: biometricKey)
        self.failedAttempts = defaults.integer(forKey: failedAttemptsKey)
        let savedLockoutTs = defaults.double(forKey: lockoutUntilKey)
        if savedLockoutTs > 0 {
            let until = Date(timeIntervalSince1970: savedLockoutTs)
            self.lockoutUntil = until > Date() ? until : nil
        }
        self.isLocked = self.isLockEnabled
    }

    var biometricLabel: String {
        let context = LAContext()
        _ = context.canEvaluatePolicy(.deviceOwnerAuthenticationWithBiometrics, error: nil)
        switch context.biometryType {
        case .faceID: return "面容 ID"
        case .touchID: return "触控 ID"
        case .opticID: return "视控 ID"
        default: return "生物识别"
        }
    }

    var isBiometricAvailable: Bool {
        let context = LAContext()
        var error: NSError?
        return context.canEvaluatePolicy(.deviceOwnerAuthenticationWithBiometrics, error: &error)
    }

    var remainingLockoutSeconds: Int {
        guard let until = lockoutUntil else { return 0 }
        let rem = Int(ceil(until.timeIntervalSinceNow))
        return max(rem, 0)
    }

    func enablePin(_ pin: String) -> Bool {
        guard let hashed = PinSecurityHelper.hashPin(pin) else { return false }
        guard Self.savePinToKeychain(hashed, service: keychainService, account: keychainPinAccount) else {
            return false
        }
        UserDefaults.standard.removeObject(forKey: legacyPinHashKey)
        resetLockoutState()
        isLockEnabled = true
        isLocked = false
        lockErrorMessage = nil
        return true
    }

    /// Pure verification helper (used when changing/disabling PIN) that does not mutate `lockErrorMessage`.
    func verifyCurrentPin(_ pin: String) -> Bool {
        if remainingLockoutSeconds > 0 {
            return false
        }
        let stored = Self.readPinFromKeychain(service: keychainService, account: keychainPinAccount)
        if PinSecurityHelper.verifyPin(pin, storedHash: stored) {
            upgradePinHashIfNeeded(pin, storedHash: stored)
            resetLockoutState()
            return true
        }
        recordFailedAttempt()
        return false
    }

    func disableLock(currentPin: String) -> Bool {
        guard verifyCurrentPin(currentPin) else {
            return false
        }
        Self.deletePinFromKeychain(service: keychainService, account: keychainPinAccount)
        UserDefaults.standard.removeObject(forKey: legacyPinHashKey)
        resetLockoutState()
        isLockEnabled = false
        biometricEnabled = false
        isLocked = false
        lockErrorMessage = nil
        return true
    }

    func unlockWithPin(_ pin: String) -> Bool {
        let rem = remainingLockoutSeconds
        if rem > 0 {
            lockErrorMessage = "尝试次数过多，请 \(rem) 秒后再试"
            return false
        }
        let stored = Self.readPinFromKeychain(service: keychainService, account: keychainPinAccount)
        if PinSecurityHelper.verifyPin(pin, storedHash: stored) {
            upgradePinHashIfNeeded(pin, storedHash: stored)
            resetLockoutState()
            isLocked = false
            lockErrorMessage = nil
            return true
        }
        recordFailedAttempt()
        let newRem = remainingLockoutSeconds
        if newRem > 0 {
            lockErrorMessage = "PIN 码错误次数过多，请 \(newRem) 秒后再试"
        } else {
            lockErrorMessage = "PIN 码不正确，请重试"
        }
        return false
    }

    func unlockWithBiometrics() {
        guard isLockEnabled, biometricEnabled else { return }
        let context = LAContext()
        var error: NSError?
        guard context.canEvaluatePolicy(.deviceOwnerAuthenticationWithBiometrics, error: &error) else {
            return
        }
        context.evaluatePolicy(.deviceOwnerAuthenticationWithBiometrics, localizedReason: "解锁财簿以查看个人账单") { [weak self] success, _ in
            DispatchQueue.main.async {
                if success {
                    self?.resetLockoutState()
                    self?.isLocked = false
                    self?.lockErrorMessage = nil
                }
            }
        }
    }

    func handleBackgroundTransition() {
        guard isLockEnabled else { return }
        lastBackgroundDate = Date()
    }

    func handleForegroundTransition() {
        guard isLockEnabled, let bg = lastBackgroundDate else { return }
        if Date().timeIntervalSince(bg) >= backgroundTimeoutSeconds {
            isLocked = true
        }
        lastBackgroundDate = nil
    }

    // MARK: - Lockout & Migration Helpers

    private func upgradePinHashIfNeeded(_ pin: String, storedHash: String?) {
        guard PinSecurityHelper.needsRehash(storedHash),
              let upgraded = PinSecurityHelper.hashPin(pin) else {
            return
        }
        _ = Self.savePinToKeychain(upgraded, service: keychainService, account: keychainPinAccount)
    }

    private func recordFailedAttempt() {
        failedAttempts += 1
        let defaults = UserDefaults.standard
        defaults.set(failedAttempts, forKey: failedAttemptsKey)
        if failedAttempts >= 5 && failedAttempts % 5 == 0 {
            let lockoutSeconds: TimeInterval
            if failedAttempts >= 15 {
                lockoutSeconds = 300
            } else if failedAttempts >= 10 {
                lockoutSeconds = 120
            } else {
                lockoutSeconds = 30
            }
            let until = Date().addingTimeInterval(lockoutSeconds)
            lockoutUntil = until
            defaults.set(until.timeIntervalSince1970, forKey: lockoutUntilKey)
        }
    }

    private func resetLockoutState() {
        failedAttempts = 0
        lockoutUntil = nil
        let defaults = UserDefaults.standard
        defaults.removeObject(forKey: failedAttemptsKey)
        defaults.removeObject(forKey: lockoutUntilKey)
    }

    // MARK: - Keychain Helpers

    private static func savePinToKeychain(_ hash: String, service: String, account: String) -> Bool {
        deletePinFromKeychain(service: service, account: account)
        let query: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: service,
            kSecAttrAccount as String: account,
            kSecValueData as String: Data(hash.utf8),
            kSecAttrAccessible as String: kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly
        ]
        return SecItemAdd(query as CFDictionary, nil) == errSecSuccess
    }

    private static func readPinFromKeychain(service: String, account: String) -> String? {
        let query: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: service,
            kSecAttrAccount as String: account,
            kSecReturnData as String: true,
            kSecMatchLimit as String: kSecMatchLimitOne
        ]
        var result: AnyObject?
        let status = SecItemCopyMatching(query as CFDictionary, &result)
        guard status == errSecSuccess, let data = result as? Data else { return nil }
        return String(data: data, encoding: .utf8)
    }

    private static func deletePinFromKeychain(service: String, account: String) {
        let query: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: service,
            kSecAttrAccount as String: account
        ]
        SecItemDelete(query as CFDictionary)
    }
}
