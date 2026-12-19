package cx.deco.android.features.notifications

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import cx.deco.android.MainActivity
import cx.deco.android.R
import kotlinx.coroutines.flow.MutableStateFlow
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder

/** Whether this device can show deco.chat's notifications. */
enum class Permission {
    /** Allowed. */
    Granted,
    /** Not yet: the system can still ask (Android 13+). */
    Ask,
    /** Refused for good, or turned off in the system's settings: only the person can undo it there. */
    Blocked;

    companion object {
        /**
         * Pure, for the tests. [enabled] = the system shows the app's notifications;
         * [granted] = POST_NOTIFICATIONS (always true before Android 13); [rationale] =
         * the system would still show its dialog after a "no"; [channelOff] = our channel muted.
         */
        fun decide(asksAtRuntime: Boolean, enabled: Boolean, granted: Boolean, asked: Boolean, rationale: Boolean, channelOff: Boolean): Permission = when {
            enabled && granted -> if (channelOff) Blocked else Granted
            asksAtRuntime && !granted -> if (!asked || rationale) Ask else Blocked
            else -> Blocked
        }
    }
}

/** The notification channel, posting and the tap's target. */
object SystemNotifications {
    const val CHANNEL = "for-you"
    private const val ID = 1
    private const val GROUP = "deco-chat"

    fun createChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val channel = NotificationChannel(CHANNEL, context.getString(R.string.alerts_channel), NotificationManager.IMPORTANCE_HIGH).apply {
            description = context.getString(R.string.alerts_channel_description)
        }
        context.getSystemService(NotificationManager::class.java)?.createNotificationChannel(channel)
    }

    fun permission(context: Context, asked: Boolean): Permission {
        val asksAtRuntime = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
        val granted = !asksAtRuntime ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        val rationale = asksAtRuntime && (context as? Activity)?.let {
            ActivityCompat.shouldShowRequestPermissionRationale(it, Manifest.permission.POST_NOTIFICATIONS)
        } == true
        val channelOff = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            context.getSystemService(NotificationManager::class.java)?.getNotificationChannel(CHANNEL)?.importance == NotificationManager.IMPORTANCE_NONE
        return Permission.decide(asksAtRuntime, NotificationManagerCompat.from(context).areNotificationsEnabled(), granted, asked, rationale, channelOff)
    }

    /** The system's page for this app's notifications (notifications.blocked-help). */
    fun settingsIntent(context: Context): Intent =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        } else {
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:${context.packageName}".toUri())
        }

    /** The notice's title in the person's language: "Ana · Produto", "Ana espera sua resposta · Produto", "Seu agent pergunta · Produto". */
    fun title(context: Context, notice: Notice): String {
        val who = notice.who?.takeIf { it.isNotBlank() } ?: context.getString(R.string.alerts_someone)
        val head = when (notice.kind) {
            Notice.Kind.Dm, Notice.Kind.Mention -> who
            Notice.Kind.Ask -> context.getString(R.string.alerts_ask, who)
            Notice.Kind.Agent -> context.getString(R.string.alerts_agent)
            Notice.Kind.Review -> context.getString(R.string.alerts_review)
        }
        val room = notice.room?.takeIf { it.isNotBlank() && notice.kind != Notice.Kind.Dm }
        return if (room == null) head else context.getString(R.string.alerts_in_room, head, room)
    }

    fun post(context: Context, notice: Notice) =
        post(context, title(context, notice), notice.text, notice.tag, RoomLink(notice.roomId, notice.thread, notice.messageId))

    /** One notification per room ([tag]), replaced by the next; a tap opens [link] (null: the app). Nothing without the permission. */
    @SuppressLint("MissingPermission") // checked just before.
    fun post(context: Context, title: String, body: String, tag: String, link: RoomLink?) {
        val manager = NotificationManagerCompat.from(context)
        if (!manager.areNotificationsEnabled()) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        createChannel(context)
        val open = PendingIntent.getActivity(
            context, tag.hashCode(), NotificationLinks.intent(context, link),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title.take(120))
            .setContentText(body.take(240))
            .setStyle(NotificationCompat.BigTextStyle().bigText(body.take(240)))
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setGroup(GROUP)
            .setAutoCancel(true)
            .setContentIntent(open)
            .build()
        runCatching { manager.notify(tag, ID, notification) }
    }

    /** The room was opened: its notification has said what it had to. */
    fun cancel(context: Context, roomId: String) = NotificationManagerCompat.from(context).cancel("vb-$roomId", ID)

    fun cancelAll(context: Context) = NotificationManagerCompat.from(context).cancelAll()
}

/**
 * A notification's tap: MainActivity gets `cx.deco.android://room/<id>?t=<thread>&m=<msg>`
 * and DecoNavHost opens the Room route ([pending]).
 */
object NotificationLinks {
    private const val SCHEME = "cx.deco.android"
    private const val HOST = "room"

    /**
     * Where a tap opens: the room's thread at what you last read, under "N mensagens não lidas", never at the
     * notified message (decocms/chat#1498, web service-worker/payload.ts drops the push's `#m<id>`; Gimenes,
     * deco.chat df22340d msg 3648). The @ button over the composer takes you to a mention.
     */
    fun opening(link: RoomLink): RoomLink = RoomLink(link.roomId, link.threadOrNull)

    /** Set by MainActivity, taken by DecoNavHost once signed in. */
    val pending = MutableStateFlow<RoomLink?>(null)

    fun uri(link: RoomLink): String = buildString {
        append("$SCHEME://$HOST/").append(enc(link.roomId))
        val query = listOfNotNull(link.threadOrNull?.let { "t=${enc(it)}" }, link.messageId?.let { "m=$it" })
        if (query.isNotEmpty()) append('?').append(query.joinToString("&"))
    }

    fun parse(raw: String?): RoomLink? {
        val uri = runCatching { URI(raw ?: return null) }.getOrNull() ?: return null
        if (uri.scheme != SCHEME || uri.host != HOST) return null
        val room = uri.rawPath?.trim('/')?.takeIf { it.isNotEmpty() && '/' !in it }?.let(::dec) ?: return null
        val query = uri.rawQuery.orEmpty().split('&').mapNotNull {
            val (k, v) = it.split('=', limit = 2).takeIf { p -> p.size == 2 } ?: return@mapNotNull null
            k to dec(v)
        }.toMap()
        return RoomLink(room, query["t"]?.takeIf { it.isNotEmpty() }, query["m"]?.toLongOrNull())
    }

    /** Opens [link]'s room, or just the app when there is none (the server's test push). */
    fun intent(context: Context, link: RoomLink?): Intent =
        (if (link != null) Intent(Intent.ACTION_VIEW, uri(link).toUri(), context, MainActivity::class.java) else Intent(context, MainActivity::class.java))
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)

    /** From MainActivity's onCreate / onNewIntent: true when the intent was a notification's. */
    fun handle(intent: Intent?): Boolean {
        val link = parse(intent?.dataString) ?: return false
        pending.value = link
        return true
    }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8").replace("+", "%20")
    private fun dec(s: String) = URLDecoder.decode(s, "UTF-8")
}
