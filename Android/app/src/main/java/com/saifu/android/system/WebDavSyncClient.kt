package com.saifu.android.system

import com.saifu.domain.codec.JsonBackupCodec
import com.saifu.domain.codec.SnapshotCryptoCodec
import com.saifu.domain.model.BackupSnapshot
import com.saifu.domain.model.Ledger
import com.saifu.domain.model.SnapshotMergeSummary
import com.saifu.domain.model.WebDavConfig
import com.saifu.domain.repository.SaifuPreferences
import com.saifu.domain.repository.SaifuRepository
import com.saifu.domain.usecase.SharedLedgerCalculator
import com.saifu.domain.usecase.SnapshotMerger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import okhttp3.Credentials
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.nio.charset.StandardCharsets
import java.util.concurrent.TimeUnit

data class WebDavSyncReport(
    val mergedTransactionCount: Int,
    val mergeSummary: SnapshotMergeSummary,
    val uploadedAttachments: Int,
    val downloadedAttachments: Int,
    val remoteCreatedFresh: Boolean,
    val encrypted: Boolean = false
)

data class SharedRoomSyncReport(
    val ledgerName: String,
    val roomCode: String,
    val memberCount: Int,
    val transactionCount: Int,
    val mergeSummary: SnapshotMergeSummary,
    val remoteCreatedFresh: Boolean,
    val encrypted: Boolean = false
)

/**
 * WebDAV client built on OkHttp (supports MKCOL, HEAD, GET, PUT, OPTIONS).
 * Phase 5:
 * - Reads/writes Schema v5 (`saifu-backup-v5.json`, seamlessly falls back to `v4`/`v3` for migration)
 * - Optional End-to-End Encryption (E2EE) via `SnapshotCryptoCodec` (PBKDF2-HMAC-SHA256 + AES-256-GCM)
 * - Performs deterministic LWW + Tombstone incremental merge via `SnapshotMerger`
 * - Incrementally syncs receipt image attachments by SHA-256 hash under `<remoteFolder>/attachments/<sha256>.jpg`
 * - Supports isolated shared-ledger room sync under `<remoteFolder>/shared/<roomCode>/saifu-shared-v5.json`
 */
object WebDavSyncClient {

    const val BACKUP_FILE_NAME_V5 = "saifu-backup-v5.json"
    const val BACKUP_FILE_NAME_V4 = "saifu-backup-v4.json"
    const val BACKUP_FILE_NAME_V3 = "saifu-backup-v3.json"
    const val SHARED_ROOM_FILE_NAME_V5 = "saifu-shared-v5.json"
    private const val ATTACHMENTS_SUBFOLDER = "attachments"
    private const val SHARED_SUBFOLDER = "shared"
    private const val CONNECT_TIMEOUT_SEC = 12L
    private const val READ_TIMEOUT_SEC = 25L
    private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    private val JPEG_MEDIA_TYPE = "image/jpeg".toMediaType()

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(CONNECT_TIMEOUT_SEC, TimeUnit.SECONDS)
            .readTimeout(READ_TIMEOUT_SEC, TimeUnit.SECONDS)
            .writeTimeout(READ_TIMEOUT_SEC, TimeUnit.SECONDS)
            .build()
    }

    private fun normalizeFolderUrl(config: WebDavConfig): String {
        val base = config.serverUrl.trim().trimEnd('/')
        val folder = config.remoteFolder.trim().trim('/')
        return if (folder.isEmpty()) "$base/" else "$base/$folder/"
    }

    private fun backupFileUrl(config: WebDavConfig, fileName: String = BACKUP_FILE_NAME_V5): String {
        return normalizeFolderUrl(config) + fileName
    }

    private fun attachmentsFolderUrl(config: WebDavConfig): String {
        return normalizeFolderUrl(config) + "$ATTACHMENTS_SUBFOLDER/"
    }

    private fun attachmentFileUrl(config: WebDavConfig, hash: String): String {
        return attachmentsFolderUrl(config) + "${hash.lowercase()}.jpg"
    }

    private fun sanitizeRoomCode(roomCode: String): String {
        val cleaned = roomCode.trim()
            .replace(Regex("[^a-zA-Z0-9_-]"), "-")
            .trim('-')
        require(cleaned.isNotEmpty()) { "请先为共享账本设置有效的房间码（字母、数字或连字符）" }
        return cleaned
    }

    private fun sharedRoomFileUrl(config: WebDavConfig, roomCode: String): String {
        val safeCode = sanitizeRoomCode(roomCode)
        return normalizeFolderUrl(config) + "$SHARED_SUBFOLDER/$safeCode/$SHARED_ROOM_FILE_NAME_V5"
    }

    private fun buildRequest(
        urlStr: String,
        method: String,
        config: WebDavConfig,
        body: RequestBody? = null
    ): Request {
        return Request.Builder()
            .url(urlStr)
            .method(method, body)
            .header("Authorization", Credentials.basic(config.username, config.password, StandardCharsets.UTF_8))
            .header("User-Agent", "Saifu-Android/5.0")
            .build()
    }

    fun encodeSnapshotForUpload(
        snapshot: BackupSnapshot,
        config: WebDavConfig,
        nowEpochMs: Long = System.currentTimeMillis()
    ): Result<String> = runCatching {
        if (config.e2eeEnabled) {
            val secret = config.e2eePassphrase
            require(secret.length >= 6) { "已启用端到端加密（E2EE），请填写至少 6 位加密口令" }
            SnapshotCryptoCodec.encryptSnapshot(snapshot, secret, nowEpochMs).getOrThrow()
        } else {
            JsonBackupCodec.encode(snapshot)
        }
    }

    fun decodeDownloadedSnapshot(
        rawPayload: String,
        config: WebDavConfig
    ): Result<BackupSnapshot> {
        return SnapshotCryptoCodec.decryptSnapshot(
            rawPayload = rawPayload,
            passphrase = config.e2eePassphrase.ifEmpty { null }
        )
    }

    suspend fun testConnection(config: WebDavConfig): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            require(config.isConfigured) { "请先填写完整的 WebDAV 服务器地址、用户名和应用密码" }
            val urlStr = config.serverUrl.trim().trimEnd('/') + "/"
            val request = buildRequest(urlStr, "OPTIONS", config)
            client.newCall(request).execute().use { response ->
                val code = response.code
                when (code) {
                    in 200..299, 405 -> "连接成功（HTTP $code）"
                    401 -> throw IOException("认证失败（HTTP 401）：请检查用户名或应用专用密码")
                    403 -> throw IOException("无访问权限（HTTP 403）：请检查 WebDAV 路径权限")
                    404 -> throw IOException("地址不存在（HTTP 404）：请检查服务器 URL")
                    else -> throw IOException("服务器返回异常状态码：HTTP $code")
                }
            }
        }
    }

    private fun ensureRemoteDirUrl(config: WebDavConfig, dirUrl: String) {
        val request = buildRequest(dirUrl, "MKCOL", config)
        client.newCall(request).execute().use { response ->
            val code = response.code
            if (code == 401) throw IOException("认证失败（HTTP 401）：请检查 WebDAV 用户名和密码")
        }
    }

    private fun ensureRemoteFolderHierarchy(
        config: WebDavConfig,
        includeAttachments: Boolean = false,
        sharedRoomCode: String? = null
    ) {
        val base = config.serverUrl.trim().trimEnd('/')
        val segments = config.remoteFolder.trim().split('/').map { it.trim() }.filter { it.isNotEmpty() }
        var current = base
        for (seg in segments) {
            current = "$current/$seg"
            ensureRemoteDirUrl(config, "$current/")
        }
        if (includeAttachments) {
            ensureRemoteDirUrl(config, "$current/$ATTACHMENTS_SUBFOLDER/")
        }
        if (!sharedRoomCode.isNullOrBlank()) {
            val safe = sanitizeRoomCode(sharedRoomCode)
            ensureRemoteDirUrl(config, "$current/$SHARED_SUBFOLDER/")
            ensureRemoteDirUrl(config, "$current/$SHARED_SUBFOLDER/$safe/")
        }
    }

    suspend fun uploadBackupJson(
        config: WebDavConfig,
        rawJson: String,
        fileName: String = BACKUP_FILE_NAME_V5
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            require(config.isConfigured) { "请先配置 WebDAV 服务器信息" }
            ensureRemoteFolderHierarchy(config, includeAttachments = false)
            val fileUrl = backupFileUrl(config, fileName)
            val request = buildRequest(
                urlStr = fileUrl,
                method = "PUT",
                config = config,
                body = rawJson.toRequestBody(JSON_MEDIA_TYPE)
            )
            client.newCall(request).execute().use { response ->
                val code = response.code
                if (code !in 200..299) {
                    throw IOException("上传失败（HTTP $code）：请检查目录权限与服务器配置")
                }
            }
        }
    }

    /**
     * Downloads remote snapshot JSON. Checks `saifu-backup-v5.json` first and falls back to v4 -> v3.
     * Returns `null` when none exists on the remote server (HTTP 404).
     */
    suspend fun downloadRemoteBackupOrNull(config: WebDavConfig): Result<String?> = withContext(Dispatchers.IO) {
        runCatching {
            require(config.isConfigured) { "请先配置 WebDAV 服务器信息" }
            for (name in listOf(BACKUP_FILE_NAME_V5, BACKUP_FILE_NAME_V4, BACKUP_FILE_NAME_V3)) {
                val request = buildRequest(backupFileUrl(config, name), "GET", config)
                client.newCall(request).execute().use { response ->
                    when (val code = response.code) {
                        in 200..299 -> {
                            return@runCatching response.body?.string()
                                ?: throw IOException("下载失败：服务器返回空内容")
                        }
                        404 -> { /* try older schema file */ }
                        401 -> throw IOException("认证失败（HTTP 401）：请检查用户名和密码")
                        else -> throw IOException("下载失败（HTTP $code）")
                    }
                }
            }
            null
        }
    }

    suspend fun downloadBackupJson(config: WebDavConfig): Result<String> = withContext(Dispatchers.IO) {
        downloadRemoteBackupOrNull(config).mapCatching { content ->
            content ?: throw IOException("云端尚无备份文件（$BACKUP_FILE_NAME_V5 / $BACKUP_FILE_NAME_V4），请先执行同步或上传")
        }
    }

    private fun remoteAttachmentExists(config: WebDavConfig, hash: String): Boolean {
        val req = buildRequest(attachmentFileUrl(config, hash), "HEAD", config)
        return runCatching {
            client.newCall(req).execute().use { it.code in 200..299 }
        }.getOrDefault(false)
    }

    suspend fun uploadAttachmentBytes(config: WebDavConfig, hash: String, bytes: ByteArray): Result<Boolean> =
        withContext(Dispatchers.IO) {
            runCatching {
                ensureRemoteFolderHierarchy(config, includeAttachments = true)
                if (remoteAttachmentExists(config, hash)) return@runCatching false
                val req = buildRequest(
                    urlStr = attachmentFileUrl(config, hash),
                    method = "PUT",
                    config = config,
                    body = bytes.toRequestBody(JPEG_MEDIA_TYPE)
                )
                client.newCall(req).execute().use { resp ->
                    if (resp.code !in 200..299) {
                        throw IOException("附件上传失败（HTTP ${resp.code}）")
                    }
                }
                true
            }
        }

    suspend fun downloadAttachmentBytes(config: WebDavConfig, hash: String): Result<ByteArray?> =
        withContext(Dispatchers.IO) {
            runCatching {
                val req = buildRequest(attachmentFileUrl(config, hash), "GET", config)
                client.newCall(req).execute().use { resp ->
                    when (resp.code) {
                        in 200..299 -> resp.body?.bytes()
                        404 -> null
                        else -> throw IOException("附件下载失败（HTTP ${resp.code}）")
                    }
                }
            }
        }

    /**
     * Full Phase 5 bidirectional incremental merge sync with optional E2EE:
     * 1) Prepare local Schema v5 snapshot with SHA-256 portable attachment manifest
     * 2) Fetch remote v5/v4/v3 snapshot (decrypting if encrypted envelope) and merge via `SnapshotMerger`
     * 3) Incrementally upload missing local attachments and download missing remote attachments by SHA-256 hash
     * 4) Persist merged snapshot locally and push merged (optionally E2EE-encrypted) Schema v5 JSON to WebDAV
     */
    suspend fun syncIncremental(
        config: WebDavConfig,
        repository: SaifuRepository,
        preferences: SaifuPreferences,
        attachmentStorage: AttachmentStorage
    ): Result<WebDavSyncReport> = withContext(Dispatchers.IO) {
        runCatching {
            require(config.isConfigured) { "请先配置 WebDAV 服务器信息" }
            if (config.e2eeEnabled) {
                require(config.isE2eeReady) {
                    "已启用端到端加密（E2EE），请填写至少 6 位加密口令"
                }
            }
            val now = System.currentTimeMillis()
            val startDay = preferences.budgetStartDay.first()
            val rawLocal = repository.createBackupSnapshot(now).copy(budgetStartDay = startDay)
            val localSnapshot = attachmentStorage.prepareSnapshotWithAttachments(rawLocal)

            val remotePayload = downloadRemoteBackupOrNull(config).getOrThrow()
            var uploadedCount = 0
            var downloadedCount = 0

            if (remotePayload == null) {
                if (config.syncAttachments && localSnapshot.attachments.isNotEmpty()) {
                    for (item in localSnapshot.attachments) {
                        val bytes = attachmentStorage.readAttachmentBytesByHash(item.sha256) ?: continue
                        val uploaded = uploadAttachmentBytes(config, item.sha256, bytes).getOrDefault(false)
                        if (uploaded) uploadedCount++
                    }
                }
                val encoded = encodeSnapshotForUpload(localSnapshot, config, now).getOrThrow()
                uploadBackupJson(config, encoded, BACKUP_FILE_NAME_V5).getOrThrow()
                preferences.updateWebDavLastSync(now)
                return@runCatching WebDavSyncReport(
                    mergedTransactionCount = localSnapshot.transactions.size,
                    mergeSummary = SnapshotMergeSummary(),
                    uploadedAttachments = uploadedCount,
                    downloadedAttachments = 0,
                    remoteCreatedFresh = true,
                    encrypted = config.isE2eeReady
                )
            }

            val remoteSnapshot: BackupSnapshot = decodeDownloadedSnapshot(remotePayload, config).getOrThrow()
            val mergeResult = SnapshotMerger.merge(local = localSnapshot, remote = remoteSnapshot, nowEpochMs = now)
            val merged = mergeResult.mergedSnapshot
            val summary = mergeResult.summary

            if (config.syncAttachments) {
                val localHashes = localSnapshot.attachments.map { it.sha256.lowercase() }.toSet()
                val uploadTargets = summary.requiredUploadAttachmentHashes + localHashes.filter { hash ->
                    merged.attachments.any { it.sha256.equals(hash, ignoreCase = true) } &&
                        remoteSnapshot.attachments.none { it.sha256.equals(hash, ignoreCase = true) }
                }
                for (hash in uploadTargets) {
                    val bytes = attachmentStorage.readAttachmentBytesByHash(hash) ?: continue
                    val uploaded = uploadAttachmentBytes(config, hash, bytes).getOrDefault(false)
                    if (uploaded) uploadedCount++
                }

                val allReferencedHashes = merged.transactions
                    .flatMap { it.attachmentPaths }
                    .mapNotNull { SnapshotMerger.extractAttachmentHash(it) }
                    .toSet()
                val downloadTargets = summary.requiredDownloadAttachmentHashes + allReferencedHashes.filter {
                    !attachmentStorage.hasLocalAttachment(it)
                }
                for (hash in downloadTargets) {
                    val bytes = downloadAttachmentBytes(config, hash).getOrNull() ?: continue
                    attachmentStorage.saveDownloadedAttachment(hash, bytes)
                    downloadedCount++
                }
            }

            repository.restoreBackupSnapshot(merged)
            preferences.setBudgetStartDay(merged.budgetStartDay)

            val encodedMerged = encodeSnapshotForUpload(merged, config, now).getOrThrow()
            uploadBackupJson(config, encodedMerged, BACKUP_FILE_NAME_V5).getOrThrow()
            preferences.updateWebDavLastSync(now)

            WebDavSyncReport(
                mergedTransactionCount = merged.transactions.size,
                mergeSummary = summary,
                uploadedAttachments = uploadedCount,
                downloadedAttachments = downloadedCount,
                remoteCreatedFresh = false,
                encrypted = config.isE2eeReady
            )
        }
    }

    /**
     * Phase 5: Isolated Shared Ledger Room Sync over WebDAV (`<remoteFolder>/shared/<roomCode>/saifu-shared-v5.json`).
     * Merges only the specified shared ledger's transactions, members, budgets, and goals without touching private ledgers.
     * Supports E2EE automatically when `config.e2eeEnabled` is turned on.
     */
    suspend fun syncSharedLedgerRoom(
        config: WebDavConfig,
        ledger: Ledger,
        repository: SaifuRepository,
        preferences: SaifuPreferences
    ): Result<SharedRoomSyncReport> = withContext(Dispatchers.IO) {
        runCatching {
            require(config.isConfigured) { "请先在设置中配置 WebDAV 服务器信息" }
            require(ledger.isShared) { "当前账本未开启共享模式" }
            val safeRoomCode = sanitizeRoomCode(ledger.sharedRoomCode.orEmpty())
            if (config.e2eeEnabled) {
                require(config.isE2eeReady) {
                    "已启用端到端加密（E2EE），请填写至少 6 位加密口令"
                }
            }

            val now = System.currentTimeMillis()
            val startDay = preferences.budgetStartDay.first()
            val localFull = repository.createBackupSnapshot(now).copy(budgetStartDay = startDay)
            val roomFileUrl = sharedRoomFileUrl(config, safeRoomCode)

            // 1. Download remote room snapshot if present
            val remotePayload: String? = client.newCall(buildRequest(roomFileUrl, "GET", config))
                .execute()
                .use { response ->
                    when (val code = response.code) {
                        in 200..299 -> response.body?.string()
                            ?: throw IOException("共享房间下载失败：返回空内容")
                        404 -> null
                        401 -> throw IOException("认证失败（HTTP 401）：请检查 WebDAV 用户名和密码")
                        else -> throw IOException("共享房间下载失败（HTTP $code）")
                    }
                }

            ensureRemoteFolderHierarchy(config, includeAttachments = false, sharedRoomCode = safeRoomCode)

            if (remotePayload == null) {
                val roomSnapshot = SharedLedgerCalculator.extractSharedLedgerSnapshot(localFull, ledger.id, now)
                val encoded = encodeSnapshotForUpload(roomSnapshot, config, now).getOrThrow()
                client.newCall(
                    buildRequest(
                        urlStr = roomFileUrl,
                        method = "PUT",
                        config = config,
                        body = encoded.toRequestBody(JSON_MEDIA_TYPE)
                    )
                ).execute().use { resp ->
                    if (resp.code !in 200..299) {
                        throw IOException("共享房间上传失败（HTTP ${resp.code}）")
                    }
                }
                return@runCatching SharedRoomSyncReport(
                    ledgerName = ledger.name,
                    roomCode = safeRoomCode,
                    memberCount = roomSnapshot.ledgerMembers.count { !it.isArchived },
                    transactionCount = roomSnapshot.transactions.size,
                    mergeSummary = SnapshotMergeSummary(),
                    remoteCreatedFresh = true,
                    encrypted = config.isE2eeReady
                )
            }

            val remoteRoom = decodeDownloadedSnapshot(remotePayload, config).getOrThrow()
            val mergeResult = SharedLedgerCalculator.mergeSharedLedgerSnapshot(
                localFull = localFull,
                remoteRoom = remoteRoom,
                ledgerId = ledger.id,
                nowEpochMs = now
            )
            repository.restoreBackupSnapshot(mergeResult.mergedSnapshot)

            val updatedRoom = SharedLedgerCalculator.extractSharedLedgerSnapshot(
                mergeResult.mergedSnapshot,
                ledger.id,
                now
            )
            val encodedRoom = encodeSnapshotForUpload(updatedRoom, config, now).getOrThrow()
            client.newCall(
                buildRequest(
                    urlStr = roomFileUrl,
                    method = "PUT",
                    config = config,
                    body = encodedRoom.toRequestBody(JSON_MEDIA_TYPE)
                )
            ).execute().use { resp ->
                if (resp.code !in 200..299) {
                    throw IOException("共享房间上传失败（HTTP ${resp.code}）")
                }
            }

            SharedRoomSyncReport(
                ledgerName = ledger.name,
                roomCode = safeRoomCode,
                memberCount = updatedRoom.ledgerMembers.count { !it.isArchived },
                transactionCount = updatedRoom.transactions.size,
                mergeSummary = mergeResult.summary,
                remoteCreatedFresh = false,
                encrypted = config.isE2eeReady
            )
        }
    }
}
