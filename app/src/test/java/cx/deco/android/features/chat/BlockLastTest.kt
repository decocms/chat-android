package cx.deco.android.features.chat

import cx.deco.android.core.chat.Message
import cx.deco.android.core.chat.Message.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The 8 under a body that ends in buttons, a card or a poll (deco.chat thread 0f346c0a): the same author's next line
 * has no gap of its own, so without it the line touched the buttons.
 */
class BlockLastTest {
    private val options = """{"options":["Sim","Não"]}"""
    private fun agent(text: String = "Mostro o preço?", choices: String? = options, card: String? = null, poll: String? = null) =
        Message(1, author = "ana@example.test", text = text, kind = "agent", choices = choices, card = card, poll = poll)

    @Test fun choicesEndTheBody() = assertTrue(blockLast(agent()))

    @Test fun aCardOrAPollWithNoTextEndsTheBody() {
        assertTrue(blockLast(agent(text = "", choices = null, card = """{"root":"c","elements":{}}""")))
        assertTrue(blockLast(agent(text = "", choices = null, poll = "p1")))
    }

    @Test fun textEndsTheBody() {
        assertFalse(blockLast(agent(choices = null)))
        // a card is drawn above the text: the text is last
        assertFalse(blockLast(agent(choices = null, card = """{"root":"c","elements":{}}""")))
    }

    @Test fun filesOrEditedEndTheBodyInstead() {
        assertFalse(blockLast(agent().copy(files = listOf(File("f1", "a.png", "image/png")))))
        assertFalse(blockLast(agent().copy(edited = true)))
        assertFalse(blockLast(agent(text = "Olha https://x.com/deco_cx/status/1869")))
    }

    @Test fun aPersonsChoicesAreNotDrawn() =
        assertFalse(blockLast(agent().copy(kind = null)))
}
