package com.saifu.domain.util

import com.saifu.domain.model.CurrencyRate
import kotlin.math.abs
import kotlin.math.roundToLong

object CurrencyConverter {

    const val DEFAULT_CURRENCY = "CNY"

    fun defaultCurrencies(nowEpochMs: Long = 0L): List<CurrencyRate> = listOf(
        CurrencyRate("CNY", "人民币", "¥", 1.0, nowEpochMs),
        CurrencyRate("USD", "美元", "$", 7.25, nowEpochMs),
        CurrencyRate("HKD", "港币", "HK$", 0.93, nowEpochMs),
        CurrencyRate("JPY", "日元", "JP¥", 0.048, nowEpochMs),
        CurrencyRate("EUR", "欧元", "€", 7.85, nowEpochMs),
        CurrencyRate("GBP", "英镑", "£", 9.15, nowEpochMs),
        CurrencyRate("SGD", "新加坡元", "S$", 5.40, nowEpochMs),
        CurrencyRate("AUD", "澳元", "A$", 4.75, nowEpochMs),
        CurrencyRate("CAD", "加元", "C$", 5.20, nowEpochMs),
        CurrencyRate("KRW", "韩元", "₩", 0.0052, nowEpochMs),
        CurrencyRate("TWD", "新台币", "NT$", 0.225, nowEpochMs)
    )

    private val fallbackRateMap: Map<String, CurrencyRate> =
        defaultCurrencies().associateBy { it.currencyCode }

    fun rateToCny(currencyCode: String, rates: Map<String, CurrencyRate> = emptyMap()): Double {
        val code = currencyCode.uppercase()
        if (code == DEFAULT_CURRENCY) return 1.0
        return rates[code]?.rateToCny?.takeIf { it > 0.0 }
            ?: fallbackRateMap[code]?.rateToCny
            ?: 1.0
    }

    fun convertCents(
        amountCents: Long,
        fromCurrency: String,
        toCurrency: String,
        rates: Map<String, CurrencyRate> = emptyMap()
    ): Long {
        val from = fromCurrency.uppercase()
        val to = toCurrency.uppercase()
        if (from == to || amountCents == 0L) return amountCents
        val fromToCny = rateToCny(from, rates)
        val toToCny = rateToCny(to, rates)
        if (toToCny <= 0.0) return amountCents
        val raw = amountCents.toDouble() * fromToCny / toToCny
        if (!raw.isFinite()) return amountCents
        val magnitude = abs(raw).roundToLong()
        return if (raw < 0.0) -magnitude else magnitude
    }

    fun symbolFor(currencyCode: String, rates: Map<String, CurrencyRate> = emptyMap()): String {
        val code = currencyCode.uppercase()
        return rates[code]?.symbol ?: fallbackRateMap[code]?.symbol ?: "$code "
    }

    fun formatCents(
        amountCents: Long,
        currencyCode: String = DEFAULT_CURRENCY,
        rates: Map<String, CurrencyRate> = emptyMap()
    ): String {
        val symbol = symbolFor(currencyCode, rates)
        val sign = if (amountCents < 0L) "-" else ""
        val absVal = abs(amountCents)
        val whole = absVal / 100L
        val frac = absVal % 100L
        val wholeFormatted = String.format("%,d", whole)
        return "$sign$symbol$wholeFormatted.%02d".format(frac)
    }
}
