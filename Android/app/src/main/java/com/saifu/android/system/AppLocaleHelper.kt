package com.saifu.android.system

import android.app.LocaleManager
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.os.LocaleList
import com.saifu.domain.model.AppLanguage
import java.util.Locale

object AppLocaleHelper {

    private val initialSystemLocale: Locale = Locale.getDefault()

    fun toLocale(language: AppLanguage): Locale? = when (language) {
        AppLanguage.SYSTEM -> null
        AppLanguage.ZH_CN -> Locale.SIMPLIFIED_CHINESE
        AppLanguage.EN -> Locale.ENGLISH
        AppLanguage.JA -> Locale.JAPANESE
    }

    fun resolveEffectiveLanguage(language: AppLanguage): AppLanguage {
        if (language != AppLanguage.SYSTEM) return language
        val sys = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Locale.getDefault()
        } else {
            initialSystemLocale
        }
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
                val lm = context.getSystemService(LocaleManager::class.java) ?: return@runCatching
                val targetList = if (locale != null) {
                    LocaleList(locale)
                } else {
                    LocaleList.getEmptyLocaleList()
                }
                val currentList = lm.applicationLocales
                val matches = currentList.size() == targetList.size() &&
                    (0 until currentList.size()).all { idx ->
                        currentList.get(idx)?.toLanguageTag()
                            .equals(targetList.get(idx)?.toLanguageTag(), ignoreCase = true)
                    }
                if (!matches) {
                    lm.applicationLocales = targetList
                }
            }
            return
        }
        val targetLocale = locale ?: initialSystemLocale
        if (Locale.getDefault() != targetLocale) {
            Locale.setDefault(targetLocale)
        }
        @Suppress("DEPRECATION")
        val res = context.resources
        val currentConfigLocale = res.configuration.locales.get(0)
        if (currentConfigLocale != targetLocale) {
            val config = Configuration(res.configuration)
            config.setLocale(targetLocale)
            @Suppress("DEPRECATION")
            res.updateConfiguration(config, res.displayMetrics)
        }
    }
}
