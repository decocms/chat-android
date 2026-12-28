package cx.deco.android.features.room

import cx.deco.android.core.chat.Epic
import cx.deco.android.core.chat.Message
import cx.deco.android.core.chat.RoomState
import cx.deco.android.designsystem.DecoColors
import cx.deco.android.features.chat.richContext
import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * room-sidebar.thread-card-news (decocms/chat#1615): "N novas" only on a thread Ana follows (web `followsThread`), and
 * N is the "N mensagens não lidas" line's number (web `unreadIn`). The room of the web's screens: "Lançamento" (Ana
 * wrote there), "Notas" (only Bruno), "Revisão" (Bruno @mentions Ana), "Checklist" (Ana's, done).
 */
class ThreadCardNewsTest {
    private val ana = "ana@x"
    private val bruno = "bruno@x"

    private val state = RoomState(
        me = ana,
        loaded = true,
        epics = listOf(
            Epic("launch", owner = bruno, fromMsg = 1),
            Epic("notes", owner = bruno, fromMsg = 2),
            Epic("review", owner = bruno, fromMsg = 3),
            Epic("check", owner = ana, fromMsg = 4, done = true),
            Epic("mine", owner = ana, fromMsg = 5),
            Epic("agent", owner = bruno, fromMsg = 6),
            Epic("dismissed", owner = ana, fromMsg = 7),
            Epic("refs", owner = bruno, fromMsg = 8),
        ),
        byId = listOf(
            Message(1, author = bruno, text = "Lançamento"),
            Message(2, author = bruno, text = "Notas"),
            Message(3, author = bruno, text = "Revisão"),
            Message(4, author = ana, text = "Checklist"),
            Message(5, author = ana, text = "Meu"),
            Message(6, author = bruno, text = "Agente"),
            Message(7, author = ana, text = "Dispensada"),
            Message(8, author = bruno, text = "Refs"),
            // Read point: 20. Ana wrote in "launch" before it; Bruno wrote 3 after it, then Ana once more.
            Message(10, thread = "launch", author = ana, text = "vamos"),
            Message(21, thread = "launch", author = bruno, text = "a"),
            Message(22, thread = "launch", author = bruno, text = "b"),
            Message(23, thread = "launch", author = ana, text = "minha"),
            Message(24, thread = "launch", author = bruno, text = "c"),
            Message(25, thread = "notes", author = bruno, text = "só eu"),
            Message(26, thread = "review", author = bruno, text = "@ana olha isso"),
            Message(27, thread = "review", author = bruno, text = "e isso"),
            Message(28, thread = "check", author = bruno, text = "ok"),
            Message(29, thread = "mine", author = bruno, text = "oi"),
            // Ana's agent wrote in "agent" (an agent's line has its owner as author), then Bruno.
            Message(11, thread = "agent", author = ana, kind = "agent", text = "feito"),
            Message(30, thread = "agent", author = bruno, text = "valeu"),
            Message(31, thread = "dismissed", author = bruno, text = "x"),
            Message(32, thread = "refs", author = bruno, text = "[@Ana](https://chat.decocms.com/u/u1)", refs = Message.Refs(people = listOf(Message.RefPerson(ana)))),
        ).associateBy { it.id },
        unreadThreads = setOf("launch", "notes", "review", "check", "mine", "agent", "dismissed", "refs"),
        dismissedThreads = setOf("dismissed"),
    )
    private val context = richContext(state, "r")

    private fun news(thread: String, s: RoomState = state, point: Long? = 20, seen: Long? = null) =
        ThreadCardNews.of(s, s.epic(thread)!!, context, point, seen)

    @Test fun followsWhenYouMadeItWroteThereYourAgentWroteOrYouWereMentioned() {
        assertTrue(ThreadCardNews.follows(state, state.epic("launch")!!, context)) // wrote
        assertTrue(ThreadCardNews.follows(state, state.epic("mine")!!, context)) // made it
        assertTrue(ThreadCardNews.follows(state, state.epic("agent")!!, context)) // your agent wrote
        assertTrue(ThreadCardNews.follows(state, state.epic("review")!!, context)) // @ana in the text
        assertTrue(ThreadCardNews.follows(state, state.epic("refs")!!, context)) // the refs name Ana
        assertFalse(ThreadCardNews.follows(state, state.epic("notes")!!, context)) // only Bruno
    }

    @Test fun aMentionInTheOriginMessageFollowsToo() {
        val s = state.copy(byId = state.byId + (2L to Message(2, author = bruno, text = "Notas @ana")))
        assertTrue(ThreadCardNews.follows(s, s.epic("notes")!!, richContext(s, "r")))
    }

    @Test fun doneOrDismissedIsNeverFollowed() {
        assertFalse(ThreadCardNews.follows(state, state.epic("check")!!, context))
        assertFalse(ThreadCardNews.follows(state, state.epic("dismissed")!!, context))
        assertEquals(0, news("check"))
        assertEquals(0, news("dismissed"))
    }

    @Test fun theNumberIsTheUnreadLinesAfterTheReadPoint_notYours() {
        assertEquals(3, news("launch")) // 21, 22, 24: Ana's own 23 does not count
        assertEquals(2, news("review"))
        assertEquals(1, news("mine"))
        assertEquals(0, news("notes")) // not followed: no pill
    }

    @Test fun itIsTheSameNumberAsTheUnreadLineWhenTheThreadOpens() {
        val messages = state.messages("launch")
        val point = cx.deco.android.features.chat.NewMessages.readPoint(20, null)
        val divider = cx.deco.android.features.chat.NewMessages.firstUnread(messages, point, ana)!!
        assertEquals(cx.deco.android.features.chat.NewMessages.unreadCount(messages, divider, ana), news("launch"))
    }

    @Test fun itGoesOnceRead() {
        assertEquals(0, news("launch", seen = 24)) // you saw the thread to its end in this session
        assertEquals(0, news("launch", s = state.copy(unreadThreads = state.unreadThreads - "launch"))) // the room says read
        assertEquals(0, news("launch", point = 24))
    }

    @Test fun anUnknownReadPointShowsNoPill_asTheLineDoesNotShow() {
        assertEquals(0, news("launch", point = null))
    }

    @Test fun brandLimeTextIsTheWebsToken() {
        assertEquals(Color(0xFF4A6B00), DecoColors.Light.brandLimeText)
        assertEquals(Color(0xFFD0EC1A), DecoColors.Dark.brandLimeText)
    }
}
