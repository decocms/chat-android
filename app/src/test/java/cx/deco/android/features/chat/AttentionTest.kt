package cx.deco.android.features.chat

import cx.deco.android.core.chat.Me
import cx.deco.android.core.chat.Message
import org.junit.Assert.assertEquals
import org.junit.Test

/** chat.attention-rows: the same cases as web model.ts answeredByReader with Message.svelte waiting/mentionsMe. */
class AttentionTest {
    private val me = "me@deco.cx"
    private val ana = "ana@deco.cx"
    private val room = "r1"
    private val waits = listOf(Me.Wait(bookId = room, ref = "m2"))
    private val context = RichContext(me = setOf("me"))

    private fun rows(vararg lines: Message, reactedNow: Set<Long> = emptySet(), sending: String? = null) =
        unansweredRows(lines.toList(), me, "main", room, waits, context, sending, reactedNow)

    @Test fun aWaitIsOrangeAndAMentionPurple() {
        val got = rows(Message(1, author = ana, text = "hi @me"), Message(2, author = ana, text = "hi @me, ok?"))
        assertEquals(mapOf(1L to RowAttention.Mention, 2L to RowAttention.Wait), got)
    }

    @Test fun yourLineAfterItClearsEveryEarlierRow() {
        val got = rows(Message(1, author = ana, text = "hi @me"), Message(2, author = ana), Message(3, author = me, text = "sure"))
        assertEquals(emptyMap<Long, RowAttention>(), got)
    }

    @Test fun yourReactionClearsOnlyItsRow() {
        val got = rows(Message(1, author = ana, text = "hi @me"), Message(2, author = ana, reactions = mapOf("👍" to listOf(me))))
        assertEquals(mapOf(1L to RowAttention.Mention), got)
    }

    @Test fun aReactionOnItsWayClearsAtOnce() {
        val got = rows(Message(1, author = ana, text = "hi @me"), Message(2, author = ana), reactedNow = setOf(2L))
        assertEquals(mapOf(1L to RowAttention.Mention), got)
    }

    @Test fun aSendOnItsWayClearsTheThread() {
        assertEquals(emptyMap<Long, RowAttention>(), rows(Message(2, author = ana), sending = "main"))
    }

    @Test fun yourAgentsLineIsNotAnAnswer() {
        val got = rows(Message(2, author = ana), Message(3, author = me, kind = "agent", text = "on it"))
        assertEquals(mapOf(2L to RowAttention.Wait), got)
    }
}
