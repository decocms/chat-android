package cx.deco.android.core.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** docs/replica.md Invariant 4, the rule of decocms/chat shared/replica/privacy.ts. */
class PrivateAsksTest {
    private val me = "dex@x"
    private val othersAsk = Message(id = 1, author = "ana@x", kind = "agent", text = "⏸ Seu Claude pede permissão para rodar `make`")
    private val othersQuestion = Message(id = 2, author = "ana@x", kind = "agent", text = "❓ Seu Claude pergunta: qual?")
    private val othersAnswer = Message(id = 3, author = "ana@x", text = "Aprovar", replyTo = 1)
    private val myAsk = Message(id = 4, author = me, kind = "agent", text = "⏸ Seu Claude quer seguir")
    private val myAnswer = Message(id = 5, author = me, text = "Aprovar", replyTo = 4)
    private val plain = Message(id = 6, author = "ana@x", kind = "agent", text = "Pronto: ⏸ Seu Claude no meio não conta")
    private val personSays = Message(id = 7, author = "ana@x", text = "⏸ Seu Claude pede permissão (colado por uma pessoa)")

    @Test fun anotherPersonsClaudeAskingItsHumanIsTheirs() {
        assertTrue(PrivateAsks.askForOther(me, othersAsk))
        assertTrue(PrivateAsks.askForOther(me, othersQuestion))
        assertFalse(PrivateAsks.askForOther(me, myAsk))
        assertFalse(PrivateAsks.askForOther("DEX@x", myAsk))
        // Only at the start, and only an agent's.
        assertFalse(PrivateAsks.askForOther(me, plain))
        assertFalse(PrivateAsks.askForOther(me, personSays))
        assertFalse(PrivateAsks.askForOther(me, null))
    }

    @Test fun privateToNamesTheOnePersonItIsFor() {
        assertTrue(PrivateAsks.askForOther(me, plain.copy(privateTo = "ana@x")))
        assertFalse(PrivateAsks.askForOther(me, plain.copy(privateTo = me)))
    }

    @Test fun aReplyToAnotherPersonsAskIsTheirsToo() {
        val all = listOf(othersAsk, othersQuestion, othersAnswer, myAsk, myAnswer, plain, personSays)
        assertEquals(listOf(4L, 5L, 6L, 7L), PrivateAsks.visible(me, all).map { it.id })
        // The question may already be kept (an older page, the live room) and come no more.
        assertEquals(emptyList<Long>(), PrivateAsks.visible(me, listOf(othersAnswer), mapOf(1L to othersAsk)).map { it.id })
        assertEquals(listOf(3L), PrivateAsks.visible("ana@x", listOf(othersAnswer), mapOf(1L to othersAsk)).map { it.id })
    }

    @Test fun theLiveRoomNeverTakesOne() {
        val state = RoomState().apply(
            RoomEvent.State(RoomSnapshot(me = me, messages = listOf(othersAsk, othersAnswer, myAsk, plain), epics = emptyList())),
            MAIN_THREAD,
        )
        assertEquals(listOf(4L, 6L), state.byId.keys.sorted())
        val pushed = state.apply(RoomEvent.NewMessage(othersQuestion), MAIN_THREAD).apply(RoomEvent.NewMessage(myAnswer), MAIN_THREAD)
        assertEquals(listOf(4L, 5L, 6L), pushed.byId.keys.sorted())
        val paged = pushed.apply(RoomEvent.Older(MAIN_THREAD, listOf(othersAsk, othersAnswer, personSays), more = false), MAIN_THREAD)
        assertEquals(listOf(4L, 5L, 6L, 7L), paged.byId.keys.sorted())
    }
}
