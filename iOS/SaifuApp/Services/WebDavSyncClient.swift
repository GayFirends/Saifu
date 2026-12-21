import Foundation
import Security
import SaifuCore

enum WebDavSyncError: LocalizedError {
    case incompleteConfig
    case invalidUrl(String)
    case httpError(Int, String)
    case networkError(String)
    case emptyResponse

    var errorDescription: String? {
        switch self {
        case .incompleteConfig:
            return "请先完整填写 WebDAV 服务器地址、用户名和密码"
        case .invalidUrl(let raw):
            return "无效的 WebDAV 地址：\(raw)"
        case .httpError(let code, let detail):
            switch code {
            case 401: return "认证失败 (401)：请检查用户名或应用专用密码"
            case 403: return "无权访问 (403)：请检查 WebDAV 目录权限"
            case 404: return "远端资源不存在 (404)：\(detail)"
            case 409: return "远端目录冲突 (409)：请检查远端目录路径"
            default: return "服务器返回错误 (\(code))：\(detail)"
            }
        case .networkError(let msg):
            return "网络连接失败：\(msg)"
        case .emptyResponse:
            return "云端备份文件内容为空"
        }
    }
}

/// Native URLSession WebDAV sync client 1:1 compatible with Android's WebDavSyncClient.
/// Syncs Schema v3 backup to `<serverUrl>/<remoteFolder>/saifu-backup-v3.json`.
enum WebDavSyncClient {
    static let backupFileName = "saifu-backup-v3.json"

    private static let session: URLSession = {
        let cfg = URLSessionConfiguration.ephemeral
        cfg.timeoutIntervalForRequest = 20
        cfg.timeoutIntervalForResource = 40
        return URLSession(configuration: cfg)
    }()

    static func testConnection(config: WebDavConfig) async throws -> String {
        guard config.isConfigured else { throw WebDavSyncError.incompleteConfig }
        let baseUrl = try normalizedBaseUrl(config.serverUrl)
        var req = makeRequest(url: baseUrl, method: "OPTIONS", config: config)
        let (_, code) = try await perform(req)
        if (200...399).contains(code) {
            return "连接成功 (HTTP \(code))"
        }
        // Fallback PROPFIND for WebDAV servers that disable OPTIONS
        if code == 405 {
            req = makeRequest(url: baseUrl, method: "PROPFIND", config: config)
            req.setValue("0", forHTTPHeaderField: "Depth")
            let (_, propCode) = try await perform(req)
            if (200...399).contains(propCode) {
                return "连接成功 (HTTP \(propCode))"
            }
            throw WebDavSyncError.httpError(propCode, "PROPFIND 测试失败")
        }
        throw WebDavSyncError.httpError(code, "连接测试失败")
    }

    static func uploadBackupJson(config: WebDavConfig, jsonContent: String) async throws -> String {
        guard config.isConfigured else { throw WebDavSyncError.incompleteConfig }
        let baseUrl = try normalizedBaseUrl(config.serverUrl)
        let folderSegments = normalizedFolderSegments(config.remoteFolder)

        // Ensure remote directory hierarchy exists via MKCOL
        if !folderSegments.isEmpty {
            var current = baseUrl
            for segment in folderSegments {
                current = current.appendingPathComponent(segment, isDirectory: true)
                let mkcol = makeRequest(url: current, method: "MKCOL", config: config)
                let (_, code) = try await perform(mkcol)
                let allowed = [200, 201, 204, 301, 302, 405]
                if !allowed.contains(code) {
                    throw WebDavSyncError.httpError(code, "创建远端目录 \(segment) 失败")
                }
            }
        }

        let fileUrl = buildFileUrl(baseUrl: baseUrl, folderSegments: folderSegments)
        var putReq = makeRequest(url: fileUrl, method: "PUT", config: config)
        putReq.setValue("application/json; charset=utf-8", forHTTPHeaderField: "Content-Type")
        putReq.httpBody = Data(jsonContent.utf8)

        let (_, code) = try await perform(putReq)
        guard (200...299).contains(code) else {
            throw WebDavSyncError.httpError(code, "上传备份文件失败")
        }
        return "已上传至 \(folderPathDisplay(folderSegments))/\(backupFileName)"
    }

    static func downloadBackupJson(config: WebDavConfig) async throws -> String {
        guard config.isConfigured else { throw WebDavSyncError.incompleteConfig }
        let baseUrl = try normalizedBaseUrl(config.serverUrl)
        let folderSegments = normalizedFolderSegments(config.remoteFolder)
        let fileUrl = buildFileUrl(baseUrl: baseUrl, folderSegments: folderSegments)

        let getReq = makeRequest(url: fileUrl, method: "GET", config: config)
        let (data, code) = try await perform(getReq)
        if code == 404 {
            throw WebDavSyncError.httpError(404, "云端尚未找到 \(backupFileName)")
        }
        guard (200...299).contains(code) else {
            throw WebDavSyncError.httpError(code, "下载云端备份失败")
        }
        guard !data.isEmpty, let json = String(data: data, encoding: .utf8) else {
            throw WebDavSyncError.emptyResponse
        }
        return json
    }

    // MARK: - Helpers

    private static func normalizedBaseUrl(_ raw: String) throws -> URL {
        var trimmed = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        while trimmed.hasSuffix("/") {
            trimmed.removeLast()
        }
        guard !trimmed.isEmpty,
              let url = URL(string: trimmed),
              let scheme = url.scheme?.lowercased(),
              scheme == "http" || scheme == "https",
              url.host != nil else {
            throw WebDavSyncError.invalidUrl(raw)
        }
        return url
    }

    private static func normalizedFolderSegments(_ folder: String) -> [String] {
        folder
            .trimmingCharacters(in: .whitespacesAndNewlines)
            .split(separator: "/")
            .map { String($0).trimmingCharacters(in: .whitespacesAndNewlines) }
            .filter { !$0.isEmpty }
    }

    private static func buildFileUrl(baseUrl: URL, folderSegments: [String]) -> URL {
        var url = baseUrl
        for seg in folderSegments {
            url = url.appendingPathComponent(seg, isDirectory: true)
        }
        return url.appendingPathComponent(backupFileName, isDirectory: false)
    }

    private static func folderPathDisplay(_ segments: [String]) -> String {
        segments.isEmpty ? "" : "/" + segments.joined(separator: "/")
    }

    private static func makeRequest(url: URL, method: String, config: WebDavConfig) -> URLRequest {
        var req = URLRequest(url: url)
        req.httpMethod = method
        let credentials = "\(config.username.trimmingCharacters(in: .whitespacesAndNewlines)):\(config.password)"
        let encoded = Data(credentials.utf8).base64EncodedString()
        req.setValue("Basic \(encoded)", forHTTPHeaderField: "Authorization")
        req.setValue("Saifu/3.0 (Apple)", forHTTPHeaderField: "User-Agent")
        return req
    }

    private static func perform(_ request: URLRequest) async throws -> (Data, Int) {
        do {
            let (data, response) = try await session.data(for: request)
            guard let http = response as? HTTPURLResponse else {
                throw WebDavSyncError.networkError("无效的 HTTP 响应")
            }
            return (data, http.statusCode)
        } catch let err as WebDavSyncError {
            throw err
        } catch {
            throw WebDavSyncError.networkError(error.localizedDescription)
        }
    }
}

/// Persists WebDAV connection metadata in UserDefaults and password securely in Apple Keychain.
enum WebDavConfigStore {
    private static let serverUrlKey = "saifu_webdav_server_url"
    private static let usernameKey = "saifu_webdav_username"
    private static let remoteFolderKey = "saifu_webdav_remote_folder"
    private static let lastSyncKey = "saifu_webdav_last_sync_ms"
    private static let autoSyncKey = "saifu_webdav_auto_sync"
    private static let fallbackPasswordKey = "saifu_webdav_password_fallback"

    private static let keychainService = "com.saifu.ios.webdav"
    private static let keychainAccount = "webdav_password"

    static func loadConfig() -> WebDavConfig {
        let defaults = UserDefaults.standard
        let serverUrl = defaults.string(forKey: serverUrlKey) ?? ""
        let username = defaults.string(forKey: usernameKey) ?? ""
        let remoteFolder = defaults.string(forKey: remoteFolderKey) ?? "/Saifu"
        let lastSync = defaults.object(forKey: lastSyncKey) as? Int64
        let password = readPasswordFromKeychain() ?? defaults.string(forKey: fallbackPasswordKey) ?? ""
        return WebDavConfig(
            serverUrl: serverUrl,
            username: username,
            password: password,
            remoteFolder: remoteFolder,
            lastSyncEpochMs: lastSync
        )
    }

    static func saveConfig(_ config: WebDavConfig) {
        let defaults = UserDefaults.standard
        defaults.set(config.serverUrl.trimmingCharacters(in: .whitespacesAndNewlines), forKey: serverUrlKey)
        defaults.set(config.username.trimmingCharacters(in: .whitespacesAndNewlines), forKey: usernameKey)
        let folder = config.remoteFolder.trimmingCharacters(in: .whitespacesAndNewlines)
        defaults.set(folder.isEmpty ? "/Saifu" : folder, forKey: remoteFolderKey)
        if let ts = config.lastSyncEpochMs {
            defaults.set(ts, forKey: lastSyncKey)
        } else {
            defaults.removeObject(forKey: lastSyncKey)
        }
        if savePasswordToKeychain(config.password) {
            defaults.removeObject(forKey: fallbackPasswordKey)
        } else {
            // Unsigned local build fallback when Keychain entitlement is unavailable
            defaults.set(config.password, forKey: fallbackPasswordKey)
        }
    }

    static func loadAutoSyncEnabled() -> Bool {
        UserDefaults.standard.bool(forKey: autoSyncKey)
    }

    static func saveAutoSyncEnabled(_ enabled: Bool) {
        UserDefaults.standard.set(enabled, forKey: autoSyncKey)
    }

    static func clearAll() {
        let defaults = UserDefaults.standard
        defaults.removeObject(forKey: serverUrlKey)
        defaults.removeObject(forKey: usernameKey)
        defaults.removeObject(forKey: remoteFolderKey)
        defaults.removeObject(forKey: lastSyncKey)
        defaults.removeObject(forKey: autoSyncKey)
        defaults.removeObject(forKey: fallbackPasswordKey)
        deletePasswordFromKeychain()
    }

    // MARK: - Keychain Helpers

    private static func savePasswordToKeychain(_ password: String) -> Bool {
        deletePasswordFromKeychain()
        guard !password.isEmpty else { return true }
        let query: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: keychainService,
            kSecAttrAccount as String: keychainAccount,
            kSecValueData as String: Data(password.utf8),
            kSecAttrAccessible as String: kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly
        ]
        let status = SecItemAdd(query as CFDictionary, nil)
        return status == errSecSuccess
    }

    private static func readPasswordFromKeychain() -> String? {
        let query: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: keychainService,
            kSecAttrAccount as String: keychainAccount,
            kSecReturnData as String: true,
            kSecMatchLimit as String: kSecMatchLimitOne
        ]
        var result: AnyObject?
        let status = SecItemCopyMatching(query as CFDictionary, &result)
        guard status == errSecSuccess, let data = result as? Data else { return nil }
        return String(data: data, encoding: .utf8)
    }

    private static func deletePasswordFromKeychain() {
        let query: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: keychainService,
            kSecAttrAccount as String: keychainAccount
        ]
        SecItemDelete(query as CFDictionary)
    }
}
