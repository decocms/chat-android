package cx.deco.android.features.room

import cx.deco.android.core.chat.Epic
import cx.deco.android.core.chat.MAIN_THREAD
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

/** The open thread stays in the room's list (web state-facts.test.ts, decocms/chat#1523, thread 000df478). */
class ThreadHoldTest {
    private data class R(val id: String, val at: Double, val forYou: Boolean = true)

    private fun row(r: R) = PhoneThreads.Row(Epic(r.id), unread = false, at = r.at, badge = null)

    /** Pra você: its rows by time, the open one at its held place. */
    private fun draw(all: List<R>, held: PhoneThreads.Held?) =
        PhoneThreads.heldRow(
            all.filter { it.forYou }.sortedByDescending { it.at }.map(::row),
            all.map(::row),
            held,
        ).map { it.epic.id }

    @Test fun aClickedThreadStaysWhereItWas_readAndOutOfParaVoce_untilAnotherOpens() {
        var all = listOf(R("e1", 50.0), R("e2", 40.0), R("e3", 30.0), R("e4", 20.0))
        var held: PhoneThreads.Held? = null
        val before = PhoneThreads.heldRow(all.filter { it.forYou }.map(::row), all.map(::row), held)
        assertEquals(listOf("e1", "e2", "e3", "e4"), before.map { it.epic.id })
        // e3 opens; reading it, it no longer waits on you, and you answer in it (the newest now)
        held = PhoneThreads.heldPlace(held, "e3", before)
        all = all.map { if (it.id == "e3") it.copy(forYou = false, at = 60.0) else it }
        assertEquals(listOf("e1", "e2", "e3", "e4"), draw(all, held))
        assertSame(held, PhoneThreads.heldPlace(held, "e3", emptyList()))
        // another opens: e3 leaves Pra você now
        held = PhoneThreads.heldPlace(held, "e1", before)
        assertEquals(listOf("e1", "e2", "e4"), draw(all, held))
        // the main conversation: nothing held
        assertNull(PhoneThreads.heldPlace(held, MAIN_THREAD, before))
    }

    @Test fun theListKeepsTheOpenThreadsPlaceAsDrawn_perChip() {
        val hold = PhoneThreads.Hold()
        val rows = listOf(R("e1", 50.0), R("e2", 40.0), R("e3", 30.0)).map(::row)
        assertEquals(listOf("e1", "e2", "e3"), hold.rows(MAIN_THREAD, "all", rows, rows).map { it.epic.id })
        // e3 opens and gets the newest activity: it stays third while open
        val moved = listOf(R("e3", 60.0), R("e1", 50.0), R("e2", 40.0)).map(::row)
        assertEquals(listOf("e1", "e2", "e3"), hold.rows("e3", "all", moved, moved).map { it.epic.id })
        assertEquals(listOf("e1", "e2", "e3"), hold.rows("e3", "all", moved, moved).map { it.epic.id })
        // back on main: by time again
        assertEquals(listOf("e3", "e1", "e2"), hold.rows(MAIN_THREAD, "all", moved, moved).map { it.epic.id })
    }
}
