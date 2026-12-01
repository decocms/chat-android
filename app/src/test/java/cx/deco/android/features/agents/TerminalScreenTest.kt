package cx.deco.android.features.agents

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TerminalScreenTest {
    private fun screen(cols: Int = 20, rows: Int = 5, vararg chunks: String) =
        TerminalScreen(cols, rows).apply { chunks.forEach(::feed) }

    @Test
    fun `plain output with CR LF, backspace and the prompt before the cursor`() {
        val t = screen(chunks = arrayOf("$ ls\r\nfile\r\n$ ab", "\bc "))
        assertEquals("$ ls\nfile\n$ ac", t.text().trimEnd())
        assertEquals(2, t.cursorRow)
        assertEquals(5, t.cursorCol)
        // The cursor's row keeps the blank it typed: "$ ac " is what is before the cursor.
        assertEquals("$ ac ", t.lines()[2].joinToString("") { it.text })
    }

    @Test
    fun `SGR colors and attributes become runs`() {
        val t = screen(chunks = arrayOf("\u001b[1;31merr\u001b[0m ok \u001b[38;5;208mx\u001b[38;2;1;2;3my\u001b[7mz"))
        val runs = t.lines()[0]
        assertEquals(listOf("err", " ok ", "x", "y", "z"), runs.map { it.text })
        assertEquals(TerminalScreen.Style(fg = 1, bold = true), runs[0].style)
        assertEquals(TerminalScreen.PLAIN, runs[1].style)
        assertEquals(208, runs[2].style.fg)
        assertEquals(TerminalScreen.rgb(1, 2, 3), runs[3].style.fg)
        assertTrue(runs[4].style.inverse)
        assertEquals(0xff8700, TerminalScreen.argb(208))
        assertEquals(0x010203, TerminalScreen.argb(TerminalScreen.rgb(1, 2, 3)))
        assertNull(TerminalScreen.argb(TerminalScreen.DEFAULT))
    }

    @Test
    fun `an escape split across frames still parses`() {
        val t = screen(chunks = arrayOf("a\u001b[3", "2mb\u001b", "[0mc"))
        assertEquals(listOf("a", "b", "c"), t.lines()[0].map { it.text })
        assertEquals(2, t.lines()[0][1].style.fg)
    }

    @Test
    fun `cursor moves, erase in line and display`() {
        val t = screen(chunks = arrayOf("hello world\u001b[1;7H\u001b[K", "\u001b[3;2Hx\u001b[2;1H\u001b[J"))
        assertEquals("hello", t.text().trimEnd())
        assertEquals(1, t.cursorRow)
        assertEquals(0, t.cursorCol)
    }

    @Test
    fun `autowrap and scrolling push lines into the scrollback`() {
        val t = screen(cols = 4, rows = 2, chunks = arrayOf("abcdef\r\ng\r\nh"))
        assertEquals("abcd\nef\ng\nh", t.text())
        assertEquals(3, t.cursorLine)
    }

    @Test
    fun `the alternate screen hides the shell and gives it back`() {
        val t = screen(chunks = arrayOf("$ top\r\n", "\u001b[?1049h\u001b[?25l\u001b[HTOP"))
        assertTrue(t.alternate)
        assertEquals("TOP", t.text().trimEnd())
        assertNull(t.cursorLine)
        t.feed("\u001b[?1049l\u001b[?25h")
        assertFalse(t.alternate)
        assertEquals("$ top", t.text().trimEnd())
        assertEquals(1, t.cursorRow)
    }

    @Test
    fun `insert and delete characters, OSC titles swallowed`() {
        val t = screen(chunks = arrayOf("\u001b]0;title\u0007abcd\u001b[1;2H\u001b[2P", "\u001b[1@Z"))
        assertEquals("aZd", t.text().trimEnd())
    }

    @Test
    fun `scroll region keeps the lines outside it`() {
        val t = screen(cols = 5, rows = 4, chunks = arrayOf("top\r\n1\r\n2\r\nbot", "\u001b[2;3r\u001b[3;1H\n"))
        assertEquals(listOf("top", "2", "", "bot"), t.text().split("\n"))
    }

    @Test
    fun `resize keeps the cursor's line on screen`() {
        val t = screen(cols = 10, rows = 4, chunks = arrayOf("a\r\nb\r\nc\r\nd"))
        t.resize(10, 2)
        assertEquals(1, t.cursorRow)
        assertEquals("a\nb\nc\nd", t.text())
    }

    @Test
    fun `the cursor is drawn as an inverse block after the text`() {
        val line = terminalLine(listOf(TerminalScreen.Run("$ ", TerminalScreen.PLAIN)), cursorCol = 2)
        assertEquals("$  ", line.text)
        assertEquals(1, line.spanStyles.count { it.start == 2 && it.end == 3 })
        val inside = terminalLine(listOf(TerminalScreen.Run("abc", TerminalScreen.PLAIN)), cursorCol = 1)
        assertEquals("abc", inside.text)
        assertTrue(inside.spanStyles.any { it.start == 1 && it.end == 2 })
    }
}
