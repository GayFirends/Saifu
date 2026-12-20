package com.saifu.android.system

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

class AttachmentStorage(private val context: Context) {

    private val attachmentsDir: File
        get() = File(context.filesDir, "attachments").apply { if (!exists()) mkdirs() }

    /**
     * Copies and downscales a picked image URI into app-private storage, returning its absolute file path.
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

            val destFile = File(attachmentsDir, "receipt_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(8)}.jpg")
            FileOutputStream(destFile).use { out ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, 85, out)
            }
            bitmap.recycle()
            destFile.absolutePath
        }
    }

    suspend fun decodeBitmap(path: String, maxDimensionPx: Int = 1200): Bitmap? = withContext(Dispatchers.IO) {
        runCatching {
            val file = File(path)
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
            val file = File(path)
            if (file.exists() && file.canonicalPath.startsWith(attachmentsDir.canonicalPath)) {
                file.delete()
            }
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
