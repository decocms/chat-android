package cx.deco.android.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

class PrefsTest {
    private class Memory : Prefs.Store {
        val map = mutableMapOf<String, Any?>()
        override fun string(key: String) = map[key] as String?
        override fun putString(key: String, value: String?) { map[key] = value }
        override fun bool(key: String) = map[key] as Boolean? ?: false
        override fun putBool(key: String, value: Boolean) { map[key] = value }
    }

    @Test fun themePersistsAndAppliesAtOnce() {
        val store = Memory()
        val prefs = Prefs(store)
        assertEquals(Prefs.Theme.Auto, prefs.theme.value)
        prefs.setTheme(Prefs.Theme.Dark)
        assertEquals(Prefs.Theme.Dark, prefs.theme.value)
        // A new process reads it back.
        assertEquals(Prefs.Theme.Dark, Prefs(store).theme.value)
        assertEquals(Prefs.Theme.Auto, Prefs.Theme.of("bogus"))
    }

    @Test fun themeDecidesDark() {
        assertTrue(Prefs.Theme.Auto.dark(systemDark = true))
        assertFalse(Prefs.Theme.Light.dark(systemDark = true))
        assertTrue(Prefs.Theme.Dark.dark(systemDark = false))
    }

    @Test fun languages() {
        val prefs = Prefs(Memory())
        assertEquals(Prefs.Language.System, prefs.storedLanguage)
        prefs.storedLanguage = Prefs.Language.English
        assertEquals(Prefs.Language.English, prefs.storedLanguage)
        assertEquals(Prefs.Language.Portuguese, Prefs.Language.ofLocale(Locale.forLanguageTag("pt-PT")))
        assertEquals(Prefs.Language.System, Prefs.Language.ofLocale(Locale.FRENCH))
    }

    @Test fun lockFlag() {
        val prefs = Prefs(Memory())
        assertFalse(prefs.lockEnabled)
        prefs.lockEnabled = true
        assertTrue(prefs.lockEnabled)
    }
}
