package io.github.daisukikaffuchino.han1meviewer.util

import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import io.github.daisukikaffuchino.han1meviewer.logic.SettingsRepository
import io.github.daisukikaffuchino.han1meviewer.logic.model.AppLanguage
import java.util.Locale

object AppLanguageManager {
    const val PREFERENCE_KEY = "app_language"

    fun current(@Suppress("UNUSED_PARAMETER") context: Context): AppLanguage =
        SettingsRepository.current.appLanguage

    fun applyStoredLanguage(context: Context) {
        val language = current(context)
        setAppLanguage(language)
    }

    suspend fun select(@Suppress("UNUSED_PARAMETER") context: Context, language: AppLanguage) {
        SettingsRepository.setLanguage(language)
        setAppLanguage(language)
    }

    fun setAppLanguage(language: AppLanguage) {
        val locales = language.code?.let(LocaleListCompat::forLanguageTags)
            ?: LocaleListCompat.getEmptyLocaleList()
        if (AppCompatDelegate.getApplicationLocales() != locales) {
            AppCompatDelegate.setApplicationLocales(locales)
        }
        Locale.setDefault(resolveLocale(language))
    }

    /**
     * 配置变化后同步进程默认 Locale，供日期/数字格式化及本地化工具使用；
     * 声明 locale|layoutDirection 不重建 Activity 时尤为必要。
     */
    fun syncDefaultLocale(configuration: Configuration) {
        val requested = AppCompatDelegate.getApplicationLocales()
        val locale = when {
            !requested.isEmpty -> requested[0]
            !configuration.locales.isEmpty -> configuration.locales[0]
            else -> return
        } ?: return
        Locale.setDefault(locale)
    }

    private fun resolveLocale(language: AppLanguage): Locale =
        language.code?.let(Locale::forLanguageTag) ?: systemLocale()

    private fun systemLocale(): Locale {
        val locales = Resources.getSystem().configuration.locales
        return if (locales.isEmpty) Locale.getDefault() else locales[0]
    }
}
