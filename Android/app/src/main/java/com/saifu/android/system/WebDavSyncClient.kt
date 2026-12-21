package com.saifu.android.system

import com.saifu.domain.codec.JsonBackupCodec
import com.saifu.domain.model.BackupSnapshot
import com.saifu.domain.model.SnapshotMergeSummary
import com.saifu.domain.model.WebDavConfig
import com.saifu.domain.repository.SaifuPreferences
import com.saifu.domain.repository.SaifuRepository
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
    val remoteCreatedFresh: Boolean
)

/**
 * WebDAV client built on OkHttp (supports MKCOL, HEAD, GET, PUT, OPTIONS).
 * Phase 4.1:
 * - Reads/writes Schema v4 (`saifu-backup-v4.json`, seamlessly falls back to `saifu-backup-v3.json` for migration)
 * - Performs deterministic LWW + Tombstone incremental merge via `SnapshotMerger`
 * - Incrementally syncs receipt image attachments by SHA-256 hash under `<remoteFolder>/attachments/<sha256>.jpg`
 */
object WebDavSyncClient {

    const val BACKUP_FILE_NAME_V4 = "saifu-backup-v4.json"
    const val BACKUP_FILE_NAME_V3 = "saifu-backup-v3.json"
    private const val ATTACHMENTS_SUBFOLDER = "attachments"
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

    private fun backupFileUrl(config: WebDavConfig, fileName: String = BACKUP_FILE_NAME_V4): String {
        return normalizeFolderUrl(config) + fileName
    }

    private fun attachmentsFolderUrl(config: WebDavConfig): String {
        return normalizeFolderUrl(config) + "$ATTACHMENTS_SUBFOLDER/"
    }

    private fun attachmentFileUrl(config: WebDavConfig, hash: String): String {
        return attachmentsFolderUrl(config) + "${hash.lowercase()}.jpg"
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
            .header("User-Agent", "Saifu-Android/4.1")
            .build()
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

    private fun ensureRemoteFolderHierarchy(config: WebDavConfig, includeAttachments: Boolean = false) {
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
    }

    suspend fun uploadBackupJson(
        config: WebDavConfig,
        rawJson: String,
        fileName: String = BACKUP_FILE_NAME_V4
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
     * Downloads remote snapshot JSON. Checks `saifu-backup-v4.json` first and falls back to `saifu-backup-v3.json`.
     * Returns `null` when neither exists on the remote server (HTTP 404).
     */
    suspend fun downloadRemoteBackupOrNull(config: WebDavConfig): Result<String?> = withContext(Dispatchers.IO) {
        runCatching {
            require(config.isConfigured) { "请先配置 WebDAV 服务器信息" }
            for (name in listOf(BACKUP_FILE_NAME_V4, BACKUP_FILE_NAME_V3)) {
                val request = buildRequest(backupFileUrl(config, name), "GET", config)
                client.newCall(request).execute().use { response ->
                    when (val code = response.code) {
                        in 200..299 -> {
                            return@runCatching response.body?.string()
                                ?: throw IOException("下载失败：服务器返回空内容")
                        }
                        404 -> { /* try legacy file */ }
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
            content ?: throw IOException("云端尚无备份文件（$BACKUP_FILE_NAME_V4 / $BACKUP_FILE_NAME_V3），请先执行同步或上传")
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
     * Full Phase 4.1 bidirectional incremental merge sync:
     * 1) Prepare local Schema v4 snapshot with SHA-256 portable attachment manifest
     * 2) Fetch remote v4/v3 snapshot (if present) and merge with `SnapshotMerger` (LWW + Tombstones + Balance reconciliation)
     * 3) Incrementally upload missing local attachments and download missing remote attachments by SHA-256 hash
     * 4) Persist merged snapshot locally and push merged Schema v4 JSON to WebDAV
     */
    suspend fun syncIncremental(
        config: WebDavConfig,
        repository: SaifuRepository,
        preferences: SaifuPreferences,
        attachmentStorage: AttachmentStorage
    ): Result<WebDavSyncReport> = withContext(Dispatchers.IO) {
        runCatching {
            require(config.isConfigured) { "请先配置 WebDAV 服务器信息" }
            val now = System.currentTimeMillis()
            val startDay = preferences.budgetStartDay.first()
            val rawLocal = repository.createBackupSnapshot(now).copy(budgetStartDay = startDay)
            val localSnapshot = attachmentStorage.prepareSnapshotWithAttachments(rawLocal)

            val remoteJson = downloadRemoteBackupOrNull(config).getOrThrow()
            var uploadedCount = 0
            var downloadedCount = 0

            if (remoteJson == null) {
                // First sync: upload all local attachments + Schema v4 snapshot
                if (config.syncAttachments && localSnapshot.attachments.isNotEmpty()) {
                    for (item in localSnapshot.attachments) {
                        val bytes = attachmentStorage.readAttachmentBytesByHash(item.sha256) ?: continue
                        val uploaded = uploadAttachmentBytes(config, item.sha256, bytes).getOrDefault(false)
                        if (uploaded) uploadedCount++
                    }
                }
                val encoded = JsonBackupCodec.encode(localSnapshot)
                uploadBackupJson(config, encoded, BACKUP_FILE_NAME_V4).getOrThrow()
                preferences.updateWebDavLastSync(now)
                return@runCatching WebDavSyncReport(
                    mergedTransactionCount = localSnapshot.transactions.size,
                    mergeSummary = SnapshotMergeSummary(),
                    uploadedAttachments = uploadedCount,
                    downloadedAttachments = 0,
                    remoteCreatedFresh = true
                )
            }

            val remoteSnapshot: BackupSnapshot = JsonBackupCodec.decode(remoteJson).getOrThrow()
            val mergeResult = SnapshotMerger.merge(local = localSnapshot, remote = remoteSnapshot, nowEpochMs = now)
            val merged = mergeResult.mergedSnapshot
            val summary = mergeResult.summary

            if (config.syncAttachments) {
                // Upload attachments missing on remote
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

                // Download attachments missing locally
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

            // Persist merged snapshot locally and push merged Schema v4 JSON to remote
            repository.restoreBackupSnapshot(merged)
            preferences.setBudgetStartDay(merged.budgetStartDay)

            val encodedMerged = JsonBackupCodec.encode(merged)
            uploadBackupJson(config, encodedMerged, BACKUP_FILE_NAME_V4).getOrThrow()
            preferences.updateWebDavLastSync(now)

            WebDavSyncReport(
                mergedTransactionCount = merged.transactions.size,
                mergeSummary = summary,
                uploadedAttachments = uploadedCount,
                downloadedAttachments = downloadedCount,
                remoteCreatedFresh = false
            )
        }
    }
}
