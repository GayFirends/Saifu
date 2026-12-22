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

struct WebDavSyncReport: Sendable {
    let mergedSnapshot: BackupSnapshot
    let mergeSummary: SnapshotMergeSummary
    let uploadedAttachmentCount: Int
    let downloadedAttachmentCount: Int
    let remoteCreatedFresh: Bool

    var displayMessage: String {
        if remoteCreatedFresh {
            let attPart = uploadedAttachmentCount > 0 ? "，上传图片附件 \(uploadedAttachmentCount) 张" : ""
            return "云端尚无备份，已初始化上传（\(mergedSnapshot.transactions.count) 笔账单\(attPart)）"
        }
        var parts: [String] = []
        if mergeSummary.addedFromRemoteCount > 0 {
            parts.append("拉取新增 \(mergeSummary.addedFromRemoteCount) 条")
        }
        if mergeSummary.updatedFromRemoteCount > 0 {
            parts.append("合并更新 \(mergeSummary.updatedFromRemoteCount) 条")
        }
        if mergeSummary.deletedByTombstoneCount > 0 {
            parts.append("同步删除 \(mergeSummary.deletedByTombstoneCount) 条")
        }
        if mergeSummary.collisionReassignedCount > 0 {
            parts.append("重排冲突 ID \(mergeSummary.collisionReassignedCount) 笔")
        }
        if uploadedAttachmentCount > 0 {
            parts.append("上传图片 \(uploadedAttachmentCount) 张")
        }
        if downloadedAttachmentCount > 0 {
            parts.append("下载图片 \(downloadedAttachmentCount) 张")
        }
        if parts.isEmpty {
            return "双向增量同步完成，数据已是最新（共 \(mergedSnapshot.transactions.count) 笔账单）"
        }
        return "双向增量同步完成：" + parts.joined(separator: "，")
    }
}

/// Native URLSession WebDAV sync client 1:1 compatible with Android's WebDavSyncClient.
/// Syncs Schema v4 backup to `<serverUrl>/<remoteFolder>/saifu-backup-v4.json` (with v3 fallback)
/// and content-addressed attachments to `<serverUrl>/<remoteFolder>/attachments/<sha256>.jpg`.
enum WebDavSyncClient {
    static let backupFileName = "saifu-backup-v4.json"
    static let legacyBackupFileName = "saifu-backup-v3.json"
    static let attachmentsFolderName = "attachments"

    private static let session: URLSession = {
        let cfg = URLSessionConfiguration.ephemeral
        cfg.timeoutIntervalForRequest = 20
        cfg.timeoutIntervalForResource = 60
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

    /// Full Phase 4 bidirectional incremental merge sync + SHA-256 attachment sync.
    static func syncIncremental(
        config: WebDavConfig,
        localSnapshot: BackupSnapshot
    ) async throws -> WebDavSyncReport {
        guard config.isConfigured else { throw WebDavSyncError.incompleteConfig }
        let baseUrl = try normalizedBaseUrl(config.serverUrl)
        let folderSegments = normalizedFolderSegments(config.remoteFolder)
        try await ensureDirectories(baseUrl: baseUrl, segments: folderSegments, config: config)

        let preparedLocal = AttachmentStorage.prepareSnapshotWithAttachments(localSnapshot)
        let remoteJson = try await downloadRemoteJsonIfExists(
            baseUrl: baseUrl,
            folderSegments: folderSegments,
            config: config
        )

        if let remoteJson {
            let remoteSnapshot = try JsonBackupCodec.decode(remoteJson)
            let mergeResult = SnapshotMerger.merge(local: preparedLocal, remote: remoteSnapshot)
            var uploadedCount = 0
            var downloadedCount = 0

            if config.syncAttachments {
                let attSegments = folderSegments + [attachmentsFolderName]
                let hashesToUpload = mergeResult.summary.requiredUploadAttachmentHashes
                if !hashesToUpload.isEmpty {
                    try await ensureDirectories(baseUrl: baseUrl, segments: attSegments, config: config)
                    for hash in hashesToUpload {
                        guard let bytes = AttachmentStorage.readAttachmentData(hash: hash) else { continue }
                        if try await !attachmentExists(baseUrl: baseUrl, attSegments: attSegments, hash: hash, config: config) {
                            try await uploadAttachment(baseUrl: baseUrl, attSegments: attSegments, hash: hash, data: bytes, config: config)
                            uploadedCount += 1
                        }
                    }
                }
                let hashesToDownload = mergeResult.summary.requiredDownloadAttachmentHashes
                for hash in hashesToDownload {
                    if AttachmentStorage.hasLocalAttachment(hash: hash) { continue }
                    if let bytes = try await downloadAttachmentIfExists(baseUrl: baseUrl, attSegments: attSegments, hash: hash, config: config) {
                        if AttachmentStorage.saveDownloadedAttachment(hash: hash, data: bytes) {
                            downloadedCount += 1
                        }
                    }
                }
            }

            let finalSnapshot = AttachmentStorage.prepareSnapshotWithAttachments(mergeResult.mergedSnapshot)
            let encoded = try JsonBackupCodec.encode(finalSnapshot)
            try await putBackupJson(baseUrl: baseUrl, folderSegments: folderSegments, jsonContent: encoded, config: config)

            return WebDavSyncReport(
                mergedSnapshot: finalSnapshot,
                mergeSummary: mergeResult.summary,
                uploadedAttachmentCount: uploadedCount,
                downloadedAttachmentCount: downloadedCount,
                remoteCreatedFresh: false
            )
        } else {
            // Remote has no backup yet -> upload initial Schema v4 snapshot + local attachments
            var uploadedCount = 0
            if config.syncAttachments && !preparedLocal.attachments.isEmpty {
                let attSegments = folderSegments + [attachmentsFolderName]
                try await ensureDirectories(baseUrl: baseUrl, segments: attSegments, config: config)
                for item in preparedLocal.attachments {
                    guard let bytes = AttachmentStorage.readAttachmentData(hash: item.sha256) else { continue }
                    if try await !attachmentExists(baseUrl: baseUrl, attSegments: attSegments, hash: item.sha256, config: config) {
                        try await uploadAttachment(baseUrl: baseUrl, attSegments: attSegments, hash: item.sha256, data: bytes, config: config)
                        uploadedCount += 1
                    }
                }
            }
            let encoded = try JsonBackupCodec.encode(preparedLocal)
            try await putBackupJson(baseUrl: baseUrl, folderSegments: folderSegments, jsonContent: encoded, config: config)

            return WebDavSyncReport(
                mergedSnapshot: preparedLocal,
                mergeSummary: SnapshotMergeSummary(),
                uploadedAttachmentCount: uploadedCount,
                downloadedAttachmentCount: 0,
                remoteCreatedFresh: true
            )
        }
    }

    static func uploadBackupJson(
        config: WebDavConfig,
        snapshot: BackupSnapshot
    ) async throws -> String {
        guard config.isConfigured else { throw WebDavSyncError.incompleteConfig }
        let baseUrl = try normalizedBaseUrl(config.serverUrl)
        let folderSegments = normalizedFolderSegments(config.remoteFolder)
        try await ensureDirectories(baseUrl: baseUrl, segments: folderSegments, config: config)

        let prepared = AttachmentStorage.prepareSnapshotWithAttachments(snapshot)
        var uploadedAttachments = 0
        if config.syncAttachments && !prepared.attachments.isEmpty {
            let attSegments = folderSegments + [attachmentsFolderName]
            try await ensureDirectories(baseUrl: baseUrl, segments: attSegments, config: config)
            for item in prepared.attachments {
                guard let bytes = AttachmentStorage.readAttachmentData(hash: item.sha256) else { continue }
                if try await !attachmentExists(baseUrl: baseUrl, attSegments: attSegments, hash: item.sha256, config: config) {
                    try await uploadAttachment(baseUrl: baseUrl, attSegments: attSegments, hash: item.sha256, data: bytes, config: config)
                    uploadedAttachments += 1
                }
            }
        }

        let jsonContent = try JsonBackupCodec.encode(prepared)
        try await putBackupJson(baseUrl: baseUrl, folderSegments: folderSegments, jsonContent: jsonContent, config: config)
        let attSuffix = uploadedAttachments > 0 ? "（同时上传图片 \(uploadedAttachments) 张）" : ""
        return "已覆盖上传至 \(folderPathDisplay(folderSegments))/\(backupFileName)\(attSuffix)"
    }

    static func downloadBackupSnapshot(config: WebDavConfig) async throws -> (snapshot: BackupSnapshot, downloadedAttachments: Int) {
        guard config.isConfigured else { throw WebDavSyncError.incompleteConfig }
        let baseUrl = try normalizedBaseUrl(config.serverUrl)
        let folderSegments = normalizedFolderSegments(config.remoteFolder)

        guard let json = try await downloadRemoteJsonIfExists(
            baseUrl: baseUrl,
            folderSegments: folderSegments,
            config: config
        ) else {
            throw WebDavSyncError.httpError(404, "云端尚未找到 \(backupFileName) 或 \(legacyBackupFileName)")
        }

        let decoded = try JsonBackupCodec.decode(json)
        var downloadedCount = 0
        if config.syncAttachments {
            let attSegments = folderSegments + [attachmentsFolderName]
            var hashes = Set(decoded.attachments.map { $0.sha256.lowercased() })
            for tx in decoded.transactions {
                for p in tx.attachmentPaths {
                    if let h = SnapshotMerger.extractAttachmentHash(p) {
                        hashes.insert(h)
                    }
                }
            }
            for hash in hashes {
                if AttachmentStorage.hasLocalAttachment(hash: hash) { continue }
                if let bytes = try await downloadAttachmentIfExists(baseUrl: baseUrl, attSegments: attSegments, hash: hash, config: config) {
                    if AttachmentStorage.saveDownloadedAttachment(hash: hash, data: bytes) {
                        downloadedCount += 1
                    }
                }
            }
        }
        return (decoded, downloadedCount)
    }

    // MARK: - Low-Level WebDAV Operations

    private static func ensureDirectories(baseUrl: URL, segments: [String], config: WebDavConfig) async throws {
        guard !segments.isEmpty else { return }
        var current = baseUrl
        for segment in segments {
            current = current.appendingPathComponent(segment, isDirectory: true)
            let mkcol = makeRequest(url: current, method: "MKCOL", config: config)
            let (_, code) = try await perform(mkcol)
            let allowed = [200, 201, 204, 301, 302, 405]
            if !allowed.contains(code) {
                throw WebDavSyncError.httpError(code, "创建远端目录 \(segment) 失败")
            }
        }
    }

    private static func putBackupJson(
        baseUrl: URL,
        folderSegments: [String],
        jsonContent: String,
        config: WebDavConfig
    ) async throws {
        let fileUrl = buildFileUrl(baseUrl: baseUrl, folderSegments: folderSegments, fileName: backupFileName)
        var putReq = makeRequest(url: fileUrl, method: "PUT", config: config)
        putReq.setValue("application/json; charset=utf-8", forHTTPHeaderField: "Content-Type")
        putReq.httpBody = Data(jsonContent.utf8)

        let (_, code) = try await perform(putReq)
        guard (200...299).contains(code) else {
            throw WebDavSyncError.httpError(code, "上传备份文件失败")
        }
    }

    private static func downloadRemoteJsonIfExists(
        baseUrl: URL,
        folderSegments: [String],
        config: WebDavConfig
    ) async throws -> String? {
        for candidate in [backupFileName, legacyBackupFileName] {
            let fileUrl = buildFileUrl(baseUrl: baseUrl, folderSegments: folderSegments, fileName: candidate)
            let getReq = makeRequest(url: fileUrl, method: "GET", config: config)
            let (data, code) = try await perform(getReq)
            if code == 404 {
                continue
            }
            guard (200...299).contains(code) else {
                throw WebDavSyncError.httpError(code, "下载云端备份 \(candidate) 失败")
            }
            guard !data.isEmpty, let json = String(data: data, encoding: .utf8) else {
                throw WebDavSyncError.emptyResponse
            }
            return json
        }
        return nil
    }

    private static func attachmentExists(
        baseUrl: URL,
        attSegments: [String],
        hash: String,
        config: WebDavConfig
    ) async throws -> Bool {
        let url = buildFileUrl(baseUrl: baseUrl, folderSegments: attSegments, fileName: "\(hash.lowercased()).jpg")
        let headReq = makeRequest(url: url, method: "HEAD", config: config)
        let (_, code) = try await perform(headReq)
        return (200...299).contains(code)
    }

    private static func uploadAttachment(
        baseUrl: URL,
        attSegments: [String],
        hash: String,
        data: Data,
        config: WebDavConfig
    ) async throws {
        let url = buildFileUrl(baseUrl: baseUrl, folderSegments: attSegments, fileName: "\(hash.lowercased()).jpg")
        var putReq = makeRequest(url: url, method: "PUT", config: config)
        putReq.setValue("image/jpeg", forHTTPHeaderField: "Content-Type")
        putReq.httpBody = data
        let (_, code) = try await perform(putReq)
        guard (200...299).contains(code) else {
            throw WebDavSyncError.httpError(code, "上传附件 \(hash.prefix(8)) 失败")
        }
    }

    private static func downloadAttachmentIfExists(
        baseUrl: URL,
        attSegments: [String],
        hash: String,
        config: WebDavConfig
    ) async throws -> Data? {
        let url = buildFileUrl(baseUrl: baseUrl, folderSegments: attSegments, fileName: "\(hash.lowercased()).jpg")
        let getReq = makeRequest(url: url, method: "GET", config: config)
        let (data, code) = try await perform(getReq)
        if code == 404 { return nil }
        guard (200...299).contains(code), !data.isEmpty else { return nil }
        return data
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

    private static func buildFileUrl(baseUrl: URL, folderSegments: [String], fileName: String) -> URL {
        var url = baseUrl
        for seg in folderSegments {
            url = url.appendingPathComponent(seg, isDirectory: true)
        }
        return url.appendingPathComponent(fileName, isDirectory: false)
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
        req.setValue("Saifu/4.2 (Apple)", forHTTPHeaderField: "User-Agent")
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
    private static let syncAttachmentsKey = "saifu_webdav_sync_attachments"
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
        let syncAttachments = defaults.object(forKey: syncAttachmentsKey) as? Bool ?? true
        let password = readPasswordFromKeychain() ?? defaults.string(forKey: fallbackPasswordKey) ?? ""
        return WebDavConfig(
            serverUrl: serverUrl,
            username: username,
            password: password,
            remoteFolder: remoteFolder,
            lastSyncEpochMs: lastSync,
            syncAttachments: syncAttachments
        )
    }

    static func saveConfig(_ config: WebDavConfig) {
        let defaults = UserDefaults.standard
        defaults.set(config.serverUrl.trimmingCharacters(in: .whitespacesAndNewlines), forKey: serverUrlKey)
        defaults.set(config.username.trimmingCharacters(in: .whitespacesAndNewlines), forKey: usernameKey)
        let folder = config.remoteFolder.trimmingCharacters(in: .whitespacesAndNewlines)
        defaults.set(folder.isEmpty ? "/Saifu" : folder, forKey: remoteFolderKey)
        defaults.set(config.syncAttachments, forKey: syncAttachmentsKey)
        if let ts = config.lastSyncEpochMs {
            defaults.set(ts, forKey: lastSyncKey)
        } else {
            defaults.removeObject(forKey: lastSyncKey)
        }
        if savePasswordToKeychain(config.password) {
            defaults.removeObject(forKey: fallbackPasswordKey)
        } else {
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
        defaults.removeObject(forKey: syncAttachmentsKey)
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
