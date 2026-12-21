package cx.deco.android.features.chat

import cx.deco.android.core.chat.Message
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** room-shell.focus-peek: web room-shell/FocusPeek.svelte `line`. */
class FocusPeekTest {
    private val labels = FocusPeek.Labels("Não enviada", "Você", "está trabalhando nisso", "estão trabalhando nisso")
    private val author: (Message) -> String = { it.author.substringBefore('@') }
    private fun msg(id: Long, author: String, ts: Double, text: String = "oi", kind: String? = null) =
        Message(id = id, author = author, ts = ts, text = text, kind = kind)

    @Test fun onlyWhatCameSinceThePaneOpened() {
        val list = listOf(msg(1, "ana@x", 100.0, "antes"), msg(2, "ana@x", 300.0, "  depois\n  disso "))
        val reply = FocusPeek.reply(list, 200.0)
        assertEquals(FocusPeek.Line("ana", "depois disso"), FocusPeek.line(reply, "me@x", null, null, emptyList(), author, labels))
        assertNull(FocusPeek.line(FocusPeek.reply(list, 400.0), "me@x", null, null, emptyList(), author, labels))
    }

    @Test fun anAgentStillWorkingSpinsBesideWhatItSaidLast() {
        val reply = msg(2, "me@x", 300.0, "feito", kind = "agent")
        assertEquals(FocusPeek.Line("me", "feito", working = true), FocusPeek.line(reply, "me@x", null, null, listOf("Claude de Ana"), author, labels))
        assertEquals(FocusPeek.Line("Claude de Ana", "está trabalhando nisso", working = true), FocusPeek.line(null, "me@x", null, null, listOf("Claude de Ana"), author, labels))
        assertEquals("estão trabalhando nisso", FocusPeek.line(null, "me@x", null, null, listOf("A", "B"), author, labels)!!.text)
    }

    @Test fun yourMessageShowsAsSentUntilSeenThenTheWorkersShow() {
        val mine = msg(3, "me@x", 300.0, "pode ir")
        assertEquals(FocusPeek.Line("Você", "pode ir", sent = true), FocusPeek.line(mine, "me@x", null, null, listOf("Claude"), author, labels))
        assertEquals(FocusPeek.Line("Claude", "está trabalhando nisso", working = true), FocusPeek.line(mine, "me@x", null, 3L, listOf("Claude"), author, labels))
        assertNull(FocusPeek.line(mine, "me@x", null, 3L, emptyList(), author, labels))
    }

    @Test fun aSendThatDidNotGoComesFirst() {
        val failed = Outbox.Item("c1", "main", "", null, emptyList(), 1.0, failed = true)
        assertEquals(FocusPeek.Line("Não enviada", "", failed = true), FocusPeek.line(msg(2, "ana@x", 300.0), "me@x", failed, null, emptyList(), author, labels))
    }
}
