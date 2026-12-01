package cx.deco.android.core.ui

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.temporal.ChronoUnit
import java.util.Locale

/**
 * Times as iOS shows them, pt-BR first and English. Pure (no Android), so the
 * JVM tests pin every branch. Timestamps are the wire's milliseconds.
 */
object RelativeTime {
    private fun pt(locale: Locale) = locale.language == "pt"

    /**
     * A room row's time (iOS `RoomRow.when`, WhatsApp-style): the hour today,
     * "Ontem", the weekday this week, else the date (dd/MM/yy).
     */
    fun listTime(ms: Double, now: Long = System.currentTimeMillis(), zone: ZoneId = ZoneId.systemDefault(), locale: Locale = Locale.getDefault()): String {
        val at = Instant.ofEpochMilli(ms.toLong()).atZone(zone)
        val days = ChronoUnit.DAYS.between(at.toLocalDate(), Instant.ofEpochMilli(now).atZone(zone).toLocalDate())
        return when {
            days <= 0L -> clock(ms, zone, locale)
            days == 1L -> if (pt(locale)) "Ontem" else "Yesterday"
            days < 7L -> DateTimeFormatter.ofPattern("EEEE", locale).format(at)
            else -> DateTimeFormatter.ofPattern("dd/MM/yy", locale).format(at)
        }
    }

    /** The hour and minute (a message's time), in the locale's short style ("14:05", "2:05 PM"). */
    fun clock(ms: Double, zone: ZoneId = ZoneId.systemDefault(), locale: Locale = Locale.getDefault()): String =
        DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(locale).format(Instant.ofEpochMilli(ms.toLong()).atZone(zone))

    /** The timeline's day separator (iOS `DaySeparator`): "Hoje", "Ontem", else "terça-feira, 1 de dezembro". */
    fun day(ms: Double, now: Long = System.currentTimeMillis(), zone: ZoneId = ZoneId.systemDefault(), locale: Locale = Locale.getDefault()): String {
        val date = Instant.ofEpochMilli(ms.toLong()).atZone(zone).toLocalDate()
        val days = ChronoUnit.DAYS.between(date, Instant.ofEpochMilli(now).atZone(zone).toLocalDate())
        return when (days) {
            0L -> if (pt(locale)) "Hoje" else "Today"
            1L -> if (pt(locale)) "Ontem" else "Yesterday"
            else -> DateTimeFormatter.ofPattern(if (pt(locale)) "EEEE, d 'de' MMMM" else "EEEE, MMMM d", locale).format(date)
        }
    }

    /**
     * "há 5 min" / "5 min ago", "em 2 h" / "in 2 h" (iOS `.relative(presentation: .named)`):
     * agora, minutes, hours, ontem/amanhã, days up to a month, then the date.
     */
    fun relative(ms: Double, now: Long = System.currentTimeMillis(), zone: ZoneId = ZoneId.systemDefault(), locale: Locale = Locale.getDefault()): String {
        val pt = pt(locale)
        val delta = now - ms.toLong()
        val future = delta < 0
        val seconds = kotlin.math.abs(delta) / 1000
        fun phrase(n: Long, ptUnit: String, enUnit: String) = when {
            pt && future -> "em $n $ptUnit"
            pt -> "há $n $ptUnit"
            future -> "in $n $enUnit"
            else -> "$n $enUnit ago"
        }
        val days = kotlin.math.abs(
            ChronoUnit.DAYS.between(Instant.ofEpochMilli(ms.toLong()).atZone(zone).toLocalDate(), Instant.ofEpochMilli(now).atZone(zone).toLocalDate()),
        )
        return when {
            seconds < 60 -> if (pt) "agora" else "now"
            seconds < 3_600 -> phrase(seconds / 60, "min", "min")
            seconds < 86_400 && days == 0L -> phrase(seconds / 3_600, "h", "h")
            days == 1L -> when {
                future -> if (pt) "amanhã" else "tomorrow"
                else -> if (pt) "ontem" else "yesterday"
            }
            days < 30 -> phrase(maxOf(days, 1), if (days == 1L) "dia" else "dias", if (days == 1L) "day" else "days")
            else -> DateTimeFormatter.ofPattern("dd/MM/yy", locale).format(Instant.ofEpochMilli(ms.toLong()).atZone(zone))
        }
    }
}
