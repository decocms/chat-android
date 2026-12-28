package cx.deco.android.features.chat

import cx.deco.android.core.ui.RelativeTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.Locale

/** chat.day-pill: its text (web `pillLabel`, desktop `pill_label`) and which row it speaks for (web DayPill `measure`). */
class DayPillTest {
    private val zone = ZoneId.of("America/Sao_Paulo")
    private val pt = Locale.forLanguageTag("pt-BR")
    private val en = Locale.ENGLISH
    /** Wednesday, 23 Dec 2026, 15:00. */
    private val now = LocalDateTime.of(2026, 12, 23, 15, 0).atZone(zone).toInstant().toEpochMilli()
    private fun at(y: Int, m: Int, d: Int, h: Int = 10) = LocalDateTime.of(y, m, d, h, 0).atZone(zone).toInstant().toEpochMilli().toDouble()
    private fun pill(ts: Double, locale: Locale = pt) = RelativeTime.pill(ts, now, zone, locale)

    @Test
    fun `today and yesterday are the divider's words`() {
        assertEquals("Hoje", pill(at(2026, 12, 23, 0)))
        assertEquals("Ontem", pill(at(2026, 12, 22, 23)))
        assertEquals("Today", pill(at(2026, 12, 23), en))
        assertEquals("Yesterday", pill(at(2026, 12, 22), en))
        assertEquals(RelativeTime.day(at(2026, 12, 22), now, zone, pt), pill(at(2026, 12, 22)))
    }

    @Test
    fun `2 to 6 days ago is the weekday, without -feira`() {
        assertEquals("Segunda", pill(at(2026, 12, 21)))
        assertEquals("Sábado", pill(at(2026, 12, 19)))
        assertEquals("Quinta", pill(at(2026, 12, 17)))
        assertEquals("Monday", pill(at(2026, 12, 21), en))
    }

    @Test
    fun `a week or more ago is the short date, with the year only when it is another`() {
        // 7 days ago is today's weekday: a date, not "Quarta".
        assertEquals("16 dez", pill(at(2026, 12, 16)))
        assertEquals("Dec 16", pill(at(2026, 12, 16), en))
        assertEquals("29 dez 2021", pill(at(2021, 12, 29)))
        assertEquals("Dec 29, 2021", pill(at(2021, 12, 29), en))
        assertEquals("3 mar", pill(at(2026, 3, 3)))
    }

    // A 1000 px list; offsets from its bottom (reversed). Line 20, band 40: the pill sits at 960 - 1000.
    private val top = 1000
    private fun pick(vararg rows: DayPill.Row) = DayPill.at(rows.toList(), top, 20, 40)

    @Test
    fun `it speaks for the row under its line`() {
        // Bottom to top: a (0-400), b (400-990, under the line at 980), c (990-1200, above the top).
        assertEquals(2.0, pick(DayPill.Row(0, 400, 1.0), DayPill.Row(400, 590, 2.0), DayPill.Row(990, 210, 3.0))!!, 0.0)
        // A row whose top is right on the line is the one; a pixel under it, the row above.
        assertEquals(2.0, pick(DayPill.Row(0, 400, 1.0), DayPill.Row(400, 580, 2.0), DayPill.Row(980, 210, 3.0))!!, 0.0)
        assertEquals(3.0, pick(DayPill.Row(0, 400, 1.0), DayPill.Row(400, 579, 2.0), DayPill.Row(979, 210, 3.0))!!, 0.0)
        // Nothing reaches the line (a short list): the topmost.
        assertEquals(2.0, pick(DayPill.Row(0, 100, 1.0), DayPill.Row(100, 100, 2.0))!!, 0.0)
    }

    @Test
    fun `it hides over a day divider, and with no message`() {
        // The divider of the topmost day inside the band (960-1000).
        assertNull(pick(DayPill.Row(0, 900, 1.0), DayPill.Row(900, 70, null, day = true), DayPill.Row(970, 300, 0.5)))
        // A divider just under the band: the pill shows.
        assertEquals(0.5, pick(DayPill.Row(0, 900, 1.0), DayPill.Row(900, 50, null, day = true), DayPill.Row(950, 300, 0.5))!!, 0.0)
        assertNull(pick())
    }
}
