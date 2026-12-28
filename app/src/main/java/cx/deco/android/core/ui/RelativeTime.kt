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

    /**
     * A thread row's time, the same in every list of threads (web room-sidebar/inbox.ts `rowAgo`, decocms/chat#1524):
     * "agora" ("now"), "5 min", "3 h", "2 d", rounded; no clock, no "Ontem", no date.
     */
    fun rowAgo(ms: Double, now: Long = System.currentTimeMillis(), locale: Locale = Locale.getDefault()): String {
        val minutes = Math.round((now - ms) / 60_000.0)
        return when {
            minutes < 1 -> if (pt(locale)) "agora" else "now"
            minutes < 60 -> "$minutes min"
            minutes < 1_440 -> "${Math.round(minutes / 60.0)} h"
            else -> "${Math.round(minutes / 1_440.0)} d"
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
     * The floating day pill's text (chat.day-pill; web model.ts `pillLabel`, desktop dayline.rs `pill_label`): [day]'s
     * "Hoje" / "Ontem", the weekday 2 to 6 days ago ("Terça", "Tuesday"; 7 days ago is today's weekday), else the
     * short date ("16 dez", "29 dez 2021"; "Dec 16", "Dec 29, 2021").
     */
    fun pill(ms: Double, now: Long = System.currentTimeMillis(), zone: ZoneId = ZoneId.systemDefault(), locale: Locale = Locale.getDefault()): String {
        val date = Instant.ofEpochMilli(ms.toLong()).atZone(zone).toLocalDate()
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        val days = ChronoUnit.DAYS.between(date, today)
        if (days == 0L || days == 1L) return day(ms, now, zone, locale)
        if (days in 2L..6L) {
            val weekday = DateTimeFormatter.ofPattern("EEEE", locale).format(date).removeSuffix("-feira")
            return weekday.replaceFirstChar { it.titlecase(locale) }
        }
        val year = date.year != today.year
        if (pt(locale)) {
            // "29 dez 2021", not "29 de dez. de 2021".
            val month = DateTimeFormatter.ofPattern("MMM", locale).format(date).removeSuffix(".").lowercase(locale)
            return if (year) "${date.dayOfMonth} $month ${date.year}" else "${date.dayOfMonth} $month"
        }
        return DateTimeFormatter.ofPattern(if (year) "MMM d, yyyy" else "MMM d", locale).format(date)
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
