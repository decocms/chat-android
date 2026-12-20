package cx.deco.android.core.ui

import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Locale

/** Every thread list's time is web `rowAgo` (decocms/chat#1524): "3 h", never "2h", a clock or a date. */
class RowAgoTest {
    private val now = 1_800_000_000_000L
    private val pt = Locale.forLanguageTag("pt-BR")
    private fun ago(minutes: Double, locale: Locale = pt) = RelativeTime.rowAgo(now - minutes * 60_000, now, locale)

    @Test
    fun `agora, minutes, hours and days, rounded`() {
        assertEquals("agora", ago(0.4))
        assertEquals("now", ago(0.4, Locale.ENGLISH))
        assertEquals("5 min", ago(5.0))
        assertEquals("3 h", ago(160.0))
        assertEquals("2 d", ago(60.0 * 24 * 2))
        assertEquals("10 d", ago(60.0 * 24 * 10))
    }
}
