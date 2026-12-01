package cx.deco.android.features.room

import cx.deco.android.core.chat.Book
import cx.deco.android.core.chat.Epic
import cx.deco.android.core.chat.MAIN_THREAD
import cx.deco.android.core.chat.Message
import cx.deco.android.core.chat.Receipt
import cx.deco.android.core.chat.RoomState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** onboarding.room-start and onboarding.welcome: when each shows, and what the checklist says. */
class RoomStartTest {
    private val mine = Book(id = "r1", title = "Lançamento", owner = "dex@x")
    private val theirs = Book(id = "r2", title = "Ana", owner = "ana@x")
    private val fresh = RoomState(loaded = true, members = listOf("dex@x"), names = mapOf("ana@x" to "Ana"))

    @Test fun theStartCardShowsInYourRoomUntilItHasAThreadOrYouCloseIt() {
        assertTrue(RoomStart.showStart(fresh, mine, "dex@x", MAIN_THREAD, dismissed = false))
        assertFalse(RoomStart.showStart(fresh.copy(epics = listOf(Epic("e1"))), mine, "dex@x", MAIN_THREAD, false))
        assertFalse(RoomStart.showStart(fresh, mine, "dex@x", MAIN_THREAD, dismissed = true))
        assertFalse(RoomStart.showStart(fresh, theirs, "dex@x", MAIN_THREAD, false))
        assertFalse(RoomStart.showStart(fresh, mine.copy(dm = true), "dex@x", MAIN_THREAD, false))
        assertFalse(RoomStart.showStart(fresh.copy(loaded = false), mine, "dex@x", MAIN_THREAD, false))
    }

    @Test fun theChecklistNamesWhoIsHereAndWhetherYourAgentCame() {
        assertEquals(emptyList<String>(), RoomStart.others(fresh, "dex@x"))
        assertEquals(listOf("Ana"), RoomStart.others(fresh.copy(members = listOf("dex@x", "ana@x")), "dex@x"))
        assertFalse(RoomStart.agentHere(fresh, "dex@x"))
        assertTrue(RoomStart.agentHere(fresh.copy(receipts = listOf(Receipt(email = "dex@x", who = "claude", person = false))), "dex@x"))
        assertFalse(RoomStart.agentHere(fresh.copy(receipts = listOf(Receipt(email = "dex@x", person = true))), "dex@x"))
        val wrote = Message(id = 1, author = "dex@x", kind = "agent", text = "oi")
        assertTrue(RoomStart.agentHere(fresh.copy(byId = mapOf(1L to wrote)), "dex@x"))
    }

    @Test fun theWelcomeIsForSomeoneElsesRoomOnce() {
        assertTrue(RoomStart.showWelcome(theirs, "dex@x", welcomed = false))
        assertFalse(RoomStart.showWelcome(theirs, "dex@x", welcomed = true))
        assertFalse(RoomStart.showWelcome(mine, "dex@x", welcomed = false))
        assertFalse(RoomStart.showWelcome(theirs.copy(dm = true), "dex@x", welcomed = false))
        assertNull(RoomStart.welcomeRoom("Ana", "ana"))
        assertEquals("Lançamento", RoomStart.welcomeRoom(" Lançamento ", "Ana"))
    }
}
