package com.saifu.domain.util

import kotlin.math.abs

object MoneyFormatter {

    fun formatCents(
        cents: Long,
        currencySymbol: String = "¥",
        showPlus: Boolean = false
    ): String {
        val sign = when {
            cents < 0L -> "-"
            cents > 0L && showPlus -> "+"
            else -> ""
        }
        val absVal = abs(cents)
        val yuan = absVal / 100L
        val fen = absVal % 100L
        val yuanGrouped = groupThousands(yuan)
        val fenPadded = fen.toString().padStart(2, '0')
        return "$sign$currencySymbol$yuanGrouped.$fenPadded"
    }

    fun formatPlainYuan(cents: Long): String {
        val sign = if (cents < 0L) "-" else ""
        val absVal = abs(cents)
        val yuan = absVal / 100L
        val fen = absVal % 100L
        return "$sign$yuan.${fen.toString().padStart(2, '0')}"
    }

    fun formatEditableYuan(cents: Long): String {
        val absVal = abs(cents)
        val yuan = absVal / 100L
        val fen = absVal % 100L
        return when {
            fen == 0L -> yuan.toString()
            fen % 10L == 0L -> "$yuan.${fen / 10L}"
            else -> "$yuan.${fen.toString().padStart(2, '0')}"
        }
    }

    fun formatCompact(cents: Long): String {
        val absVal = abs(cents)
        val sign = if (cents < 0L) "-" else ""
        return when {
            absVal >= 100_000_000L -> {
                val wan = absVal / 1_000_000.0
                "$sign${"%.1f".format(wan)}万"
            }
            absVal >= 1_000_000L -> {
                val k = absVal / 100_000.0
                "$sign${"%.1f".format(k)}k"
            }
            absVal % 100L == 0L -> "$sign${absVal / 100L}"
            else -> "$sign${absVal / 100L}.${(absVal % 100L).toString().padStart(2, '0')}"
        }
    }

    fun parseYuanToCents(raw: String): Long? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        val negative = trimmed.startsWith("-")
        val unsigned = if (negative || trimmed.startsWith("+")) trimmed.substring(1) else trimmed
        if (unsigned.isEmpty()) return null

        val parts = unsigned.split('.')
        if (parts.size > 2) return null

        val intPartStr = parts[0]
        if (intPartStr.isEmpty() || !intPartStr.all { it.isDigit() }) return null
        if (intPartStr.length > 10) return null // Prevent Long overflow (max ~99B yuan)

        val fracPartStr = if (parts.size == 2) parts[1] else ""
        if (fracPartStr.length > 2 || !fracPartStr.all { it.isDigit() }) return null

        val yuan = intPartStr.toLongOrNull() ?: return null
        val fen = when (fracPartStr.length) {
            0 -> 0L
            1 -> fracPartStr.toLong() * 10L
            2 -> fracPartStr.toLong()
            else -> return null
        }
        val total = yuan * 100L + fen
        return if (negative) -total else total
    }

    private fun groupThousands(value: Long): String {
        val str = value.toString()
        if (str.length <= 3) return str
        val sb = StringBuilder(str.length + str.length / 3)
        val firstGroup = str.length % 3
        if (firstGroup > 0) {
            sb.append(str, 0, firstGroup)
            if (str.length > firstGroup) sb.append(',')
        }
        var i = firstGroup
        while (i < str.length) {
            sb.append(str, i, i + 3)
            i += 3
            if (i < str.length) sb.append(',')
        }
        return sb.toString()
    }
}
