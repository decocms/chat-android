package cx.deco.android.features.room

import cx.deco.android.core.chat.Epic
import cx.deco.android.core.chat.Me
import cx.deco.android.core.chat.Message
import cx.deco.android.core.chat.RoomState
import cx.deco.android.features.home.ListShow
import cx.deco.android.features.home.ListSort
import cx.deco.android.features.home.ListView
import org.junit.Assert.assertEquals
import org.junit.Test

/** ⇅ "Ordenar e mostrar" over a room's thread list (PhoneThreads.arrange): the room's facts, the open thread kept. */
class RoomListViewTest {
    private val T = 1_700_000_000.0

    /**
     * Newest first: closed (done, you wrote last), mine (you wrote last), theirs (ana wrote last), asks (waits on you,
     * with its red number), quiet (nothing).
     */
    private val state = RoomState(
        me = "me@x",
        loaded = true,
        epics = listOf(
            Epic("closed", owner = "me@x", created = T + 500, done = true),
            Epic("mine", owner = "me@x", created = T + 400),
            Epic("theirs", owner = "ana@x", created = T + 300),
            Epic("asks", owner = "ana@x", created = T + 200),
            Epic("quiet", owner = "ana@x", created = T + 100),
        ),
        byId = mapOf(
            1L to Message(1, thread = "closed", author = "me@x", ts = (T + 10) * 1000),
            2L to Message(2, thread = "mine", author = "ana@x", ts = (T + 20) * 1000),
            3L to Message(3, thread = "mine", author = "me@x", ts = (T + 30) * 1000),
            4L to Message(4, thread = "theirs", author = "me@x", ts = (T + 40) * 1000),
            5L to Message(5, thread = "theirs", author = "ana@x", ts = (T + 50) * 1000),
            // a deleted line of yours does not make you the last to write
            6L to Message(6, thread = "theirs", author = "me@x", ts = (T + 60) * 1000, deleted = true),
        ),
    )
    private val me = Me(email = "me@x", waits = listOf(Me.Wait(bookId = "r", ref = "m1", thread = "asks")))
    private val all = PhoneThreads.all(state, me, "r")

    private fun ids(view: ListView, open: String = "") = PhoneThreads.arrange(all, view, state, me, "r", open).map { it.epic.id }

    @Test fun recentByDefault_theRedNumberMovesNothing() {
        assertEquals(listOf("closed", "mine", "theirs", "asks", "quiet"), ids(ListView.DEFAULT))
    }

    @Test fun notificationsFirst_theThreadWithARedNumberOnTop() {
        assertEquals(listOf("asks", "closed", "mine", "theirs", "quiet"), ids(ListView(sort = ListSort.Notif)))
    }

    @Test fun openFirst_theDoneThreadAtTheEnd() {
        assertEquals(listOf("mine", "theirs", "asks", "quiet", "closed"), ids(ListView(sort = ListSort.Open)))
    }

    @Test fun waitingOnYou_theThreadThatWaitsOnYou_andTheOpenOne() {
        assertEquals(listOf("asks"), ids(ListView(show = ListShow.You)))
        assertEquals(listOf("asks", "quiet"), ids(ListView(show = ListShow.You), open = "quiet"))
    }

    @Test fun waitingForAReply_youWroteLastAndItIsNotDone() {
        assertEquals(listOf("mine"), ids(ListView(show = ListShow.Them)))
        assertEquals(listOf("closed", "mine"), ids(ListView(show = ListShow.Them), open = "closed"))
    }
}
