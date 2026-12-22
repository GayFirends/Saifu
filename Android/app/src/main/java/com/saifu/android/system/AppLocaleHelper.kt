package com.saifu.android.system

import android.app.LocaleManager
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.os.LocaleList
import com.saifu.domain.model.AppLanguage
import java.util.Locale

object AppLocaleHelper {

    fun toLocale(language: AppLanguage): Locale? = when (language) {
        AppLanguage.SYSTEM -> null
        AppLanguage.ZH_CN -> Locale.SIMPLIFIED_CHINESE
        AppLanguage.EN -> Locale.ENGLISH
        AppLanguage.JA -> Locale.JAPANESE
    }

    fun resolveEffectiveLanguage(language: AppLanguage): AppLanguage {
        if (language != AppLanguage.SYSTEM) return language
        val sys = Locale.getDefault()
        return when (sys.language.lowercase(Locale.ROOT)) {
            "en" -> AppLanguage.EN
            "ja" -> AppLanguage.JA
            else -> AppLanguage.ZH_CN
        }
    }

    fun applyAppLanguage(context: Context, language: AppLanguage) {
        val locale = toLocale(language)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            runCatching {
                val lm = context.getSystemService(LocaleManager::class.java)
                lm?.applicationLocales = if (locale != null) {
                    LocaleList(locale)
                } else {
                    LocaleList.getEmptyLocaleList()
                }
            }
        }
        val targetLocale = locale ?: Locale.getDefault()
        Locale.setDefault(targetLocale)
        @Suppress("DEPRECATION")
        val res = context.resources
        val config = Configuration(res.configuration)
        config.setLocale(targetLocale)
        @Suppress("DEPRECATION")
        res.updateConfiguration(config, res.displayMetrics)
    }
}
