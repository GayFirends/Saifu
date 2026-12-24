import Foundation
import Security
import SaifuCore

enum WebDavSyncError: LocalizedError {
    case incompleteConfig
    case e2eePassphraseTooShort
    case sharedLedgerNotEnabled
    case invalidUrl(String)
    case httpError(Int, String)
    case networkError(String)
    case emptyResponse

    var errorDescription: String? {
        switch self {
        case .incompleteConfig:
            return "请先完整填写 WebDAV 服务器地址、用户名和密码"
        case .e2eePassphraseTooShort:
            return "已启用端到端加密（E2EE），请填写至少 6 位加密口令"
        case .sharedLedgerNotEnabled:
            return "当前账本未开启共享模式"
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
    let encrypted: Bool

    var displayMessage: String {
        let lockBadge = encrypted ? " [E2EE 已加密]" : ""
        if remoteCreatedFresh {
            let attPart = uploadedAttachmentCount > 0 ? "，上传图片附件 \(uploadedAttachmentCount) 张" : ""
            return "云端尚无备份，已初始化上传（\(mergedSnapshot.transactions.count) 笔账单\(attPart)）\(lockBadge)"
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
            return "双向增量同步完成，数据已是最新（共 \(mergedSnapshot.transactions.count) 笔账单）\(lockBadge)"
        }
        return "双向增量同步完成：" + parts.joined(separator: "，") + lockBadge
    }
}

struct SharedRoomSyncReport: Sendable {
    let ledgerName: String
    let roomCode: String
    let memberCount: Int
    let transactionCount: Int
    let mergedFullSnapshot: BackupSnapshot
    let mergeSummary: SnapshotMergeSummary
    let remoteCreatedFresh: Bool
    let encrypted: Bool

    var displayMessage: String {
        let lockBadge = encrypted ? " [E2EE]" : ""
        if remoteCreatedFresh {
            return "共享房间「\(roomCode)」已初始化上传（\(memberCount) 位成员，\(transactionCount) 笔账单）\(lockBadge)"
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
        if parts.isEmpty {
            return "共享房间「\(roomCode)」已是最新（\(memberCount) 位成员，\(transactionCount) 笔账单）\(lockBadge)"
        }
        return "共享房间「\(roomCode)」同步完成：" + parts.joined(separator: "，") + lockBadge
    }
}

/// Native URLSession WebDAV sync client 1:1 compatible with Android's WebDavSyncClient.
/// - Schema v5 backup: `<serverUrl>/<remoteFolder>/saifu-backup-v5.json` (with v4/v3 fallback)
/// - Content-addressed attachments: `<serverUrl>/<remoteFolder>/attachments/<sha256>.jpg`
/// - Isolated Shared Ledger Room: `<serverUrl>/<remoteFolder>/shared/<roomCode>/saifu-shared-v5.json`
/// - Optional End-to-End Encryption (E2EE) via `SnapshotCryptoCodec` (PBKDF2-HMAC-SHA256 + AES-256-GCM)
enum WebDavSyncClient {
    static let backupFileName = "saifu-backup-v5.json"
    static let fallbackBackupFileNames = ["saifu-backup-v5.json", "saifu-backup-v4.json", "saifu-backup-v3.json"]
    static let attachmentsFolderName = "attachments"
    static let sharedFolderName = "shared"
    static let sharedRoomFileName = "saifu-shared-v5.json"

    private static let session: URLSession = {
        let cfg = URLSessionConfiguration.ephemeral
        cfg.timeoutIntervalForRequest = 20
        cfg.timeoutIntervalForResource = 60
        return URLSession(configuration: cfg)
    }()

    static func sanitizeRoomCode(_ raw: String) -> String {
        let trimmed = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        var sanitized = ""
        for ch in trimmed {
            if ch.isASCII && (ch.isLetter || ch.isNumber || ch == "-" || ch == "_") {
                sanitized.append(ch)
            } else {
                sanitized.append("-")
            }
        }
        let cleaned = sanitized.trimmingCharacters(in: CharacterSet(charactersIn: "-"))
        return cleaned.isEmpty ? "default-room" : cleaned
    }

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

    /// Full Phase 5 bidirectional incremental merge sync + SHA-256 attachment sync + optional E2EE.
    /// Reads fresh local state via `latestLocalSnapshot` AFTER remote download & attachment transfer
    /// so edits made by the user while network I/O is in flight are never clobbered.
    static func syncIncremental(
        config: WebDavConfig,
        latestLocalSnapshot: @escaping @MainActor () -> BackupSnapshot
    ) async throws -> WebDavSyncReport {
        try validateConfigForTransfer(config)
        let baseUrl = try normalizedBaseUrl(config.serverUrl)
        let folderSegments = normalizedFolderSegments(config.remoteFolder)
        try await ensureDirectories(baseUrl: baseUrl, segments: folderSegments, config: config)

        let remotePayload = try await downloadRemoteJsonIfExists(
            baseUrl: baseUrl,
            folderSegments: folderSegments,
            config: config
        )

        let nowMs = Int64(Date().timeIntervalSince1970 * 1000)
        let initialLocal = await MainActor.run { latestLocalSnapshot() }
        let preparedLocal = AttachmentStorage.prepareSnapshotWithAttachments(initialLocal)

        if let remotePayload {
            let remoteSnapshot = try decodeDownloadedSnapshot(remotePayload, config: config)
            let mergeResult = SnapshotMerger.merge(local: preparedLocal, remote: remoteSnapshot, nowEpochMs: nowMs)
            var uploadedCount = 0
            var downloadedCount = 0

            if config.syncAttachments {
                let attSegments = folderSegments + [attachmentsFolderName]
                let hashesToUpload = mergeResult.summary.requiredUploadAttachmentHashes
                if !hashesToUpload.isEmpty {
                    try await ensureDirectories(baseUrl: baseUrl, segments: attSegments, config: config)
                    for hash in hashesToUpload {
                        guard let bytes = AttachmentStorage.readAttachmentData(hash: hash) else { continue }
                        if try await !attachmentExists(baseUrl: baseUrl, attSegments: attSegments, hash: hash, encrypted: config.e2eeEnabled, config: config) {
                            try await uploadAttachment(baseUrl: baseUrl, attSegments: attSegments, hash: hash, data: bytes, config: config)
                            uploadedCount += 1
                        }
                    }
                }
                let allReferencedHashes = Set(
                    mergeResult.mergedSnapshot.transactions
                        .flatMap(\.attachmentPaths)
                        .compactMap { SnapshotMerger.extractAttachmentHash($0) }
                )
                let hashesToDownload = mergeResult.summary.requiredDownloadAttachmentHashes.union(
                    allReferencedHashes.filter { !AttachmentStorage.hasLocalAttachment(hash: $0) }
                )
                for hash in hashesToDownload {
                    if AttachmentStorage.hasLocalAttachment(hash: hash) { continue }
                    if let bytes = try await downloadAttachmentIfExists(baseUrl: baseUrl, attSegments: attSegments, hash: hash, config: config) {
                        guard AttachmentStorage.saveDownloadedAttachment(hash: hash, data: bytes) else {
                            throw WebDavSyncError.networkError("附件 \(hash.prefix(8)) 完整性校验失败（SHA-256 不匹配）")
                        }
                        downloadedCount += 1
                    }
                }
            }

            // Re-read the freshest local snapshot right before commit & upload so concurrent user edits are preserved
            let commitNowMs = Int64(Date().timeIntervalSince1970 * 1000)
            let freshLocal = AttachmentStorage.prepareSnapshotWithAttachments(
                await MainActor.run { latestLocalSnapshot() }
            )
            let finalMerged = SnapshotMerger.merge(local: freshLocal, remote: mergeResult.mergedSnapshot, nowEpochMs: commitNowMs).mergedSnapshot
            let finalSnapshot = AttachmentStorage.prepareSnapshotWithAttachments(finalMerged)
            let encoded = try encodeSnapshotForUpload(finalSnapshot, config: config, nowEpochMs: commitNowMs)
            try await putJsonFile(
                baseUrl: baseUrl,
                folderSegments: folderSegments,
                fileName: backupFileName,
                jsonContent: encoded,
                config: config
            )

            return WebDavSyncReport(
                mergedSnapshot: finalSnapshot,
                mergeSummary: mergeResult.summary,
                uploadedAttachmentCount: uploadedCount,
                downloadedAttachmentCount: downloadedCount,
                remoteCreatedFresh: false,
                encrypted: config.isE2eeReady
            )
        } else {
            var uploadedCount = 0
            if config.syncAttachments && !preparedLocal.attachments.isEmpty {
                let attSegments = folderSegments + [attachmentsFolderName]
                try await ensureDirectories(baseUrl: baseUrl, segments: attSegments, config: config)
                for item in preparedLocal.attachments {
                    guard let bytes = AttachmentStorage.readAttachmentData(hash: item.sha256) else { continue }
                    if try await !attachmentExists(baseUrl: baseUrl, attSegments: attSegments, hash: item.sha256, encrypted: config.e2eeEnabled, config: config) {
                        try await uploadAttachment(baseUrl: baseUrl, attSegments: attSegments, hash: item.sha256, data: bytes, config: config)
                        uploadedCount += 1
                    }
                }
            }
            let commitNowMs = Int64(Date().timeIntervalSince1970 * 1000)
            let freshLocal = AttachmentStorage.prepareSnapshotWithAttachments(
                await MainActor.run { latestLocalSnapshot() }
            )
            let encoded = try encodeSnapshotForUpload(freshLocal, config: config, nowEpochMs: commitNowMs)
            try await putJsonFile(
                baseUrl: baseUrl,
                folderSegments: folderSegments,
                fileName: backupFileName,
                jsonContent: encoded,
                config: config
            )

            return WebDavSyncReport(
                mergedSnapshot: freshLocal,
                mergeSummary: SnapshotMergeSummary(),
                uploadedAttachmentCount: uploadedCount,
                downloadedAttachmentCount: 0,
                remoteCreatedFresh: true,
                encrypted: config.isE2eeReady
            )
        }
    }

    static func uploadBackupJson(
        config: WebDavConfig,
        snapshot: BackupSnapshot
    ) async throws -> String {
        try validateConfigForTransfer(config)
        let baseUrl = try normalizedBaseUrl(config.serverUrl)
        let folderSegments = normalizedFolderSegments(config.remoteFolder)
        try await ensureDirectories(baseUrl: baseUrl, segments: folderSegments, config: config)

        let nowMs = Int64(Date().timeIntervalSince1970 * 1000)
        let prepared = AttachmentStorage.prepareSnapshotWithAttachments(snapshot)
        var uploadedAttachments = 0
        if config.syncAttachments && !prepared.attachments.isEmpty {
            let attSegments = folderSegments + [attachmentsFolderName]
            try await ensureDirectories(baseUrl: baseUrl, segments: attSegments, config: config)
            for item in prepared.attachments {
                guard let bytes = AttachmentStorage.readAttachmentData(hash: item.sha256) else { continue }
                if try await !attachmentExists(baseUrl: baseUrl, attSegments: attSegments, hash: item.sha256, encrypted: config.e2eeEnabled, config: config) {
                    try await uploadAttachment(baseUrl: baseUrl, attSegments: attSegments, hash: item.sha256, data: bytes, config: config)
                    uploadedAttachments += 1
                }
            }
        }

        let jsonContent = try encodeSnapshotForUpload(prepared, config: config, nowEpochMs: nowMs)
        try await putJsonFile(
            baseUrl: baseUrl,
            folderSegments: folderSegments,
            fileName: backupFileName,
            jsonContent: jsonContent,
            config: config
        )
        let attSuffix = uploadedAttachments > 0 ? "（同时上传图片 \(uploadedAttachments) 张）" : ""
        let lockBadge = config.isE2eeReady ? " [E2EE]" : ""
        return "已覆盖上传至 \(folderPathDisplay(folderSegments))/\(backupFileName)\(attSuffix)\(lockBadge)"
    }

    static func downloadBackupSnapshot(config: WebDavConfig) async throws -> (snapshot: BackupSnapshot, downloadedAttachments: Int) {
        try validateConfigForTransfer(config)
        let baseUrl = try normalizedBaseUrl(config.serverUrl)
        let folderSegments = normalizedFolderSegments(config.remoteFolder)

        guard let payload = try await downloadRemoteJsonIfExists(
            baseUrl: baseUrl,
            folderSegments: folderSegments,
            config: config
        ) else {
            throw WebDavSyncError.httpError(404, "云端尚未找到 \(backupFileName) 或历史备份文件")
        }

        let decoded = try decodeDownloadedSnapshot(payload, config: config)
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
                    guard AttachmentStorage.saveDownloadedAttachment(hash: hash, data: bytes) else {
                        throw WebDavSyncError.networkError("附件 \(hash.prefix(8)) 完整性校验失败（SHA-256 不匹配）")
                    }
                    downloadedCount += 1
                }
            }
        }
        return (decoded, downloadedCount)
    }

    /// Phase 5: Isolated Shared Ledger Room Sync over WebDAV (`<remoteFolder>/shared/<roomCode>/saifu-shared-v5.json`).
    static func syncSharedLedgerRoom(
        config: WebDavConfig,
        ledger: Ledger,
        latestLocalFullSnapshot: @escaping @MainActor () -> BackupSnapshot
    ) async throws -> SharedRoomSyncReport {
        try validateConfigForTransfer(config)
        guard ledger.isShared else { throw WebDavSyncError.sharedLedgerNotEnabled }

        let safeRoomCode = sanitizeRoomCode(ledger.sharedRoomCode ?? "")
        let baseUrl = try normalizedBaseUrl(config.serverUrl)
        let roomSegments = normalizedFolderSegments(config.remoteFolder) + [sharedFolderName, safeRoomCode]

        try await ensureDirectories(baseUrl: baseUrl, segments: roomSegments, config: config)

        let roomFileUrl = buildFileUrl(baseUrl: baseUrl, folderSegments: roomSegments, fileName: sharedRoomFileName)
        let getReq = makeRequest(url: roomFileUrl, method: "GET", config: config)
        let (getData, getCode) = try await perform(getReq)

        let remotePayload: String?
        if getCode == 404 {
            remotePayload = nil
        } else if (200...299).contains(getCode) {
            guard !getData.isEmpty, let str = String(data: getData, encoding: .utf8) else {
                throw WebDavSyncError.emptyResponse
            }
            remotePayload = str
        } else {
            throw WebDavSyncError.httpError(getCode, "下载共享房间数据失败")
        }

        let nowMs = Int64(Date().timeIntervalSince1970 * 1000)
        let freshLocalFull = await MainActor.run { latestLocalFullSnapshot() }

        if let remotePayload {
            let remoteRoom = try decodeDownloadedSnapshot(remotePayload, config: config)
            let mergeResult = SharedLedgerCalculator.mergeSharedLedgerSnapshot(
                localFull: freshLocalFull,
                remoteRoom: remoteRoom,
                ledgerId: ledger.id,
                nowEpochMs: nowMs
            )
            let updatedRoom = SharedLedgerCalculator.extractSharedLedgerSnapshot(
                fullSnapshot: mergeResult.mergedSnapshot,
                ledgerId: ledger.id,
                nowEpochMs: nowMs
            )
            let encodedRoom = try encodeSnapshotForUpload(updatedRoom, config: config, nowEpochMs: nowMs)
            try await putJsonFile(
                baseUrl: baseUrl,
                folderSegments: roomSegments,
                fileName: sharedRoomFileName,
                jsonContent: encodedRoom,
                config: config
            )
            return SharedRoomSyncReport(
                ledgerName: ledger.name,
                roomCode: safeRoomCode,
                memberCount: updatedRoom.ledgerMembers.filter { !$0.isArchived }.count,
                transactionCount: updatedRoom.transactions.count,
                mergedFullSnapshot: mergeResult.mergedSnapshot,
                mergeSummary: mergeResult.summary,
                remoteCreatedFresh: false,
                encrypted: config.isE2eeReady
            )
        } else {
            let roomSnapshot = SharedLedgerCalculator.extractSharedLedgerSnapshot(
                fullSnapshot: freshLocalFull,
                ledgerId: ledger.id,
                nowEpochMs: nowMs
            )
            let encoded = try encodeSnapshotForUpload(roomSnapshot, config: config, nowEpochMs: nowMs)
            try await putJsonFile(
                baseUrl: baseUrl,
                folderSegments: roomSegments,
                fileName: sharedRoomFileName,
                jsonContent: encoded,
                config: config
            )
            return SharedRoomSyncReport(
                ledgerName: ledger.name,
                roomCode: safeRoomCode,
                memberCount: roomSnapshot.ledgerMembers.filter { !$0.isArchived }.count,
                transactionCount: roomSnapshot.transactions.count,
                mergedFullSnapshot: freshLocalFull,
                mergeSummary: SnapshotMergeSummary(),
                remoteCreatedFresh: true,
                encrypted: config.isE2eeReady
            )
        }
    }

    // MARK: - E2EE & Validation Helpers

    private static func validateConfigForTransfer(_ config: WebDavConfig) throws {
        guard config.isConfigured else { throw WebDavSyncError.incompleteConfig }
        if config.e2eeEnabled && !config.isE2eeReady {
            throw WebDavSyncError.e2eePassphraseTooShort
        }
    }

    private static func encodeSnapshotForUpload(
        _ snapshot: BackupSnapshot,
        config: WebDavConfig,
        nowEpochMs: Int64
    ) throws -> String {
        var prepared = snapshot
        prepared.schemaVersion = BackupSnapshot.currentSchemaVersion
        prepared.exportedAtEpochMs = nowEpochMs
        if config.e2eeEnabled {
            guard config.isE2eeReady else { throw WebDavSyncError.e2eePassphraseTooShort }
            return try SnapshotCryptoCodec.encryptSnapshot(
                prepared,
                passphrase: config.e2eePassphrase,
                nowEpochMs: nowEpochMs
            )
        }
        return try JsonBackupCodec.encode(prepared)
    }

    private static func decodeDownloadedSnapshot(
        _ rawPayload: String,
        config: WebDavConfig
    ) throws -> BackupSnapshot {
        let secret = config.e2eePassphrase
        let passphrase: String? = secret.isEmpty ? nil : secret
        return try SnapshotCryptoCodec.decryptSnapshot(rawPayload, passphrase: passphrase)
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

    private static func putJsonFile(
        baseUrl: URL,
        folderSegments: [String],
        fileName: String,
        jsonContent: String,
        config: WebDavConfig
    ) async throws {
        let fileUrl = buildFileUrl(baseUrl: baseUrl, folderSegments: folderSegments, fileName: fileName)
        var putReq = makeRequest(url: fileUrl, method: "PUT", config: config)
        putReq.setValue("application/json; charset=utf-8", forHTTPHeaderField: "Content-Type")
        putReq.httpBody = Data(jsonContent.utf8)

        let (_, code) = try await perform(putReq)
        guard (200...299).contains(code) else {
            throw WebDavSyncError.httpError(code, "上传备份文件 \(fileName) 失败")
        }
    }

    private static func downloadRemoteJsonIfExists(
        baseUrl: URL,
        folderSegments: [String],
        config: WebDavConfig
    ) async throws -> String? {
        for candidate in fallbackBackupFileNames {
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

    private static func attachmentFileName(hash: String, encrypted: Bool) -> String {
        let lower = hash.lowercased()
        return encrypted ? "\(lower).jpg.enc" : "\(lower).jpg"
    }

    private static func attachmentExists(
        baseUrl: URL,
        attSegments: [String],
        hash: String,
        encrypted: Bool,
        config: WebDavConfig
    ) async throws -> Bool {
        let url = buildFileUrl(baseUrl: baseUrl, folderSegments: attSegments, fileName: attachmentFileName(hash: hash, encrypted: encrypted))
        let headReq = makeRequest(url: url, method: "HEAD", config: config)
        let (_, code) = try await perform(headReq)
        if (200...299).contains(code) { return true }
        if code == 404 { return false }
        throw WebDavSyncError.httpError(code, "检查远端附件 \(hash.prefix(8)) 失败")
    }

    private static func uploadAttachment(
        baseUrl: URL,
        attSegments: [String],
        hash: String,
        data: Data,
        config: WebDavConfig
    ) async throws {
        let encrypt = config.e2eeEnabled
        if encrypt {
            guard config.isE2eeReady else { throw WebDavSyncError.e2eePassphraseTooShort }
        }
        let payload: Data
        let contentType: String
        if encrypt {
            payload = try SnapshotCryptoCodec.encryptBytes(data, passphrase: config.e2eePassphrase)
            contentType = "application/octet-stream"
        } else {
            payload = data
            contentType = "image/jpeg"
        }
        let url = buildFileUrl(baseUrl: baseUrl, folderSegments: attSegments, fileName: attachmentFileName(hash: hash, encrypted: encrypt))
        var putReq = makeRequest(url: url, method: "PUT", config: config)
        putReq.setValue(contentType, forHTTPHeaderField: "Content-Type")
        putReq.httpBody = payload
        let (_, code) = try await perform(putReq)
        guard (200...299).contains(code) else {
            throw WebDavSyncError.httpError(code, "上传附件 \(hash.prefix(8)) 失败")
        }
    }

    private static func fetchRawAttachmentIfExists(
        baseUrl: URL,
        attSegments: [String],
        hash: String,
        encrypted: Bool,
        config: WebDavConfig
    ) async throws -> Data? {
        let url = buildFileUrl(baseUrl: baseUrl, folderSegments: attSegments, fileName: attachmentFileName(hash: hash, encrypted: encrypted))
        let getReq = makeRequest(url: url, method: "GET", config: config)
        let (data, code) = try await perform(getReq)
        if code == 404 { return nil }
        guard (200...299).contains(code) else {
            throw WebDavSyncError.httpError(code, "下载附件 \(hash.prefix(8)) 失败")
        }
        guard !data.isEmpty else {
            throw WebDavSyncError.emptyResponse
        }
        return data
    }

    private static func downloadAttachmentIfExists(
        baseUrl: URL,
        attSegments: [String],
        hash: String,
        config: WebDavConfig
    ) async throws -> Data? {
        let secret = config.e2eePassphrase
        if config.e2eeEnabled {
            if let encData = try await fetchRawAttachmentIfExists(baseUrl: baseUrl, attSegments: attSegments, hash: hash, encrypted: true, config: config) {
                guard config.isE2eeReady else { throw WebDavSyncError.e2eePassphraseTooShort }
                return try SnapshotCryptoCodec.decryptBytes(encData, passphrase: secret)
            }
            // Fallback to legacy plaintext .jpg when migrating an existing remote
            guard let plainData = try await fetchRawAttachmentIfExists(baseUrl: baseUrl, attSegments: attSegments, hash: hash, encrypted: false, config: config) else {
                return nil
            }
            if SnapshotCryptoCodec.isEncryptedBinary(plainData) {
                guard config.isE2eeReady else { throw WebDavSyncError.e2eePassphraseTooShort }
                return try SnapshotCryptoCodec.decryptBytes(plainData, passphrase: secret)
            }
            return plainData
        } else {
            if let plainData = try await fetchRawAttachmentIfExists(baseUrl: baseUrl, attSegments: attSegments, hash: hash, encrypted: false, config: config) {
                if SnapshotCryptoCodec.isEncryptedBinary(plainData) {
                    throw WebDavSyncError.e2eePassphraseTooShort
                }
                return plainData
            }
            if try await fetchRawAttachmentIfExists(baseUrl: baseUrl, attSegments: attSegments, hash: hash, encrypted: true, config: config) != nil {
                throw WebDavSyncError.e2eePassphraseTooShort
            }
            return nil
        }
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
        req.setValue("Saifu/5.0 (Apple)", forHTTPHeaderField: "User-Agent")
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

/// Persists WebDAV connection metadata in UserDefaults and secrets (password + E2EE passphrase) securely in Apple Keychain.
enum WebDavConfigStore {
    private static let serverUrlKey = "saifu_webdav_server_url"
    private static let usernameKey = "saifu_webdav_username"
    private static let remoteFolderKey = "saifu_webdav_remote_folder"
    private static let lastSyncKey = "saifu_webdav_last_sync_ms"
    private static let syncAttachmentsKey = "saifu_webdav_sync_attachments"
    private static let autoSyncKey = "saifu_webdav_auto_sync"
    private static let e2eeEnabledKey = "saifu_webdav_e2ee_enabled"
    private static let fallbackPasswordKey = "saifu_webdav_password_fallback"
    private static let fallbackE2eeKey = "saifu_webdav_e2ee_fallback"

    private static let keychainService = "com.saifu.ios.webdav"
    private static let keychainPasswordAccount = "webdav_password"
    private static let keychainE2eeAccount = "webdav_e2ee_passphrase"

    static func loadConfig() -> WebDavConfig {
        let defaults = UserDefaults.standard
        let serverUrl = defaults.string(forKey: serverUrlKey) ?? ""
        let username = defaults.string(forKey: usernameKey) ?? ""
        let remoteFolder = defaults.string(forKey: remoteFolderKey) ?? "/Saifu"
        let lastSync = defaults.object(forKey: lastSyncKey) as? Int64
        let syncAttachments = defaults.object(forKey: syncAttachmentsKey) as? Bool ?? true
        let e2eeEnabled = defaults.bool(forKey: e2eeEnabledKey)

        // One-time migration: move any legacy plaintext UserDefaults fallback secrets into Keychain and scrub UserDefaults
        var password = readSecretFromKeychain(account: keychainPasswordAccount) ?? ""
        if let legacyPassword = defaults.string(forKey: fallbackPasswordKey) {
            if password.isEmpty && !legacyPassword.isEmpty {
                if saveSecretToKeychain(legacyPassword, account: keychainPasswordAccount) {
                    password = legacyPassword
                }
            }
            defaults.removeObject(forKey: fallbackPasswordKey)
        }

        var e2eeSecret = readSecretFromKeychain(account: keychainE2eeAccount) ?? ""
        if let legacyE2ee = defaults.string(forKey: fallbackE2eeKey) {
            if e2eeSecret.isEmpty && !legacyE2ee.isEmpty {
                if saveSecretToKeychain(legacyE2ee, account: keychainE2eeAccount) {
                    e2eeSecret = legacyE2ee
                }
            }
            defaults.removeObject(forKey: fallbackE2eeKey)
        }

        return WebDavConfig(
            serverUrl: serverUrl,
            username: username,
            password: password,
            remoteFolder: remoteFolder,
            lastSyncEpochMs: lastSync,
            syncAttachments: syncAttachments,
            e2eeEnabled: e2eeEnabled,
            e2eePassphrase: e2eeSecret
        )
    }

    static func saveConfig(_ config: WebDavConfig) {
        let defaults = UserDefaults.standard
        defaults.set(config.serverUrl.trimmingCharacters(in: .whitespacesAndNewlines), forKey: serverUrlKey)
        defaults.set(config.username.trimmingCharacters(in: .whitespacesAndNewlines), forKey: usernameKey)
        let folder = config.remoteFolder.trimmingCharacters(in: .whitespacesAndNewlines)
        defaults.set(folder.isEmpty ? "/Saifu" : folder, forKey: remoteFolderKey)
        defaults.set(config.syncAttachments, forKey: syncAttachmentsKey)
        defaults.set(config.e2eeEnabled, forKey: e2eeEnabledKey)
        if let ts = config.lastSyncEpochMs {
            defaults.set(ts, forKey: lastSyncKey)
        } else {
            defaults.removeObject(forKey: lastSyncKey)
        }
        // Store secrets strictly in Keychain — never fall back to plaintext UserDefaults
        _ = saveSecretToKeychain(config.password, account: keychainPasswordAccount)
        defaults.removeObject(forKey: fallbackPasswordKey)
        _ = saveSecretToKeychain(config.e2eePassphrase, account: keychainE2eeAccount)
        defaults.removeObject(forKey: fallbackE2eeKey)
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
        defaults.removeObject(forKey: e2eeEnabledKey)
        defaults.removeObject(forKey: fallbackPasswordKey)
        defaults.removeObject(forKey: fallbackE2eeKey)
        deleteSecretFromKeychain(account: keychainPasswordAccount)
        deleteSecretFromKeychain(account: keychainE2eeAccount)
    }

    // MARK: - Keychain Helpers

    private static func saveSecretToKeychain(_ secret: String, account: String) -> Bool {
        guard !secret.isEmpty else {
            deleteSecretFromKeychain(account: account)
            return true
        }
        let data = Data(secret.utf8)
        let matchQuery: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: keychainService,
            kSecAttrAccount as String: account
        ]
        let attributes: [String: Any] = [
            kSecValueData as String: data,
            kSecAttrAccessible as String: kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly
        ]
        let updateStatus = SecItemUpdate(matchQuery as CFDictionary, attributes as CFDictionary)
        if updateStatus == errSecSuccess {
            return true
        }
        if updateStatus != errSecItemNotFound {
            return false
        }
        var addQuery = matchQuery
        addQuery[kSecValueData as String] = data
        addQuery[kSecAttrAccessible as String] = kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly
        return SecItemAdd(addQuery as CFDictionary, nil) == errSecSuccess
    }

    private static func readSecretFromKeychain(account: String) -> String? {
        let query: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: keychainService,
            kSecAttrAccount as String: account,
            kSecReturnData as String: true,
            kSecMatchLimit as String: kSecMatchLimitOne
        ]
        var result: AnyObject?
        let status = SecItemCopyMatching(query as CFDictionary, &result)
        guard status == errSecSuccess, let data = result as? Data else { return nil }
        return String(data: data, encoding: .utf8)
    }

    private static func deleteSecretFromKeychain(account: String) {
        let query: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: keychainService,
            kSecAttrAccount as String: account
        ]
        SecItemDelete(query as CFDictionary)
    }
}
