package cx.deco.android.features.home

import android.content.Context
import androidx.core.content.edit

/** How the list is ordered: newest activity first, or your rail's order with its folders. */
enum class HomeOrder(val key: String) { Recent("recent"), Mine("mine") }

/** This device's choices for the list (navigation.reorder / folders): the order and which folders are open. */
interface HomePrefs {
    var order: HomeOrder
    var openFolders: Set<String>
    /** navigation.favorites: the Favoritos folder on the rail is open (open when never set). */
    var pinsOpen: Boolean
        get() = true
        set(_) {}
}

class MemoryHomePrefs : HomePrefs {
    override var order = HomeOrder.Recent
    override var openFolders = emptySet<String>()
    override var pinsOpen = true
}

class SharedHomePrefs(context: Context) : HomePrefs {
    private val prefs = context.applicationContext.getSharedPreferences("home", Context.MODE_PRIVATE)
    override var order: HomeOrder
        get() = HomeOrder.entries.firstOrNull { it.key == prefs.getString(ORDER, null) } ?: HomeOrder.Recent
        set(value) = prefs.edit { putString(ORDER, value.key) }
    override var openFolders: Set<String>
        get() = prefs.getStringSet(OPEN, null).orEmpty().toSet()
        set(value) = prefs.edit { putStringSet(OPEN, value) }
    override var pinsOpen: Boolean
        get() = prefs.getBoolean(PINS, true)
        set(value) = prefs.edit { putBoolean(PINS, value) }

    private companion object {
        const val ORDER = "rail.order"
        const val OPEN = "rail.open"
        const val PINS = "rail.pins-open"
    }
}
