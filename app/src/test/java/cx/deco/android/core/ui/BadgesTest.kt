package cx.deco.android.core.ui

import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BadgesTest {
    @Test fun `counts stop at 99+`() {
        assertEquals("1", Badges.count(1))
        assertEquals("99", Badges.count(99))
        assertEquals("99+", Badges.count(100))
        assertEquals("99+", Badges.count(12_345))
        assertEquals("0", Badges.count(-3))
    }

    @Test fun `one character is a circle, more is a pill`() {
        assertTrue(Badges.isCircle("4"))
        assertTrue(Badges.isCircle("@"))
        assertFalse(Badges.isCircle("12"))
        assertFalse(Badges.isCircle("99+"))
    }

    /**
     * The oval badges: a Text with only a font size keeps the body's 24 sp line, so "4" in a 20 dp badge drew
     * 20×26. The badge's text must have a line exactly its size, trimmed, so the height is the badge's own.
     */
    @Test fun `badge text has no extra line height or font padding`() {
        for (size in listOf(BadgeSize.md, BadgeSize.sm, BadgeSize.xs)) {
            val font = Badges.fontSize(size)
            val style = Badges.textStyle(font)
            assertEquals(font, style.lineHeight)
            assertEquals(LineHeightStyle.Trim.Both, style.lineHeightStyle?.trim)
            assertEquals(false, style.platformStyle?.paragraphStyle?.includeFontPadding)
            // the digit fits inside the badge's height with room for the padding
            assertTrue("$size: ${font.value}sp", font.value < size.value)
        }
    }

    @Test fun `a one-digit badge is as wide as tall`() {
        // A digit at 13 sp is ~8 dp wide; with the 6 dp sides it stays inside the 20 dp minimum, so width = height.
        val digit = 13.sp.value * 0.6f
        assertTrue(digit + 2 * Badges.padding(BadgeSize.md).value <= BadgeSize.md.value)
        assertEquals(20.dp, BadgeSize.md)
        assertEquals(18.dp, BadgeSize.sm)
    }

    /** decocms/chat#1401: the thread's red badge, "@" for a mention (an m wait), else the number, by level. */
    @Test fun `a thread badge shows the at for a mention, else the count, by level`() {
        val mention = listOf("u1", "m42")
        val plain = listOf("u1", "t3")
        // Só menções: only the @.
        assertEquals(StateBadge.Mark.Mention, StateBadge.of(mention, 2, "mentions"))
        assertNull(StateBadge.of(plain, 2, "mentions"))
        // Atividade / Detalhado: the @ when there is a mention, else the number.
        assertEquals(StateBadge.Mark.Mention, StateBadge.of(mention, 2, "activity"))
        assertEquals(StateBadge.Mark.Count(2), StateBadge.of(plain, 2, "activity"))
        assertEquals(StateBadge.Mark.Count(2), StateBadge.of(plain, 2, "verbose"))
        assertNull(StateBadge.of(emptyList(), 0, "verbose"))
        // No level (a room's tile, the tray): always the number.
        assertEquals(StateBadge.Mark.Count(2), StateBadge.of(mention, 2, null))
    }

    /** decocms/chat#1409: the red badge is monospaced with tabular digits. */
    @Test fun `the red badge type is mono with tabular digits`() {
        val style = Badges.mono(Badges.textStyle(11.sp))
        assertEquals(androidx.compose.ui.text.font.FontFamily.Monospace, style.fontFamily)
        assertEquals("tnum", style.fontFeatureSettings)
    }
}
