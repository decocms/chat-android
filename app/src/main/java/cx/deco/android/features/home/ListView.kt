package cx.deco.android.features.home

import cx.deco.android.core.Prefs
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** ⇅ "Mostrar": which rows a list shows. */
enum class ListShow(val key: String) {
    /** Todas: everything. */
    All("all"),

    /** Esperando você: the rows that wait on you (the list's own "Pra você" notion: an ask, a mention, a red number). */
    You("you"),

    /**
     * Esperando resposta, approximated: you wrote the last message and the row is not done. The real "waiting on the
     * other person" clock does not exist yet.
     */
    Them("them"),
}

/** ⇅ "Ordenar": how a list orders its rows. */
enum class ListSort(val key: String) {
    /** Recentes: newest first, the badge plays no part (web conversationOrder, decocms/chat#1523). */
    Recent("recent"),

    /** Notificações primeiro: the rows with a badge (@ or a number) first, then the rest, newest first in each ([notifiedFirst], decocms/chat#1545). */
    Notif("notif"),

    /** Abertas primeiro: the open rows first, then the done ones, newest first in each (decocms/chat#1090). Not in the DMs. */
    Open("open"),
}

/** One list's ⇅ choice ("Ordenar e mostrar"), per list and per person. The default is Todas + Recentes. */
data class ListView(val show: ListShow = ListShow.All, val sort: ListSort = ListSort.Recent) {
    val isDefault: Boolean get() = this == DEFAULT

    /** The choice as [list] reads it: the DMs have no "done", so a stored Abertas primeiro is Recentes there. */
    fun on(list: String): ListView =
        if (list == ListViews.DMS && sort == ListSort.Open) copy(sort = ListSort.Recent) else this

    companion object {
        val DEFAULT = ListView()
    }
}

/** What [ListViews.arrange] needs to know of a row. */
data class RowFacts(
    /** It waits on you (Esperando você). */
    val waitsOnYou: Boolean = false,
    /** You wrote its last message (Esperando resposta, with [done] false). */
    val youWroteLast: Boolean = false,
    /** It has a badge: an @ or a red number (Notificações primeiro). */
    val notified: Boolean = false,
    /** It is done (Abertas primeiro puts it at the end; Esperando resposta leaves it out). */
    val done: Boolean = false,
)

/**
 * The ⇅ menu's rules (web/iOS/desktop mock `arrange()`), pure: the list keys, the storage key per person and list, and
 * the filter + order over rows that come newest first.
 */
object ListViews {
    /** The Inbox's Pra você list (the phone's Threads tab, a wide screen's Pra você). */
    const val INBOX = "inbox"

    /** The DMs list. */
    const val DMS = "dms"

    /** A room's thread list. */
    fun room(roomId: String) = "room:$roomId"

    /** Where a person's choice for a list is kept on this device. */
    fun key(user: String, list: String) = "listview.$user.$list"

    /** The stored form ("show,sort"); null for the default (nothing kept). */
    fun encode(view: ListView): String? = if (view.isDefault) null else "${view.show.key},${view.sort.key}"

    /** The stored form back; anything unknown or missing reads as the default. */
    fun decode(raw: String?): ListView {
        val parts = raw?.split(',') ?: return ListView.DEFAULT
        return ListView(
            show = ListShow.entries.firstOrNull { it.key == parts.getOrNull(0) } ?: ListShow.All,
            sort = ListSort.entries.firstOrNull { it.key == parts.getOrNull(1) } ?: ListSort.Recent,
        )
    }

    /**
     * [rows] (newest first) as [view] shows them in [list]: the filter, then the order, each part keeping the order it
     * came in. The open row ([open]) is never left out by the filter. A pinned row (your Inbox's chat) is not one of
     * [rows]: the caller draws it on top, outside the order and the filter.
     */
    fun <T> arrange(rows: List<T>, view: ListView, list: String, facts: (T) -> RowFacts, open: (T) -> Boolean = { false }): List<T> {
        val v = view.on(list)
        if (v.isDefault) return rows
        val known = rows.map { it to facts(it) }
        val kept = when (v.show) {
            ListShow.All -> known
            ListShow.You -> known.filter { (row, f) -> open(row) || f.waitsOnYou }
            ListShow.Them -> known.filter { (row, f) -> open(row) || (f.youWroteLast && !f.done) }
        }
        val sorted = when (v.sort) {
            ListSort.Recent -> kept
            ListSort.Notif -> notifiedFirst(kept) { (_, f) -> if (f.notified) 1 else 0 }
            ListSort.Open -> kept.partition { (_, f) -> !f.done }.let { (opened, closed) -> opened + closed }
        }
        return sorted.map { it.first }
    }
}

/**
 * The ⇅ choices on this device, per person ([user]: the signed-in email) and per list, in [Prefs]' store ("prefs").
 * [changes] ticks on every change so the lists redraw.
 */
class ListViewStore(private val store: Prefs.Store) {
    private val _changes = MutableStateFlow(0)
    val changes: StateFlow<Int> = _changes.asStateFlow()

    fun get(user: String, list: String): ListView = ListViews.decode(store.string(ListViews.key(user, list))).on(list)

    fun set(user: String, list: String, view: ListView) {
        store.putString(ListViews.key(user, list), ListViews.encode(view.on(list)))
        _changes.value++
    }
}
