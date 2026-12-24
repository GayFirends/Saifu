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
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.Credentials
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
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
    private val OCTET_STREAM_MEDIA_TYPE = "application/octet-stream".toMediaType()

    private val syncMutex = Mutex()

    suspend fun <T> withSyncLock(block: suspend () -> T): T = syncMutex.withLock { block() }

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(CONNECT_TIMEOUT_SEC, TimeUnit.SECONDS)
            .readTimeout(READ_TIMEOUT_SEC, TimeUnit.SECONDS)
            .writeTimeout(READ_TIMEOUT_SEC, TimeUnit.SECONDS)
            .build()
    }

    internal fun buildDavUrl(
        config: WebDavConfig,
        extraSegments: List<String> = emptyList(),
        trailingSlash: Boolean = false
    ): HttpUrl {
        val parsed = config.serverUrl.trim().trimEnd('/').toHttpUrlOrNull()
            ?: throw IllegalArgumentException("无效的 WebDAV 服务器地址：${config.serverUrl}")
        val builder = parsed.newBuilder()
        val folderSegments = config.remoteFolder.trim()
            .split('/')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        val allSegments = folderSegments + extraSegments.filter { it.isNotEmpty() }
        for (seg in allSegments) {
            builder.addPathSegment(seg)
        }
        val built = builder.build()
        return if (trailingSlash && !built.encodedPath.endsWith("/")) {
            built.newBuilder().addPathSegment("").build()
        } else {
            built
        }
    }

    private fun serverRootUrl(config: WebDavConfig): HttpUrl {
        val parsed = config.serverUrl.trim().trimEnd('/').toHttpUrlOrNull()
            ?: throw IllegalArgumentException("无效的 WebDAV 服务器地址：${config.serverUrl}")
        return if (parsed.encodedPath.endsWith("/")) {
            parsed
        } else {
            parsed.newBuilder().addPathSegment("").build()
        }
    }

    private fun backupFileUrl(config: WebDavConfig, fileName: String = BACKUP_FILE_NAME_V5): HttpUrl {
        return buildDavUrl(config, extraSegments = listOf(fileName), trailingSlash = false)
    }

    private fun attachmentFileUrl(config: WebDavConfig, hash: String, encrypted: Boolean): HttpUrl {
        val normalized = AttachmentStorage.normalizeValidatedHash(hash)
            ?: throw IllegalArgumentException("无效的附件哈希：$hash")
        val suffix = if (encrypted) ".jpg.enc" else ".jpg"
        return buildDavUrl(
            config = config,
            extraSegments = listOf(ATTACHMENTS_SUBFOLDER, "$normalized$suffix"),
            trailingSlash = false
        )
    }

    private fun sanitizeRoomCode(roomCode: String): String {
        val cleaned = roomCode.trim()
            .replace(Regex("[^a-zA-Z0-9_-]"), "-")
            .trim('-')
        require(cleaned.isNotEmpty()) { "请先为共享账本设置有效的房间码（字母、数字或连字符）" }
        return cleaned
    }

    private fun sharedRoomFileUrl(config: WebDavConfig, roomCode: String): HttpUrl {
        val safeCode = sanitizeRoomCode(roomCode)
        return buildDavUrl(
            config = config,
            extraSegments = listOf(SHARED_SUBFOLDER, safeCode, SHARED_ROOM_FILE_NAME_V5),
            trailingSlash = false
        )
    }

    private fun buildRequest(
        url: HttpUrl,
        method: String,
        config: WebDavConfig,
        body: RequestBody? = null,
        extraHeaders: Map<String, String> = emptyMap()
    ): Request {
        val builder = Request.Builder()
            .url(url)
            .method(method, body)
            .header("Authorization", Credentials.basic(config.username, config.password, StandardCharsets.UTF_8))
            .header("User-Agent", "Saifu-Android/5.0")
        for ((k, v) in extraHeaders) {
            builder.header(k, v)
        }
        return builder.build()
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
            val rootUrl = serverRootUrl(config)
            val optionsReq = buildRequest(rootUrl, "OPTIONS", config)
            val optionsCode = client.newCall(optionsReq).execute().use { it.code }
            when (optionsCode) {
                in 200..299 -> "连接成功（HTTP $optionsCode）"
                405 -> {
                    val propfindReq = buildRequest(
                        url = rootUrl,
                        method = "PROPFIND",
                        config = config,
                        extraHeaders = mapOf("Depth" to "0")
                    )
                    client.newCall(propfindReq).execute().use { resp ->
                        when (val code = resp.code) {
                            in 200..299 -> "连接成功（PROPFIND HTTP $code）"
                            401 -> throw IOException("认证失败（HTTP 401）：请检查用户名或应用专用密码")
                            403 -> throw IOException("无访问权限（HTTP 403）：请检查 WebDAV 路径权限")
                            404 -> throw IOException("地址不存在（HTTP 404）：请检查服务器 URL")
                            else -> throw IOException("目标地址不支持 WebDAV（OPTIONS 405 / PROPFIND HTTP $code）")
                        }
                    }
                }
                401 -> throw IOException("认证失败（HTTP 401）：请检查用户名或应用专用密码")
                403 -> throw IOException("无访问权限（HTTP 403）：请检查 WebDAV 路径权限")
                404 -> throw IOException("地址不存在（HTTP 404）：请检查服务器 URL")
                else -> throw IOException("服务器返回异常状态码：HTTP $optionsCode")
            }
        }
    }

    private fun ensureRemoteDirUrl(config: WebDavConfig, dirUrl: HttpUrl) {
        val request = buildRequest(dirUrl, "MKCOL", config)
        client.newCall(request).execute().use { response ->
            when (val code = response.code) {
                200, 201, 204, 301, 302, 405 -> Unit
                401 -> throw IOException("认证失败（HTTP 401）：请检查 WebDAV 用户名和密码")
                403 -> throw IOException("无目录创建权限（HTTP 403）：请检查 WebDAV 路径权限")
                409 -> throw IOException("远端父目录不存在（HTTP 409）：请检查 WebDAV 服务器路径配置")
                else -> throw IOException("创建远端目录失败（HTTP $code）")
            }
        }
    }

    private fun ensureRemoteFolderHierarchy(
        config: WebDavConfig,
        includeAttachments: Boolean = false,
        sharedRoomCode: String? = null
    ) {
        val baseParsed = config.serverUrl.trim().trimEnd('/').toHttpUrlOrNull()
            ?: throw IllegalArgumentException("无效的 WebDAV 服务器地址：${config.serverUrl}")
        val segments = config.remoteFolder.trim().split('/').map { it.trim() }.filter { it.isNotEmpty() }
        val accumulated = mutableListOf<String>()
        for (seg in segments) {
            accumulated.add(seg)
            ensureRemoteDirUrl(config, buildDirUrlFromBase(baseParsed, accumulated))
        }
        if (includeAttachments) {
            ensureRemoteDirUrl(config, buildDirUrlFromBase(baseParsed, accumulated + ATTACHMENTS_SUBFOLDER))
        }
        if (!sharedRoomCode.isNullOrBlank()) {
            val safe = sanitizeRoomCode(sharedRoomCode)
            ensureRemoteDirUrl(config, buildDirUrlFromBase(baseParsed, accumulated + SHARED_SUBFOLDER))
            ensureRemoteDirUrl(config, buildDirUrlFromBase(baseParsed, accumulated + listOf(SHARED_SUBFOLDER, safe)))
        }
    }

    private fun buildDirUrlFromBase(baseParsed: HttpUrl, segments: List<String>): HttpUrl {
        val builder = baseParsed.newBuilder()
        for (seg in segments) {
            builder.addPathSegment(seg)
        }
        val built = builder.build()
        return if (built.encodedPath.endsWith("/")) {
            built
        } else {
            built.newBuilder().addPathSegment("").build()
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
                url = fileUrl,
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

    private fun remoteAttachmentExists(config: WebDavConfig, hash: String, encrypted: Boolean): Boolean {
        val req = buildRequest(attachmentFileUrl(config, hash, encrypted), "HEAD", config)
        return client.newCall(req).execute().use { resp ->
            when (val code = resp.code) {
                in 200..299 -> true
                404 -> false
                401 -> throw IOException("认证失败（HTTP 401）：请检查用户名和密码")
                403 -> throw IOException("无附件访问权限（HTTP 403）")
                else -> throw IOException("检查远端附件失败（HTTP $code）")
            }
        }
    }

    suspend fun uploadAttachmentBytes(
        config: WebDavConfig,
        hash: String,
        bytes: ByteArray,
        ensureDir: Boolean = true
    ): Result<Boolean> = withContext(Dispatchers.IO) {
        runCatching {
            if (ensureDir) {
                ensureRemoteFolderHierarchy(config, includeAttachments = true)
            }
            val encrypt = config.e2eeEnabled
            if (encrypt) {
                require(config.isE2eeReady) { "已启用端到端加密（E2EE），请填写至少 6 位加密口令" }
            }
            if (remoteAttachmentExists(config, hash, encrypted = encrypt)) return@runCatching false
            val payloadBytes = if (encrypt) {
                SnapshotCryptoCodec.encryptBytes(bytes, config.e2eePassphrase).getOrThrow()
            } else {
                bytes
            }
            val mediaType = if (encrypt) OCTET_STREAM_MEDIA_TYPE else JPEG_MEDIA_TYPE
            val req = buildRequest(
                url = attachmentFileUrl(config, hash, encrypted = encrypt),
                method = "PUT",
                config = config,
                body = payloadBytes.toRequestBody(mediaType)
            )
            client.newCall(req).execute().use { resp ->
                if (resp.code !in 200..299) {
                    throw IOException("附件上传失败（HTTP ${resp.code}）")
                }
            }
            true
        }
    }

    private fun fetchAttachmentRawOrNull(config: WebDavConfig, hash: String, encrypted: Boolean): ByteArray? {
        val req = buildRequest(attachmentFileUrl(config, hash, encrypted), "GET", config)
        return client.newCall(req).execute().use { resp ->
            when (resp.code) {
                in 200..299 -> resp.body?.bytes() ?: throw IOException("附件下载失败：服务器返回空内容")
                404 -> null
                401 -> throw IOException("认证失败（HTTP 401）：请检查用户名和密码")
                else -> throw IOException("附件下载失败（HTTP ${resp.code}）")
            }
        }
    }

    suspend fun downloadAttachmentBytes(config: WebDavConfig, hash: String): Result<ByteArray?> =
        withContext(Dispatchers.IO) {
            runCatching {
                val passphrase = config.e2eePassphrase.ifEmpty { null }
                if (config.e2eeEnabled) {
                    val encBytes = fetchAttachmentRawOrNull(config, hash, encrypted = true)
                    if (encBytes != null) {
                        val secret = passphrase
                            ?: throw IllegalArgumentException("已启用端到端加密（E2EE），请填写加密口令以解密附件")
                        return@runCatching SnapshotCryptoCodec.decryptBytes(encBytes, secret).getOrThrow()
                    }
                    // Fallback to legacy unencrypted .jpg when migrating an existing remote
                    val plainBytes = fetchAttachmentRawOrNull(config, hash, encrypted = false) ?: return@runCatching null
                    if (SnapshotCryptoCodec.isEncryptedBinary(plainBytes)) {
                        val secret = passphrase
                            ?: throw IllegalArgumentException("远端附件已加密，请先输入端到端加密口令")
                        SnapshotCryptoCodec.decryptBytes(plainBytes, secret).getOrThrow()
                    } else {
                        plainBytes
                    }
                } else {
                    val plainBytes = fetchAttachmentRawOrNull(config, hash, encrypted = false)
                    if (plainBytes != null) {
                        if (SnapshotCryptoCodec.isEncryptedBinary(plainBytes)) {
                            throw IllegalArgumentException("远端附件已启用端到端加密，请开启 E2EE 并填写加密口令")
                        }
                        return@runCatching plainBytes
                    }
                    val encBytes = fetchAttachmentRawOrNull(config, hash, encrypted = true)
                    if (encBytes != null) {
                        throw IllegalArgumentException("远端附件已启用端到端加密，请开启 E2EE 并填写加密口令")
                    }
                    null
                }
            }
        }

    /**
     * Full Phase 5 bidirectional incremental merge sync with optional E2EE (serialized via [syncMutex]):
     * 1) Fetch remote v5/v4/v3 snapshot (decrypting if encrypted envelope)
     * 2) Read fresh local Schema v5 snapshot with SHA-256 portable attachment manifest (avoiding clobbering edits made during network I/O)
     * 3) Merge via `SnapshotMerger` and incrementally sync receipt attachments (E2EE `.jpg.enc` when enabled)
     * 4) Persist merged snapshot locally and push merged (optionally E2EE-encrypted) Schema v5 JSON to WebDAV
     */
    suspend fun syncIncremental(
        config: WebDavConfig,
        repository: SaifuRepository,
        preferences: SaifuPreferences,
        attachmentStorage: AttachmentStorage
    ): Result<WebDavSyncReport> = syncMutex.withLock {
        withContext(Dispatchers.IO) {
            runCatching {
                require(config.isConfigured) { "请先配置 WebDAV 服务器信息" }
                if (config.e2eeEnabled) {
                    require(config.isE2eeReady) {
                        "已启用端到端加密（E2EE），请填写至少 6 位加密口令"
                    }
                }

                val remotePayload = downloadRemoteBackupOrNull(config).getOrThrow()
                val now = System.currentTimeMillis()
                val startDay = preferences.budgetStartDay.first()
                val rawLocal = repository.createBackupSnapshot(now).copy(budgetStartDay = startDay)
                val localSnapshot = attachmentStorage.prepareSnapshotWithAttachments(rawLocal)

                var uploadedCount = 0
                var downloadedCount = 0

                if (remotePayload == null) {
                    if (config.syncAttachments && localSnapshot.attachments.isNotEmpty()) {
                        ensureRemoteFolderHierarchy(config, includeAttachments = true)
                        for (item in localSnapshot.attachments) {
                            val bytes = attachmentStorage.readAttachmentBytesByHash(item.sha256) ?: continue
                            val uploaded = uploadAttachmentBytes(config, item.sha256, bytes, ensureDir = false).getOrThrow()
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
                    if (uploadTargets.isNotEmpty()) {
                        ensureRemoteFolderHierarchy(config, includeAttachments = true)
                        for (hash in uploadTargets) {
                            val bytes = attachmentStorage.readAttachmentBytesByHash(hash) ?: continue
                            val uploaded = uploadAttachmentBytes(config, hash, bytes, ensureDir = false).getOrThrow()
                            if (uploaded) uploadedCount++
                        }
                    }

                    val allReferencedHashes = merged.transactions
                        .flatMap { it.attachmentPaths }
                        .mapNotNull { SnapshotMerger.extractAttachmentHash(it) }
                        .toSet()
                    val downloadTargets = summary.requiredDownloadAttachmentHashes + allReferencedHashes.filter {
                        !attachmentStorage.hasLocalAttachment(it)
                    }
                    for (hash in downloadTargets) {
                        val bytes = downloadAttachmentBytes(config, hash).getOrThrow() ?: continue
                        attachmentStorage.saveDownloadedAttachment(hash, bytes)
                        downloadedCount++
                    }
                }

                // Re-read fresh local snapshot right before local restore in case user edited while attachments transferred
                val commitNow = System.currentTimeMillis()
                val latestStartDay = preferences.budgetStartDay.first()
                val latestLocal = attachmentStorage.prepareSnapshotWithAttachments(
                    repository.createBackupSnapshot(commitNow).copy(budgetStartDay = latestStartDay)
                )
                val finalMerge = SnapshotMerger.merge(local = latestLocal, remote = merged, nowEpochMs = commitNow)
                val finalSnapshot = finalMerge.mergedSnapshot

                repository.restoreBackupSnapshot(finalSnapshot)
                preferences.setBudgetStartDay(finalSnapshot.budgetStartDay)

                val encodedMerged = encodeSnapshotForUpload(finalSnapshot, config, commitNow).getOrThrow()
                uploadBackupJson(config, encodedMerged, BACKUP_FILE_NAME_V5).getOrThrow()
                preferences.updateWebDavLastSync(commitNow)

                WebDavSyncReport(
                    mergedTransactionCount = finalSnapshot.transactions.size,
                    mergeSummary = summary,
                    uploadedAttachments = uploadedCount,
                    downloadedAttachments = downloadedCount,
                    remoteCreatedFresh = false,
                    encrypted = config.isE2eeReady
                )
            }
        }
    }

    /**
     * Phase 5: Isolated Shared Ledger Room Sync over WebDAV (`<remoteFolder>/shared/<roomCode>/saifu-shared-v5.json`).
     * Serialized via [syncMutex]; reads fresh local DB state after network download so concurrent local edits are preserved.
     */
    suspend fun syncSharedLedgerRoom(
        config: WebDavConfig,
        ledger: Ledger,
        repository: SaifuRepository,
        preferences: SaifuPreferences
    ): Result<SharedRoomSyncReport> = syncMutex.withLock {
        withContext(Dispatchers.IO) {
            runCatching {
                require(config.isConfigured) { "请先在设置中配置 WebDAV 服务器信息" }
                require(ledger.isShared) { "当前账本未开启共享模式" }
                val safeRoomCode = sanitizeRoomCode(ledger.sharedRoomCode.orEmpty())
                if (config.e2eeEnabled) {
                    require(config.isE2eeReady) {
                        "已启用端到端加密（E2EE），请填写至少 6 位加密口令"
                    }
                }

                val roomFileUrl = sharedRoomFileUrl(config, safeRoomCode)

                // 1. Download remote room snapshot if present BEFORE snapshotting local DB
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

                val now = System.currentTimeMillis()
                val startDay = preferences.budgetStartDay.first()
                val localFull = repository.createBackupSnapshot(now).copy(budgetStartDay = startDay)

                if (remotePayload == null) {
                    val roomSnapshot = SharedLedgerCalculator.extractSharedLedgerSnapshot(localFull, ledger.id, now)
                    val encoded = encodeSnapshotForUpload(roomSnapshot, config, now).getOrThrow()
                    client.newCall(
                        buildRequest(
                            url = roomFileUrl,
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
                        url = roomFileUrl,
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
}
