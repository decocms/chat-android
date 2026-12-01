package cx.deco.android.features.call

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import cx.deco.android.MainActivity
import cx.deco.android.R
import cx.deco.android.core.AppForeground

/**
 * call.ring with the app in the background: the server's push for a DM's call (Book.ringStart →
 * notify: title "{nome} está ligando para você", body "📞") arrives through features/notifications'
 * FCM service, and becomes a call notification: its own channel with the ringtone, Recusar and
 * Atender, gone after the ring's 30 seconds. Atender opens the app on the DM's stage (the call pane
 * joins, asking for the microphone if it must); Recusar says no without opening the app.
 * With the app on screen the ring card (CallChrome) does this instead.
 */
object RingNotification {
    private const val CHANNEL = "call-ring"
    private const val ID = 7302
    private const val RING_MS = 30_000L
    const val EXTRA_ANSWER = "cx.deco.android.call.ANSWER"
    const val ACTION_DECLINE = "cx.deco.android.call.DECLINE"
    const val EXTRA_ROOM = "room"

    /** Is this push the ring of a DM's call? The server writes it in pt or en (src/book.ts ringStart). */
    fun matches(title: String, body: String): Boolean =
        body.trim() == "📞" && ("está ligando para você" in title || "is calling you" in title)

    /** Posts the call notification for this push; true when it was a ring (and the usual notice must not show). */
    fun handle(context: Context, room: String, title: String, body: String): Boolean {
        if (!matches(title, body)) return false
        // On screen, /ws-me's ring and its card answer it.
        if (AppForeground.visible.value) return true
        post(context, room, title)
        return true
    }

    @SuppressLint("MissingPermission") // checked just before.
    fun post(context: Context, room: String, title: String) {
        val manager = NotificationManagerCompat.from(context)
        if (!manager.areNotificationsEnabled()) return
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        channel(context)
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        val answer = PendingIntent.getActivity(
            context, room.hashCode(),
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP).putExtra(EXTRA_ANSWER, room),
            flags,
        )
        val decline = PendingIntent.getBroadcast(
            context, room.hashCode(),
            Intent(context, RingDeclineReceiver::class.java).setAction(ACTION_DECLINE).putExtra(EXTRA_ROOM, room),
            flags,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_call_phone)
            .setContentTitle(title.take(120))
            .setContentText(context.getString(R.string.call_ringing_you))
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setAutoCancel(true)
            .setTimeoutAfter(RING_MS)
            .setContentIntent(answer)
            .addAction(R.drawable.ic_call_end, context.getString(R.string.call_decline), decline)
            .addAction(R.drawable.ic_call_phone, context.getString(R.string.call_answer), answer)
            .build()
        runCatching { manager.notify(room, ID, notification) }
    }

    fun cancel(context: Context, room: String) = NotificationManagerCompat.from(context).cancel(room, ID)

    private fun channel(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(CHANNEL) != null) return
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, context.getString(R.string.call_ring_channel), NotificationManager.IMPORTANCE_HIGH).apply {
                setSound(
                    RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE),
                    AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE).build(),
                )
                enableVibration(true)
            },
        )
    }
}

/** Recusar on the call notification: the ring stops for the caller too (POST /call/decline). */
class RingDeclineReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val room = intent.getStringExtra(RingNotification.EXTRA_ROOM) ?: return
        RingNotification.cancel(context, room)
        CallHub.of(context).decline(room)
    }
}
