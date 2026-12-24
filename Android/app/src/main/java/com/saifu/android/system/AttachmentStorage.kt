package com.saifu.android.system

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import com.saifu.domain.model.AttachmentManifestItem
import com.saifu.domain.model.BackupSnapshot
import com.saifu.domain.usecase.SnapshotMerger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest

class AttachmentStorage(private val context: Context) {

    private val attachmentsDir: File
        get() = File(context.filesDir, "attachments").apply { if (!exists()) mkdirs() }

    /**
     * Resolves a stored attachment reference (either portable `<sha256>.jpg` filename or legacy absolute path)
     * into a local File inside app-private storage (or the legacy absolute File if it exists).
     */
    fun resolveFile(pathOrFileName: String): File {
        val trimmed = pathOrFileName.trim()
        if (trimmed.startsWith("/")) {
            val direct = File(trimmed)
            if (direct.exists()) return direct
        }
        val portableName = File(SnapshotMerger.normalizePortableAttachmentName(trimmed)).name
        return File(attachmentsDir, portableName)
    }

    /**
     * Copies and downscales a picked image URI into app-private storage, named by its content SHA-256
     * (`<sha256>.jpg`) for cross-platform deduplication and WebDAV incremental sync.
     */
    suspend fun importFromUri(uri: Uri, maxDimensionPx: Int = 1600): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, bounds)
            } ?: error("无法读取所选图片")

            val sampleSize = computeInSampleSize(bounds.outWidth, bounds.outHeight, maxDimensionPx)
            val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
            val bitmap = context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, decodeOpts)
            } ?: error("图片解码失败")

            val bytesOut = ByteArrayOutputStream()
            bitmap.compress(Bitmap.CompressFormat.JPEG, 85, bytesOut)
            bitmap.recycle()
            val jpegBytes = bytesOut.toByteArray()
            val hash = sha256Hex(jpegBytes)
            val fileName = "$hash.jpg"
            val destFile = File(attachmentsDir, fileName)
            if (!destFile.exists()) {
                destFile.writeBytes(jpegBytes)
            }
            fileName
        }
    }

    /**
     * Migrates any legacy absolute/non-hashed attachment file to `<sha256>.jpg` and returns the
     * portable filename + manifest item if the file exists locally.
     */
    suspend fun normalizeAndManifest(pathOrFileName: String): Pair<String, AttachmentManifestItem?> =
        withContext(Dispatchers.IO) {
            val file = resolveFile(pathOrFileName)
            if (!file.exists() || !file.isFile) {
                return@withContext SnapshotMerger.normalizePortableAttachmentName(pathOrFileName) to null
            }
            val existingHash = SnapshotMerger.extractAttachmentHash(file.name)
            if (existingHash != null) {
                val portable = "$existingHash.jpg"
                val canonicalFile = File(attachmentsDir, portable)
                if (file.canonicalPath != canonicalFile.canonicalPath && !canonicalFile.exists()) {
                    file.copyTo(canonicalFile, overwrite = false)
                }
                return@withContext portable to AttachmentManifestItem(
                    sha256 = existingHash,
                    fileName = portable,
                    sizeBytes = canonicalFile.length(),
                    updatedAtEpochMs = canonicalFile.lastModified()
                )
            }
            val bytes = file.readBytes()
            val hash = sha256Hex(bytes)
            val portable = "$hash.jpg"
            val dest = File(attachmentsDir, portable)
            if (!dest.exists()) {
                dest.writeBytes(bytes)
            }
            portable to AttachmentManifestItem(
                sha256 = hash,
                fileName = portable,
                sizeBytes = dest.length(),
                updatedAtEpochMs = dest.lastModified()
            )
        }

    /**
     * Prepares a BackupSnapshot with portable `<sha256>.jpg` attachment paths and populated manifest items.
     */
    suspend fun prepareSnapshotWithAttachments(snapshot: BackupSnapshot): BackupSnapshot = withContext(Dispatchers.IO) {
        val manifestByHash = linkedMapOf<String, AttachmentManifestItem>()
        for (existing in snapshot.attachments) {
            manifestByHash[existing.sha256.lowercase()] = existing
        }

        val normalizedTxs = snapshot.transactions.map { tx ->
            if (tx.attachmentPaths.isEmpty()) return@map tx
            val portablePaths = mutableListOf<String>()
            for (path in tx.attachmentPaths) {
                val (portable, item) = normalizeAndManifest(path)
                portablePaths.add(portable)
                if (item != null) {
                    manifestByHash[item.sha256] = item
                }
            }
            tx.copy(attachmentPaths = portablePaths.distinct())
        }

        snapshot.copy(
            transactions = normalizedTxs,
            attachments = manifestByHash.values.sortedBy { it.sha256 }
        )
    }

    suspend fun readAttachmentBytesByHash(hash: String): ByteArray? = withContext(Dispatchers.IO) {
        val normalized = normalizeValidatedHash(hash) ?: return@withContext null
        val file = File(attachmentsDir, "$normalized.jpg")
        if (file.exists() && file.isFile) runCatching { file.readBytes() }.getOrNull() else null
    }

    suspend fun saveDownloadedAttachment(hash: String, bytes: ByteArray): File = withContext(Dispatchers.IO) {
        val normalized = normalizeValidatedHash(hash)
            ?: throw IllegalArgumentException("无效的附件 SHA-256 哈希：$hash")
        val actualHash = sha256Hex(bytes)
        if (actualHash != normalized) {
            throw IllegalArgumentException("附件内容校验失败（期望 $normalized，实际 $actualHash）")
        }
        val dir = attachmentsDir
        val dest = File(dir, "$normalized.jpg")
        val temp = File.createTempFile("dl_", ".tmp", dir)
        try {
            temp.writeBytes(bytes)
            if (dest.exists()) {
                dest.delete()
            }
            if (!temp.renameTo(dest)) {
                temp.copyTo(dest, overwrite = true)
                temp.delete()
            }
        } catch (e: Exception) {
            temp.delete()
            throw e
        }
        dest
    }

    fun hasLocalAttachment(hash: String): Boolean {
        val normalized = normalizeValidatedHash(hash) ?: return false
        val file = File(attachmentsDir, "$normalized.jpg")
        return file.exists() && file.isFile && file.length() > 0L
    }

    suspend fun decodeBitmap(path: String, maxDimensionPx: Int = 1200): Bitmap? = withContext(Dispatchers.IO) {
        runCatching {
            val file = resolveFile(path)
            if (!file.exists()) return@runCatching null
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, bounds)
            val opts = BitmapFactory.Options().apply {
                inSampleSize = computeInSampleSize(bounds.outWidth, bounds.outHeight, maxDimensionPx)
            }
            BitmapFactory.decodeFile(file.absolutePath, opts)
        }.getOrNull()
    }

    fun deleteIfOwned(path: String) {
        runCatching {
            val file = resolveFile(path)
            val ownedPrefix = attachmentsDir.canonicalPath + File.separator
            if (file.exists() && file.canonicalPath.startsWith(ownedPrefix)) {
                file.delete()
            }
        }
    }

    companion object {
        private val SHA256_REGEX = Regex("^[0-9a-fA-F]{64}$")

        fun normalizeValidatedHash(hash: String): String? {
            val trimmed = hash.trim()
            return if (SHA256_REGEX.matches(trimmed)) trimmed.lowercase() else null
        }

        fun sha256Hex(bytes: ByteArray): String {
            val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
            return digest.joinToString("") { "%02x".format(it) }
        }
    }

    private fun computeInSampleSize(width: Int, height: Int, maxDim: Int): Int {
        var sample = 1
        val longest = maxOf(width, height)
        if (longest <= 0) return 1
        while (longest / sample > maxDim) {
            sample *= 2
        }
        return sample.coerceAtLeast(1)
    }
}
