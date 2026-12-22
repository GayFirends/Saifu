package com.saifu.android.system

import com.saifu.domain.codec.ExchangeRateParser
import com.saifu.domain.model.ExchangeRateRefreshResult
import com.saifu.domain.repository.SaifuPreferences
import com.saifu.domain.repository.SaifuRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Fetches live public no-key exchange rates anchored to CNY, with offline fallback.
 * Primary: ExchangeRate-API Open Access (https://open.er-api.com/v6/latest/CNY)
 * Fallback: Frankfurter / ECB (https://api.frankfurter.app/latest?from=CNY)
 */
object ExchangeRateSyncClient {

    private data class Provider(val name: String, val url: String)

    private val providers = listOf(
        Provider("ExchangeRate-API", "https://open.er-api.com/v6/latest/CNY"),
        Provider("Frankfurter (ECB)", "https://api.frankfurter.app/latest?from=CNY")
    )

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(10L, TimeUnit.SECONDS)
            .readTimeout(15L, TimeUnit.SECONDS)
            .build()
    }

    suspend fun fetchAndPersist(
        repository: SaifuRepository,
        preferences: SaifuPreferences,
        nowEpochMs: Long = System.currentTimeMillis()
    ): Result<ExchangeRateRefreshResult> = withContext(Dispatchers.IO) {
        val existingRates = repository.observeCurrencyRates().first()
        var lastError: Throwable? = null

        for (provider in providers) {
            val attempt = runCatching {
                val request = Request.Builder()
                    .url(provider.url)
                    .get()
                    .header("User-Agent", "Saifu-Android/5.0")
                    .header("Accept", "application/json")
                    .build()
                val rawBody = client.newCall(request).execute().use { response ->
                    if (response.code !in 200..299) {
                        throw IOException("${provider.name} 返回 HTTP ${response.code}")
                    }
                    response.body?.string() ?: throw IOException("${provider.name} 返回空响应")
                }
                ExchangeRateParser.parseAndMerge(
                    rawJson = rawBody,
                    existingRates = existingRates,
                    providerName = provider.name,
                    nowEpochMs = nowEpochMs
                ).getOrThrow()
            }
            if (attempt.isSuccess) {
                val refreshed = attempt.getOrThrow()
                repository.upsertCurrencyRatesBatch(refreshed.mergedRates)
                preferences.updateLastExchangeRateRefresh(nowEpochMs)
                return@withContext Result.success(refreshed)
            } else {
                lastError = attempt.exceptionOrNull()
            }
        }

        Result.failure(
            lastError ?: IOException("在线汇率刷新失败，已继续使用本地离线汇率")
        )
    }
}
