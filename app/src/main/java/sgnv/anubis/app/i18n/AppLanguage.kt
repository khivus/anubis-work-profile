package sgnv.anubis.app.i18n

import android.annotation.SuppressLint
import android.app.Activity
import android.app.LocaleManager
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.os.LocaleList
import java.util.Locale
import androidx.annotation.StringRes
import sgnv.anubis.app.AnubisApp

object AppLanguage {
    private const val KEY = "app_language"
    @Volatile private var cachedLanguage: String? = null
    fun invalidate() { cachedLanguage = null }
    fun selected(context: Context): String {
        cachedLanguage?.let { return it }
        if (Build.VERSION.SDK_INT >= 33) {
            val locales = context.getSystemService(LocaleManager::class.java).applicationLocales
            if (!locales.isEmpty && locales[0].language in setOf("ru", "en")) return locales[0].language.also { cachedLanguage = it }
        }
        val fallback = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
        .getString(KEY, null)?.takeIf { it == "en" || it == "ru" }
        ?: if (Locale.getDefault().language == "ru") "ru" else "en"
        cachedLanguage = fallback
        return fallback
    }

    fun wrap(context: Context): Context {
        val config = Configuration(context.resources.configuration)
        config.setLocales(LocaleList.forLanguageTags(selected(context)))
        return context.createConfigurationContext(config)
    }

    fun set(activity: Activity, language: String) {
        require(language == "en" || language == "ru")
        check(activity.getSharedPreferences("settings", Context.MODE_PRIVATE).edit().putString(KEY, language).commit())
        cachedLanguage = language
        if (Build.VERSION.SDK_INT >= 33) {
            activity.getSystemService(LocaleManager::class.java).applicationLocales = LocaleList.forLanguageTags(language)
        } else {
            @Suppress("DEPRECATION")
            activity.application.resources.updateConfiguration(wrap(activity).resources.configuration, activity.resources.displayMetrics)
            activity.recreate()
        }
    }
}

/** Resource access for status/error text created outside a composable Activity. */
// Both stored contexts originate from the Application; no Activity is retained.
@SuppressLint("StaticFieldLeak")
object AppText {
    lateinit var application: AnubisApp
    private var language: String? = null
    private var localizedContext: Context? = null
    fun get(@StringRes id: Int, vararg args: Any?): String {
        val tag = AppLanguage.selected(application)
        val context = synchronized(this) {
            if (language != tag || localizedContext == null) {
                localizedContext = AppLanguage.wrap(application)
                language = tag
            }
            localizedContext!!
        }
        return context.getString(id, *args)
    }
}
