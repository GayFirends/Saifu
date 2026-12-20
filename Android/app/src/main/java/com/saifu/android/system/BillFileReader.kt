package com.saifu.android.system

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

/**
 * Reads CSV files from Android SAF URIs, automatically decoding UTF-8 (WeChat Pay)
 * or falling back to GB18030/GBK (Alipay CSV exports) cleanly without mojibake.
 */
object BillFileReader {

    suspend fun readCsvText(context: Context, uri: Uri): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                ?: error("无法读取所选文件")
            decodeSmart(bytes)
        }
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

        // Fallback to GB18030 / GBK (standard for Alipay CSV exports)
        val gbk = runCatching { Charset.forName("GB18030") }.getOrElse { Charset.forName("GBK") }
        return String(bytes, gbk)
    }
}
