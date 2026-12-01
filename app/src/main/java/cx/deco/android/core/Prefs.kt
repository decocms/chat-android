package cx.deco.android.core

import android.app.LocaleManager
import android.content.Context
import android.content.SharedPreferences
import android.content.res.Configuration
import android.os.Build
import android.os.LocaleList
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale

/**
 * This device's preferences ("Este aparelho"): not secrets and not shared
 * across devices. iOS: `App/Core/Prefs.swift` (UserDefaults). Held by
 * [cx.deco.android.DecoApplication] (`context.deco.prefs`).
 */
class Prefs(private val store: Store) {
    /** The few calls Prefs needs, so the JVM tests can hand it a map. */
    interface Store {
        fun string(key: String): String?
        fun putString(key: String, value: String?)
        fun bool(key: String): Boolean
        fun putBool(key: String, value: Boolean)
    }

    enum class Theme(val key: String) {
        Auto("auto"), Light("light"), Dark("dark");

        /** Whether to draw dark, given the system's choice. */
        fun dark(systemDark: Boolean): Boolean = when (this) {
            Auto -> systemDark
            Light -> false
            Dark -> true
        }

        companion object {
            fun of(key: String?): Theme = entries.firstOrNull { it.key == key } ?: Auto
        }
    }

    /** The interface's language: the system's, or one picked for this app (system.i18n). */
    enum class Language(val tag: String?) {
        System(null), Portuguese("pt-BR"), English("en");

        companion object {
            fun of(tag: String?): Language = entries.firstOrNull { it.tag != null && it.tag == tag } ?: System

            /** The language an app-locale list stands for (pt-BR, pt-PT and pt all read as Portuguese). */
            fun ofLocale(locale: Locale?): Language = when (locale?.language) {
                null, "" -> System
                "pt" -> Portuguese
                "en" -> English
                else -> System
            }
        }
    }

    private val _theme = MutableStateFlow(Theme.of(store.string(THEME)))
    /** Applied at once by MainActivity (system.theme). */
    val theme: StateFlow<Theme> = _theme.asStateFlow()

    fun setTheme(theme: Theme) {
        store.putString(THEME, theme.key)
        _theme.value = theme
    }

    /** The local lock (account.device-lock): biometrics or the device's PIN on open. */
    var lockEnabled: Boolean
        get() = store.bool(LOCK)
        set(value) = store.putBool(LOCK, value)

    /** Below Android 13 the app keeps the pick itself (13+ asks the system, which shows it in Settings too). */
    var storedLanguage: Language
        get() = Language.of(store.string(LANGUAGE))
        set(value) = store.putString(LANGUAGE, value.tag)

    class Shared(private val prefs: SharedPreferences) : Store {
        override fun string(key: String): String? = prefs.getString(key, null)
        override fun putString(key: String, value: String?) = prefs.edit { putString(key, value) }
        override fun bool(key: String): Boolean = prefs.getBoolean(key, false)
        override fun putBool(key: String, value: Boolean) = prefs.edit { putBoolean(key, value) }
    }

    companion object {
        const val THEME = "prefs.theme"
        const val LOCK = "prefs.lock"
        const val LANGUAGE = "prefs.language"
        const val FILE = "prefs"

        fun store(context: Context): Store = Shared(context.getSharedPreferences(FILE, Context.MODE_PRIVATE))
    }
}

/**
 * Per-app language (system.i18n). Android 13+: the system's per-app locale
 * (LocaleManager), the same pick as Settings › Apps › deco.chat › Language;
 * the activity restarts by itself. Older: kept in [Prefs] and applied by
 * [wrap] in `attachBaseContext`; the caller recreates the activity.
 */
object AppLanguage {
    fun current(context: Context, prefs: Prefs): Prefs.Language =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val locales = context.getSystemService(LocaleManager::class.java).applicationLocales
            if (locales.isEmpty) Prefs.Language.System else Prefs.Language.ofLocale(locales[0])
        } else {
            prefs.storedLanguage
        }

    /** Returns true when the caller must recreate the activity (before Android 13). */
    fun set(context: Context, prefs: Prefs, language: Prefs.Language): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.getSystemService(LocaleManager::class.java).applicationLocales =
                language.tag?.let { LocaleList.forLanguageTags(it) } ?: LocaleList.getEmptyLocaleList()
            return false
        }
        prefs.storedLanguage = language
        return true
    }

    /** Before Android 13: the activity's context in the picked language. */
    fun wrap(base: Context): Context {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) return base
        val tag = Prefs(Prefs.store(base)).storedLanguage.tag ?: return base
        val locale = Locale.forLanguageTag(tag)
        Locale.setDefault(locale)
        val config = Configuration(base.resources.configuration)
        config.setLocales(LocaleList(locale))
        return base.createConfigurationContext(config)
    }
}
