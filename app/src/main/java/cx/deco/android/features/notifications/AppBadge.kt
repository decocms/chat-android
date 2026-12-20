package cx.deco.android.features.notifications

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import cx.deco.android.MainActivity
import cx.deco.android.R
import cx.deco.android.core.chat.Me
import cx.deco.android.features.home.tabCounts

/**
 * notifications.app-icon: the icon's number is the tray's, the conversations unread for you (/api/me `counts`,
 * [tabCounts] `inbox`, web select.ts `badge(facts, "all")`), not the length of waits[]; 0 clears it (web
 * notifications/appBadge.ts `appBadgeCount` + `createAppBadge`; iOS App/Core/AppBadge.swift).
 *
 * Android has no "set the icon's number" call: a launcher draws its badge from the notifications present on
 * channels that allow it. So the number rides on one silent notification of its own channel ([CHANNEL], minimum
 * importance: no sound, no vibration, no pop-up, no status-bar icon), whose `number` is the total, posted while the
 * total is above 0 and cancelled at 0 and on sign-out. What the icon shows depends on the launcher: Pixel and stock
 * Launcher3 draw a dot (the number is in the long-press menu); Samsung One UI and others draw a number, the sum
 * over every notification present, so the conversations' own notifications can add to it while they are there.
 */
object AppBadge {
    const val CHANNEL = "app-icon"
    /** Its own tag beside [SystemNotifications]' ids, so it never replaces a room's notification. */
    private const val TAG = "app-icon"
    private const val ID = 3
    private const val GROUP = "deco-chat-app-icon"

    /** The icon's number (web `badge(facts, "all")`): the phone's tabs summed, the one count; none signed out. */
    fun count(me: Me?): Int = tabCounts(me).inbox

    /** web `createAppBadge`: hands out a number only when it changed; negative counts are 0. Pure, for the tests. */
    class Gate {
        private var shown: Int? = null

        /** The number to put on the icon now, or null when it is already there. */
        fun next(count: Int): Int? {
            val next = maxOf(0, count)
            if (next == shown) return null
            shown = next
            return next
        }

        /** Signed out: the next number is applied whatever it is. */
        fun reset() {
            shown = null
        }
    }

    private val gate = Gate()

    /** Puts [count] on the icon when it changed (0 clears it). */
    @Synchronized
    fun set(context: Context, count: Int) {
        val next = gate.next(count) ?: return
        runCatching { if (next > 0) post(context, next) else clear(context) }
    }

    /** Sign-out: the number goes, and the next account starts from nothing. */
    @Synchronized
    fun reset(context: Context) {
        gate.reset()
        runCatching { clear(context) }
    }

    /** What the system lets this app post now (the badge is extra: without it, nothing is shown). */
    fun allowed(context: Context): Boolean =
        NotificationManagerCompat.from(context).areNotificationsEnabled() &&
            (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED)

    private fun createChannel(context: Context) {
        val channel = NotificationChannel(CHANNEL, context.getString(R.string.app_icon_channel), NotificationManager.IMPORTANCE_MIN).apply {
            description = context.getString(R.string.app_icon_channel_description)
            setShowBadge(true)
            setSound(null, null)
            enableVibration(false)
            enableLights(false)
        }
        context.getSystemService(NotificationManager::class.java)?.createNotificationChannel(channel)
    }

    @SuppressLint("MissingPermission") // allowed() checks it.
    private fun post(context: Context, count: Int) {
        if (!allowed(context)) return
        createChannel(context)
        val open = PendingIntent.getActivity(
            context, TAG.hashCode(),
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val text = context.resources.getQuantityString(R.plurals.app_icon_unread, count, count)
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(text)
            .setNumber(count)
            .setBadgeIconType(NotificationCompat.BADGE_ICON_SMALL)
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setSilent(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setGroup(GROUP)
            .setContentIntent(open)
            .build()
        NotificationManagerCompat.from(context).notify(TAG, ID, notification)
    }

    private fun clear(context: Context) = NotificationManagerCompat.from(context).cancel(TAG, ID)
}
