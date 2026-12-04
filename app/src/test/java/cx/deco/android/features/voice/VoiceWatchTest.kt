package cx.deco.android.features.voice

import cx.deco.android.core.chat.Ack
import cx.deco.android.core.chat.Epic
import cx.deco.android.core.chat.Message
import cx.deco.android.core.chat.RoomState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** voice.status: started and finished, from the room's acks and posts. */
class VoiceWatchTest {
    private val now = 1_800_000_000_000L
    private val me = "dex@x"
    private val sent = listOf(VoiceWatch.Sent(10, (now - 60_000).toDouble()))

    private fun msg(id: Long, thread: String = "e1", agent: Boolean = true, author: String = me, text: String = "feito", tag: String? = null, choices: String? = null) =
        Message(id = id, thread = thread, author = author, ts = (now - 30_000 + id).toDouble(), text = text, kind = if (agent) "agent" else null, tag = tag, choices = choices)

    private fun ack(id: Long, status: String, ago: Long = 10_000, email: String = me, note: String? = null) =
        Ack(msgId = id, email = email, who = "Claude", status = status, ts = (now - ago).toDouble(), note = note)

    private fun state(messages: List<Message> = emptyList(), acks: List<Ack> = emptyList(), epics: List<Epic> = emptyList()) =
        RoomState(me = me, byId = (messages + msg(10, agent = false, text = "roda os testes")).associateBy { it.id }, acks = acks, epics = epics)

    private fun check(s: RoomState, list: List<VoiceWatch.Sent> = sent) = VoiceWatch.check(s, me, "e1", list, now)

    @Test fun nothingYet() {
        assertEquals(VoiceWatch.Signal(), check(state()))
    }

    @Test fun doingIsStartedAndAProgressPostIsNotTheEnd() {
        val s = check(state(listOf(msg(11, text = "começando")), listOf(ack(10, "doing"))))
        assertTrue(s.started)
        assertNull(s.finish)
    }

    @Test fun aPostWithDoneFinishes() {
        val s = check(state(listOf(msg(11, text = "começando"), msg(12, text = "PR aberto", tag = "done")), listOf(ack(10, "doing"))))
        assertEquals(VoiceWatch.Finish.Post(msg(12, text = "PR aberto", tag = "done"), "post:12"), s.finish)
    }

    @Test fun choicesFinish() {
        val s = check(state(listOf(msg(11, text = "Qual?", choices = """{"options":["a","b"]}""")), listOf(ack(10, "doing"))))
        assertEquals("post:11", s.finish?.key)
    }

    @Test fun ackDoneFinishesWithTheLastAnswer() {
        val s = check(state(listOf(msg(11, text = "resposta")), listOf(ack(10, "done"))))
        assertEquals("post:11", s.finish?.key)
        // The same answer before and after its ack done is one finish (same key).
        assertEquals(check(state(listOf(msg(11, text = "resposta")))).finish?.key, s.finish?.key)
    }

    @Test fun ackIdleWithoutAPostFinishesQuietly() {
        val s = check(state(acks = listOf(ack(10, "idle"))))
        assertEquals(VoiceWatch.Finish.Post(null, "ack:10:${(now - 10_000).toDouble()}"), s.finish)
    }

    @Test fun blockedFinishesWithItsNote() {
        val s = check(state(acks = listOf(ack(10, "doing", ago = 20_000), ack(10, "blocked", note = "permitir push?"))))
        val finish = s.finish as VoiceWatch.Finish.Blocked
        assertEquals("permitir push?", finish.note)
    }

    @Test fun otherPeoplesAgentsAndHumansDontCount() {
        val s = check(state(listOf(msg(11, author = "ana@x", tag = "done"), msg(12, agent = false, author = "ana@x")), listOf(ack(10, "done", email = "ana@x"))))
        assertNull(s.finish)
        assertFalse(s.started)
    }

    @Test fun theThreadTheAgentOpenedFromTheMessageCounts() {
        val epic = Epic(id = "e9", title = "Testes", fromMsg = 10)
        val s = VoiceWatch.check(state(listOf(msg(11, thread = "e9", tag = "done")), epics = listOf(epic)), me, "main", sent, now)
        assertEquals("post:11", s.finish?.key)
        // Another thread's answer does not.
        assertNull(VoiceWatch.check(state(listOf(msg(11, thread = "e7", tag = "done"))), me, "main", sent, now).finish)
    }

    @Test fun anAnswerBeforeTheQueuedMessageDoesNotEndIt() {
        // 10 sent, the agent answered (11), then 12 was queued: 11 alone is not the end of 12.
        val queued = sent + VoiceWatch.Sent(12, (now - 20_000).toDouble())
        val s = state(listOf(msg(11, text = "feito", tag = "done"), msg(12, agent = false, text = "e o lint?")), listOf(ack(10, "done")))
        assertNull(check(s, queued).finish)
    }

    @Test fun aStaleDoingNoLongerHoldsTheAnswer() {
        val s = check(state(listOf(msg(11, text = "resposta")), listOf(ack(10, "doing", ago = 21 * 60_000L))))
        assertTrue(s.started)
        // The ack on the last message still says doing: not the end.
        assertNull(s.finish)
        val answered = check(state(listOf(msg(11, text = "resposta"))))
        assertEquals("post:11", answered.finish?.key)
    }
}
