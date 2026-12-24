package com.saifu.domain.codec

import com.saifu.domain.model.CurrencyRate
import com.saifu.domain.model.ExchangeRateRefreshResult
import com.saifu.domain.util.CurrencyConverter
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.math.roundToLong

/**
 * Pure-domain parser for public no-key exchange rate JSON payloads:
 * 1. ExchangeRate-API Open Access: https://open.er-api.com/v6/latest/CNY
 *    {"result":"success","base_code":"CNY","time_last_update_utc":"...","rates":{"CNY":1,"USD":0.138,...}}
 * 2. Frankfurter (ECB): https://api.frankfurter.app/latest?from=CNY
 *    {"amount":1.0,"base":"CNY","date":"2026-04-01","rates":{"USD":0.138,...}}
 *
 * Remember Saifu's rate convention:
 *   rateToCny = how many CNY equals 1 unit of currencyCode.
 *   Since public APIs with base=CNY return "1 CNY = X <currency>",
 *   rateToCny = 1.0 / X (or if API base is USD/EUR, rateToCny = rates["CNY"] / rates[code]).
 */
object ExchangeRateParser {

    private val json = Json { ignoreUnknownKeys = true }

    fun parseAndMerge(
        rawJson: String,
        existingRates: List<CurrencyRate>,
        providerName: String = "Online FX",
        nowEpochMs: Long = System.currentTimeMillis()
    ): Result<ExchangeRateRefreshResult> = runCatching {
        val root = json.parseToJsonElement(rawJson).jsonObject
        val resultStatus = root["result"]?.jsonPrimitive?.content
        if (resultStatus != null && !resultStatus.equals("success", ignoreCase = true)) {
            error("汇率接口返回异常状态：$resultStatus")
        }

        val baseCode = (root["base_code"] ?: root["base"])
            ?.jsonPrimitive?.content?.trim()?.uppercase()
            ?: CurrencyConverter.DEFAULT_CURRENCY

        val sourceDate = (root["date"] ?: root["time_last_update_utc"])
            ?.jsonPrimitive?.content?.trim()

        val ratesObj: JsonObject = root["rates"]?.jsonObject
            ?: error("汇率响应缺少 rates 字段")

        val apiRates = linkedMapOf<String, Double>()
        apiRates[baseCode] = 1.0
        for ((k, v) in ratesObj) {
            val num = v.jsonPrimitive.doubleOrNull
            if (num != null && num.isFinite() && num > 0.0) {
                apiRates[k.trim().uppercase()] = num
            }
        }

        val cnyPerBase = apiRates[CurrencyConverter.DEFAULT_CURRENCY]
            ?: error("汇率响应缺少基准货币 CNY")

        // Build base list starting from existingRates (falling back to defaults if empty)
        val seedList = if (existingRates.isEmpty()) {
            CurrencyConverter.defaultCurrencies(nowEpochMs)
        } else {
            existingRates
        }

        var updatedCount = 0
        val merged = seedList.map { existing ->
            val code = existing.currencyCode.trim().uppercase()
            if (code == CurrencyConverter.DEFAULT_CURRENCY) {
                existing.copy(currencyCode = code, rateToCny = 1.0, updatedAtEpochMs = nowEpochMs)
            } else {
                val perBase = apiRates[code]
                if (perBase != null && perBase.isFinite() && perBase > 0.0) {
                    // 1 unit of code = (cnyPerBase / perBase) CNY
                    val rawRate = cnyPerBase / perBase
                    if (rawRate.isFinite() && rawRate > 0.0) {
                        val rateToCny = roundTo6Decimals(rawRate)
                        if (rateToCny > 0.0) {
                            updatedCount++
                            return@map existing.copy(
                                currencyCode = code,
                                rateToCny = rateToCny,
                                updatedAtEpochMs = nowEpochMs
                            )
                        }
                    }
                }
                existing
            }
        }

        require(updatedCount > 0) { "未能匹配到任何需要更新的币种汇率" }

        ExchangeRateRefreshResult(
            providerName = providerName,
            updatedCount = updatedCount,
            mergedRates = merged,
            refreshedAtEpochMs = nowEpochMs,
            sourceDate = sourceDate
        )
    }

    private fun roundTo6Decimals(value: Double): Double {
        return (value * 1_000_000.0).roundToLong() / 1_000_000.0
    }
}
