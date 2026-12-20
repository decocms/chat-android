package cx.deco.android.features.room

import cx.deco.android.core.chat.Epic
import cx.deco.android.core.chat.Message
import cx.deco.android.core.chat.RoomState
import cx.deco.android.core.chat.SentActivity
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * room-sidebar.order (web inbox.ts inboxView + lib/conversationOrder.ts): the wide sidebar and the phone's panel list
 * the room's threads by their latest activity alone, unread or not (decocms/chat#1523), done and open mixed in Todas; a thread you just sent
 * in (inbox.send-to-top, web inboxRows `sending`) goes up at once.
 */
class RoomThreadOrderTest {
    /** Seconds, as the room sends an epic's `created`; messages and sends are in milliseconds. */
    private val T = 1_700_000_000.0

    private val state = RoomState(
        me = "me@x",
        loaded = true,
        epics = listOf(
            Epic("old", owner = "me@x", created = T + 100),
            Epic("done", owner = "me@x", done = true, created = T + 200),
            Epic("new", owner = "me@x", created = T + 300),
            Epic("unread", owner = "ana@x", created = T + 50),
            Epic("gone", owner = "me@x", created = T + 900, archived = true),
        ),
        byId = mapOf(1L to Message(1, thread = "done", author = "ana@x", ts = (T + 500) * 1000)),
        unreadThreads = setOf("unread"),
    )

    @Test fun todasIsByLatestActivityAlone_unreadOrNot_doneMixedIn() {
        val ids = PhoneThreads.all(state, null, "r").map { it.epic.id }
        assertEquals(listOf("done", "new", "old", "unread"), ids)
    }

    @Test fun paraVoceLeavesTheDoneOut() {
        assertEquals(listOf("new", "old"), PhoneThreads.forYou(state, null, "r").map { it.epic.id })
    }

    @Test fun aSendInAThreadMovesItUpAtOnce() {
        val activity = SentActivity.bump(emptyMap(), emptyList(), "r", "old", now = (T + 1_000) * 1000) +
            (SentActivity.key("other", "new") to (T + 2_000) * 1000)
        val sending = PhoneThreads.sending(activity, "r")
        assertEquals(mapOf("old" to (T + 1_000) * 1000), sending)
        assertEquals(listOf("old", "done", "new", "unread"), PhoneThreads.all(state, null, "r", sending).map { it.epic.id })
        assertEquals(listOf("old", "new"), PhoneThreads.forYou(state, null, "r", sending).map { it.epic.id })
    }
}
