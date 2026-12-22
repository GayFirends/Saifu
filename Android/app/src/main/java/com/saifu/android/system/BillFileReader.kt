package com.saifu.android.system

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Reads CSV files (UTF-8 / GB18030 / GBK) and Bank Statement PDFs (via PdfRenderer + on-device ML Kit OCR)
 * from Android SAF URIs completely offline.
 */
object BillFileReader {

    suspend fun readCsvText(context: Context, uri: Uri): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                ?: error("无法读取所选文件")
            decodeSmart(bytes)
        }
    }

    /**
     * Renders each PDF page onto an opaque white Bitmap and runs on-device ML Kit OCR
     * to extract text lines in horizontal reading order (supports both digital & scanned PDFs).
     */
    suspend fun readBankPdfText(
        context: Context,
        uri: Uri,
        ocrService: ReceiptOcrService,
        maxPages: Int = 20
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val pfd = context.contentResolver.openFileDescriptor(uri, "r")
                ?: error("无法打开所选 PDF 文件")
            val pageTexts = mutableListOf<String>()
            pfd.use { descriptor ->
                PdfRenderer(descriptor).use { renderer ->
                    val pagesToRead = min(renderer.pageCount, maxPages)
                    if (pagesToRead <= 0) error("PDF 文件不包含任何页面")

                    for (index in 0 until pagesToRead) {
                        renderer.openPage(index).use { page ->
                            val targetWidth = (page.width * 2.2f).roundToInt().coerceIn(900, 2200)
                            val scale = targetWidth.toFloat() / page.width.coerceAtLeast(1).toFloat()
                            val targetHeight = (page.height * scale).roundToInt().coerceIn(900, 3200)

                            val bitmap = Bitmap.createBitmap(targetWidth, targetHeight, Bitmap.Config.ARGB_8888)
                            try {
                                Canvas(bitmap).drawColor(Color.WHITE)
                                page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                                val recognized = ocrService.recognizeTextFromBitmap(bitmap).getOrDefault("")
                                if (recognized.isNotBlank()) {
                                    pageTexts.add(recognized)
                                }
                            } finally {
                                bitmap.recycle()
                            }
                        }
                    }
                }
            }
            val joined = pageTexts.joinToString("\n").trim()
            if (joined.isEmpty()) error("未能从 PDF 中提取到文字内容")
            joined
        }
    }

    fun getDisplayName(context: Context, uri: Uri): String {
        return runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        }.getOrNull().orEmpty()
    }

    fun isPdfUri(context: Context, uri: Uri): Boolean {
        val mime = context.contentResolver.getType(uri).orEmpty().lowercase()
        if (mime.contains("pdf")) return true
        val name = getDisplayName(context, uri).lowercase()
        return name.endsWith(".pdf")
    }

    fun decodeSmart(bytes: ByteArray): String {
        // UTF-8 BOM
        if (bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()) {
            return String(bytes, Charsets.UTF_8)
        }
        // Try strict UTF-8 decoding first
        val utf8Result = runCatching {
            val decoder = Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
            decoder.decode(java.nio.ByteBuffer.wrap(bytes)).toString()
        }.getOrNull()
        if (utf8Result != null) return utf8Result

        // Fallback to GB18030 / GBK (standard for Alipay and Chinese bank CSV exports)
        val gbk = runCatching { Charset.forName("GB18030") }.getOrElse { Charset.forName("GBK") }
        return String(bytes, gbk)
    }
}
