package com.saifu.android.system

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.core.content.FileProvider
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * 100% on-device OCR service backed by Google ML Kit Chinese + Latin Text Recognition.
 * Processes receipt photos, payment screenshots, and rendered bank PDF pages locally
 * with zero network upload.
 */
class ReceiptOcrService(private val context: Context) {

    private val recognizer by lazy {
        TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())
    }

    /**
     * Creates a temporary FileProvider URI under `cacheDir/ocr_captures/` for system camera capture.
     */
    fun createTempCameraCaptureUri(): Uri {
        val dir = File(context.cacheDir, "ocr_captures").apply { if (!exists()) mkdirs() }
        // Keep cache tidy by pruning stale captures older than 2 hours
        val cutoff = System.currentTimeMillis() - 2 * 60 * 60 * 1000L
        dir.listFiles()?.forEach { file ->
            if (file.lastModified() < cutoff) {
                runCatching { file.delete() }
            }
        }
        val captureFile = File(dir, "receipt_${UUID.randomUUID()}.jpg")
        return FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            captureFile
        )
    }

    /**
     * Runs on-device ML Kit OCR on an image URI (camera photo or gallery image)
     * and returns recognized lines sorted in natural top-to-bottom visual order.
     */
    suspend fun recognizeTextFromUri(uri: Uri): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val image = InputImage.fromFilePath(context, uri)
            val visionText = processInputImage(image)
            formatVisionTextInReadingOrder(visionText)
        }
    }

    /**
     * Runs on-device ML Kit OCR on a Bitmap (e.g. a rendered PDF page from PdfRenderer).
     */
    suspend fun recognizeTextFromBitmap(bitmap: Bitmap, rotationDegrees: Int = 0): Result<String> =
        withContext(Dispatchers.IO) {
            runCatching {
                val image = InputImage.fromBitmap(bitmap, rotationDegrees)
                val visionText = processInputImage(image)
                formatVisionTextInReadingOrder(visionText)
            }
        }

    private suspend fun processInputImage(image: InputImage): Text =
        suspendCancellableCoroutine { cont ->
            recognizer.process(image)
                .addOnSuccessListener { result ->
                    if (cont.isActive) cont.resume(result)
                }
                .addOnFailureListener { error ->
                    if (cont.isActive) cont.resumeWithException(error)
                }
        }

    /**
     * Groups ML Kit text lines that sit on roughly the same horizontal row (useful for receipts
     * and bank statements where label + amount appear on left & right columns of the same row),
     * then emits rows in top-to-bottom reading order.
     */
    private fun formatVisionTextInReadingOrder(visionText: Text): String {
        val allLines = visionText.textBlocks.flatMap { it.lines }
        if (allLines.isEmpty()) return visionText.text.trim()

        data class PositionedLine(
            val text: String,
            val top: Int,
            val centerY: Int,
            val left: Int,
            val height: Int
        )

        val positioned = allLines.mapNotNull { line ->
            val txt = line.text.trim()
            if (txt.isEmpty()) return@mapNotNull null
            val box = line.boundingBox
            PositionedLine(
                text = txt,
                top = box?.top ?: 0,
                centerY = box?.centerY() ?: 0,
                left = box?.left ?: 0,
                height = (box?.height() ?: 20).coerceAtLeast(10)
            )
        }.sortedWith(compareBy<PositionedLine> { it.centerY }.thenBy { it.left })

        if (positioned.isEmpty()) return visionText.text.trim()

        val rows = mutableListOf<MutableList<PositionedLine>>()
        for (item in positioned) {
            val targetRow = rows.lastOrNull()?.takeIf { row ->
                val avgY = row.map { it.centerY }.average()
                val avgH = row.map { it.height }.average().coerceAtLeast(12.0)
                kotlin.math.abs(item.centerY - avgY) <= avgH * 0.65
            }
            if (targetRow != null) {
                targetRow.add(item)
            } else {
                rows.add(mutableListOf(item))
            }
        }

        return rows.joinToString("\n") { row ->
            row.sortedBy { it.left }.joinToString(" ") { it.text }
        }
    }
}
