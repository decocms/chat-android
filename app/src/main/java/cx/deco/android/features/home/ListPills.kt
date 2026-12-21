package cx.deco.android.features.home

import android.content.Context
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.withStyle
import androidx.core.content.edit
import cx.deco.android.core.A11y
import cx.deco.android.core.ui.Spacing
import cx.deco.android.designsystem.FilterChip

/**
 * The pills under a list's top bar, version B (web list-pills/model.ts, decocms/chat#1564; Gimenes, deco.chat df22340d
 * msgs 4726, 4745): one row of filter pills for the Inbox and for a room's threads. They replace the ⇅ menu
 * (decocms/chat-android#220): its Mostrar filters are pills now, and every list is newest first (msg 4594), so a list
 * has one filter and no sort. Pure but for [ListPillStore] and the [ListPills] row.
 */
enum class ListFilter { All, Unread, Waiting, Open }

/** The Inbox's pills (web `InboxPill`). "all" is Pra você; "dms" the DM list; the other three filter Pra você's rows. */
enum class InboxPill(val key: String) { All("all"), Dms("dms"), Unread("unread"), Waiting("waiting"), Open("open") }

/** A room's pills (web `RoomPill`): Pra você and Todas (the room's chips), Não lidas, and Fixados (the room's pins). */
enum class RoomPill(val key: String) { You("you"), All("all"), Unread("unread"), Pins("pins") }

/** What a pill needs to know of a row (web `ListRowFacts`). */
data class ListRowFacts(
    /** The newest activity. */
    val at: Double,
    /** Something new for you: bold, or a red number. */
    val unread: Boolean,
    /** It waits on you: something asks you (a question, a request, a review), or a conversation unread for you. */
    val waitsOnYou: Boolean,
    /** A thread that is not done. A DM or group is not a thread. */
    val open: Boolean,
)

object ListPills {
    /** The Inbox's pills on a wide screen (web `INBOX_PILLS`). */
    val INBOX: List<InboxPill> = InboxPill.entries

    /** The phone's Threads tab: no DMs pill, the foot bar's DMs is that list (web HomePanel). */
    val PHONE_INBOX: List<InboxPill> = INBOX - InboxPill.Dms

    /** web `roomPills`: a phone has no Fixados, its pinned items are the room's own section. */
    fun roomPills(pins: Boolean): List<RoomPill> =
        if (pins) RoomPill.entries else listOf(RoomPill.You, RoomPill.All, RoomPill.Unread)

    /** web `inboxFilter`: Pra você and DMs show every row of their list. */
    fun inboxFilter(pill: InboxPill): ListFilter = when (pill) {
        InboxPill.All, InboxPill.Dms -> ListFilter.All
        InboxPill.Unread -> ListFilter.Unread
        InboxPill.Waiting -> ListFilter.Waiting
        InboxPill.Open -> ListFilter.Open
    }

    /** web `roomFilter`: Não lidas filters the room's threads; Pra você and Todas are the room's own chips. */
    fun roomFilter(pill: RoomPill): ListFilter = if (pill == RoomPill.Unread) ListFilter.Unread else ListFilter.All

    /** web `inboxPill`: a stored pill, checked; an unknown or missing value is Pra você. */
    fun inboxPill(stored: String?): InboxPill = InboxPill.entries.firstOrNull { it.key == stored } ?: InboxPill.All

    /** web `listShows`: does a row pass the filter. */
    fun shows(filter: ListFilter, row: ListRowFacts): Boolean = when (filter) {
        ListFilter.Unread -> row.unread
        ListFilter.Waiting -> row.waitsOnYou
        ListFilter.Open -> row.open
        ListFilter.All -> true
    }

    /**
     * web `arrangeList`: the rows the list draws, newest first (equal times keep the order they came in), through the
     * filter. [keep]: the open row, never left out.
     */
    fun <T> arrange(rows: List<T>, filter: ListFilter, facts: (T) -> ListRowFacts, keep: (T) -> Boolean = { false }): List<T> =
        rows.map { it to facts(it) }
            .filter { (row, f) -> shows(filter, f) || keep(row) }
            .sortedByDescending { it.second.at }
            .map { it.first }

    /** web `listCounts`: the numbers on the pills, how many rows are unread and how many wait on you. */
    data class Counts(val unread: Int = 0, val waiting: Int = 0)

    fun <T> counts(rows: List<T>, facts: (T) -> ListRowFacts): Counts {
        var unread = 0
        var waiting = 0
        for (row in rows) {
            val f = facts(row)
            if (f.unread) unread++
            if (f.waitsOnYou) waiting++
        }
        return Counts(unread, waiting)
    }

    /** web `conversationFacts`: a DM or group is unread when bold or red, waits on you when red, and is never open. */
    fun conversationFacts(at: Double, red: Int, unread: Boolean) =
        ListRowFacts(at = at, unread = unread || red > 0, waitsOnYou = red > 0, open = false)
}

/** The Inbox's filter pill, kept on this device as the web keeps `vb:smart-sidebar` (DMs is the tab, [PhoneTabStore]). */
object ListPillStore {
    private const val KEY = "home.pill"

    fun load(context: Context): InboxPill =
        ListPills.inboxPill(context.applicationContext.getSharedPreferences("home", Context.MODE_PRIVATE).getString(KEY, null))

    fun save(context: Context, pill: InboxPill) {
        context.applicationContext.getSharedPreferences("home", Context.MODE_PRIVATE).edit { putString(KEY, pill.key) }
    }
}

/** One pill of the row: its id, label and, for Não lidas and Esperando você, its number (0: none). */
data class Pill<T>(val id: T, val key: String, val label: String, val count: Int = 0)

/**
 * The row of pills under a list's top bar (web list-pills/ListPills.svelte): each pill is the ds filter chip
 * ([FilterChip], the chosen one filled), as wide as its label and its number, never squeezed; the row scrolls sideways
 * when it does not fit.
 */
@Composable
fun <T> ListPills(pills: List<Pill<T>>, active: T, onPick: (T) -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
            .padding(horizontal = Spacing.screen).testTag(A11y.ListPills.ROW),
        horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val muted = MaterialTheme.colorScheme.onSurfaceVariant
        for (pill in pills) {
            val on = pill.id == active
            FilterChip(
                selected = on,
                onClick = { if (!on) onPick(pill.id) },
                label = {
                    Text(
                        buildAnnotatedString {
                            append(pill.label)
                            if (pill.count > 0) {
                                append(' ')
                                if (on) append(pill.count.toString()) else withStyle(SpanStyle(color = muted)) { append(pill.count.toString()) }
                            }
                        },
                        maxLines = 1,
                    )
                },
                modifier = Modifier.testTag(A11y.ListPills.pill(pill.key)),
            )
        }
    }
}
