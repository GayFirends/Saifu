package com.saifu.android.system

import com.saifu.domain.model.WebDavConfig
import kotlinx.coroutines.Dispatchers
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

/**
 * WebDAV client built on OkHttp (supports WebDAV methods such as MKCOL).
 * Supports Basic Auth, remote folder creation (MKCOL), connection verification,
 * JSON backup upload (PUT), and download (GET).
 */
object WebDavSyncClient {

    private const val BACKUP_FILE_NAME = "saifu-backup-v3.json"
    private const val CONNECT_TIMEOUT_SEC = 12L
    private const val READ_TIMEOUT_SEC = 20L
    private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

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

    private fun backupFileUrl(config: WebDavConfig): String {
        return normalizeFolderUrl(config) + BACKUP_FILE_NAME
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
            .header("User-Agent", "Saifu-Android/2.0")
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

    private fun ensureRemoteFolder(config: WebDavConfig) {
        val folder = config.remoteFolder.trim().trim('/')
        if (folder.isEmpty()) return
        val folderUrl = normalizeFolderUrl(config)
        val request = buildRequest(folderUrl, "MKCOL", config)
        client.newCall(request).execute().use { response ->
            val code = response.code
            // 201 Created, 405 Method Not Allowed (already exists), 301/302/200 are all acceptable
            if (code !in listOf(200, 201, 204, 301, 302, 405)) {
                if (code == 401) throw IOException("认证失败（HTTP 401）：请检查 WebDAV 用户名和密码")
            }
        }
    }

    suspend fun uploadBackupJson(config: WebDavConfig, rawJson: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            require(config.isConfigured) { "请先配置 WebDAV 服务器信息" }
            ensureRemoteFolder(config)
            val fileUrl = backupFileUrl(config)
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

    suspend fun downloadBackupJson(config: WebDavConfig): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            require(config.isConfigured) { "请先配置 WebDAV 服务器信息" }
            val fileUrl = backupFileUrl(config)
            val request = buildRequest(fileUrl, "GET", config)
            client.newCall(request).execute().use { response ->
                val code = response.code
                when (code) {
                    in 200..299 -> response.body?.string() ?: throw IOException("下载失败：服务器返回空内容")
                    401 -> throw IOException("认证失败（HTTP 401）：请检查用户名和密码")
                    404 -> throw IOException("云端尚无备份文件（$BACKUP_FILE_NAME），请先执行上传")
                    else -> throw IOException("下载失败（HTTP $code）")
                }
            }
        }
    }
}
