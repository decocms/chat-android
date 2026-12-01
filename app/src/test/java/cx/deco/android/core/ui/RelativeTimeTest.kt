package cx.deco.android.core.ui

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.Locale

class RelativeTimeTest {
    private val zone = ZoneId.of("America/Sao_Paulo")
    private val pt = Locale.forLanguageTag("pt-BR")
    private val en = Locale.US

    private fun ms(y: Int, mo: Int, d: Int, h: Int = 12, mi: Int = 0) =
        LocalDateTime.of(y, mo, d, h, mi).atZone(zone).toInstant().toEpochMilli()

    // Tuesday, 1 Dec 2026, 14:30.
    private val now = ms(2026, 12, 1, 14, 30)

    @Test fun listTimeIsWhatsAppStyle() {
        assertEquals("09:05", RelativeTime.listTime(ms(2026, 12, 1, 9, 5).toDouble(), now, zone, pt))
        assertEquals("9:05 AM", RelativeTime.listTime(ms(2026, 12, 1, 9, 5).toDouble(), now, zone, en).replace(' ', ' '))
        // Yesterday by the calendar, even 15 hours ago.
        assertEquals("Ontem", RelativeTime.listTime(ms(2026, 11, 30, 23, 30).toDouble(), now, zone, pt))
        assertEquals("Yesterday", RelativeTime.listTime(ms(2026, 11, 30).toDouble(), now, zone, en))
        assertEquals("sexta-feira", RelativeTime.listTime(ms(2026, 11, 27).toDouble(), now, zone, pt))
        assertEquals("Friday", RelativeTime.listTime(ms(2026, 11, 27).toDouble(), now, zone, en))
        assertEquals("24/11/26", RelativeTime.listTime(ms(2026, 11, 24).toDouble(), now, zone, pt))
    }

    @Test fun daySeparator() {
        assertEquals("Hoje", RelativeTime.day(ms(2026, 12, 1, 0, 1).toDouble(), now, zone, pt))
        assertEquals("Ontem", RelativeTime.day(ms(2026, 11, 30).toDouble(), now, zone, pt))
        assertEquals("sexta-feira, 27 de novembro", RelativeTime.day(ms(2026, 11, 27).toDouble(), now, zone, pt))
        assertEquals("Friday, November 27", RelativeTime.day(ms(2026, 11, 27).toDouble(), now, zone, en))
    }

    @Test fun relativePastAndFuture() {
        assertEquals("agora", RelativeTime.relative((now - 30_000).toDouble(), now, zone, pt))
        assertEquals("há 5 min", RelativeTime.relative((now - 5 * 60_000).toDouble(), now, zone, pt))
        assertEquals("5 min ago", RelativeTime.relative((now - 5 * 60_000).toDouble(), now, zone, en))
        assertEquals("há 2 h", RelativeTime.relative((now - 2 * 3_600_000).toDouble(), now, zone, pt))
        assertEquals("em 2 h", RelativeTime.relative((now + 2 * 3_600_000).toDouble(), now, zone, pt))
        assertEquals("ontem", RelativeTime.relative(ms(2026, 11, 30, 20).toDouble(), now, zone, pt))
        assertEquals("amanhã", RelativeTime.relative(ms(2026, 12, 2, 9).toDouble(), now, zone, pt))
        assertEquals("há 4 dias", RelativeTime.relative(ms(2026, 11, 27).toDouble(), now, zone, pt))
        assertEquals("4 days ago", RelativeTime.relative(ms(2026, 11, 27).toDouble(), now, zone, en))
        assertEquals("01/10/26", RelativeTime.relative(ms(2026, 10, 1).toDouble(), now, zone, pt))
    }
}
