import Foundation
import LocalAuthentication
import Observation
import SaifuCore

@Observable
final class AppLockController {
    private let pinHashKey = "saifu_app_lock_pin_hash"
    private let biometricKey = "saifu_app_lock_biometric"
    private let backgroundTimeoutSeconds: TimeInterval = 10

    private(set) var isLocked: Bool = false
    private(set) var isLockEnabled: Bool = false
    var biometricEnabled: Bool {
        didSet { UserDefaults.standard.set(biometricEnabled, forKey: biometricKey) }
    }
    var lockErrorMessage: String?

    private var lastBackgroundDate: Date?

    init() {
        let savedHash = UserDefaults.standard.string(forKey: pinHashKey)
        self.isLockEnabled = !(savedHash?.isEmpty ?? true)
        self.biometricEnabled = UserDefaults.standard.bool(forKey: biometricKey)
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

    func enablePin(_ pin: String) -> Bool {
        guard let hashed = PinSecurityHelper.hashPin(pin) else { return false }
        UserDefaults.standard.set(hashed, forKey: pinHashKey)
        isLockEnabled = true
        isLocked = false
        lockErrorMessage = nil
        return true
    }

    func disableLock(currentPin: String) -> Bool {
        let stored = UserDefaults.standard.string(forKey: pinHashKey)
        guard PinSecurityHelper.verifyPin(currentPin, storedHash: stored) else {
            return false
        }
        UserDefaults.standard.removeObject(forKey: pinHashKey)
        isLockEnabled = false
        biometricEnabled = false
        isLocked = false
        lockErrorMessage = nil
        return true
    }

    func unlockWithPin(_ pin: String) -> Bool {
        let stored = UserDefaults.standard.string(forKey: pinHashKey)
        if PinSecurityHelper.verifyPin(pin, storedHash: stored) {
            isLocked = false
            lockErrorMessage = nil
            return true
        }
        lockErrorMessage = "PIN 码不正确，请重试"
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
}
