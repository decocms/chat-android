package cx.deco.android.features.notifications

import android.Manifest
import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.Person
import androidx.core.app.RemoteInput
import androidx.core.content.ContextCompat
import androidx.core.content.LocusIdCompat
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import androidx.core.net.toUri
import cx.deco.android.MainActivity
import cx.deco.android.R

/**
 * car.notifications: a room thread's unread messages as one MessagingStyle notification
 * that Android Auto reads aloud, answers by voice ([CarActionReceiver.ACTION_REPLY]) and
 * marks read ([CarActionReceiver.ACTION_READ]). The pattern is Signal's and Element X's:
 * a `Person` per author (agents are bots), one notification per conversation, posted whole
 * each time from [ConversationStore], a long-lived conversation shortcut per room.
 */
object ConversationNotifications {
    /** The id beside each conversation's tag ([ConversationKey.tag]); plain notifications use 1. */
    const val ID = 2
    private const val GROUP = "deco-chat"

    /**
     * Posts [conversation] whole. [alert] = a new message arrived (sound, heads-up, the car
     * announces it); a repost after your reply, a failed send, a redelivered or `silent` push
     * only updates it in place. [structured] = the push that built it came from a server with
     * per-thread read; the actions carry it, so "Marcar como lida" never guesses from the store.
     * Call it inside the store's `then` (ConversationStore), so posts keep the store's order.
     */
    @SuppressLint("MissingPermission") // allowed() checks it.
    fun post(context: Context, conversation: Conversation, alert: Boolean, structured: Boolean) {
        if (conversation.messages.isEmpty() || !allowed(context)) return
        SystemNotifications.createChannel(context)
        val key = conversation.key
        val self = self(context)
        val style = NotificationCompat.MessagingStyle(self)
            .setConversationTitle(conversation.title)
            .setGroupConversation(conversation.group)
        for (m in conversation.messages) {
            val who = if (m.self) null else Person.Builder().setName(m.name).setKey(m.author).setBot(m.bot).build()
            style.addMessage(NotificationCompat.MessagingStyle.Message(m.text, m.ts, who))
        }
        // The room's conversation shortcut; only the main thread's notification is "the" conversation
        // (Element X: a thread has none, so it never takes the room's place in the conversation space).
        val shortcut = if (key.isMain) ConversationShortcuts.push(context, conversation) else null
        val last = conversation.messages.last()
        val builder = NotificationCompat.Builder(context, SystemNotifications.CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setStyle(style)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setGroup(GROUP)
            .setWhen(last.ts)
            .setShowWhen(true)
            .setAutoCancel(true)
            .setOnlyAlertOnce(!alert)
            .setContentIntent(open(context, key, conversation.lastId))
            .setDeleteIntent(dismiss(context, key, conversation.lastId))
            .addAction(replyAction(context, key, structured))
            // voice.readout: "Ouvir" reads the messages aloud (features/voice VoiceReadService), without opening the app.
            .addAction(
                NotificationCompat.Action.Builder(R.drawable.ic_voice_wave, context.getString(R.string.voice_listen), cx.deco.android.features.voice.VoiceReadService.readIntent(context, key))
                    .setShowsUserInterface(false)
                    .build(),
            )
            .addInvisibleAction(readAction(context, key, structured, conversation.lastId))
        if (shortcut != null) builder.setShortcutId(shortcut).setLocusId(LocusIdCompat(shortcut))
        runCatching { NotificationManagerCompat.from(context).notify(key.tag, ID, builder.build()) }
    }

    /**
     * The car's reply did not go out ([CarReplyWorker]): a notice whose tap opens the thread,
     * with the text waiting in the composer (Drafts). Gone when a retry sends it.
     */
    @SuppressLint("MissingPermission") // allowed() checks it.
    fun postUnsent(context: Context, key: ConversationKey, text: String, title: String?) {
        if (!allowed(context)) return
        SystemNotifications.createChannel(context)
        val notification = NotificationCompat.Builder(context, SystemNotifications.CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(context.getString(R.string.car_unsent))
            .setContentText(text)
            .setSubText(title)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setCategory(NotificationCompat.CATEGORY_ERROR)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setOnlyAlertOnce(true)
            .setAutoCancel(true)
            .setContentIntent(open(context, key, null))
            .build()
        runCatching { NotificationManagerCompat.from(context).notify(key.unsentTag, ID, notification) }
    }

    fun cancel(context: Context, key: ConversationKey) {
        runCatching { NotificationManagerCompat.from(context).cancel(key.tag, ID) }
    }

    fun cancelUnsent(context: Context, key: ConversationKey) {
        runCatching { NotificationManagerCompat.from(context).cancel(key.unsentTag, ID) }
    }

    /** You in every conversation: MessagingStyle's user; your car replies are its messages. */
    fun self(context: Context): Person =
        Person.Builder().setName(context.getString(R.string.car_you)).setKey(ConversationStore.SELF).build()

    private fun allowed(context: Context): Boolean {
        if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) return false
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
    }

    /** The tap: the thread, at its newest message. */
    private fun open(context: Context, key: ConversationKey, messageId: Long?): PendingIntent = PendingIntent.getActivity(
        context, key.requestCode("open"), NotificationLinks.intent(context, RoomLink(key.room, key.thread, messageId)),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    /**
     * Swiped away (or "Limpar tudo"): the store forgets the conversation, so the next push does not post the
     * old messages again. Immutable, explicit, to the same unexported receiver as the actions. Not a read on
     * the server: the thread stays unread there.
     */
    private fun dismiss(context: Context, key: ConversationKey, upTo: Long?): PendingIntent = PendingIntent.getBroadcast(
        context, key.requestCode("dismiss"), CarActionReceiver.intent(context, CarActionReceiver.ACTION_DISMISS, key, structured = false, upTo = upTo),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    /**
     * Voice reply: one RemoteInput, no UI (the car dictates; nothing opens on the phone), a
     * mutable PendingIntent (the system writes the text into it) to an explicit, unexported
     * receiver: Android 14 refuses a mutable implicit one.
     */
    private fun replyAction(context: Context, key: ConversationKey, structured: Boolean): NotificationCompat.Action {
        val intent = CarActionReceiver.intent(context, CarActionReceiver.ACTION_REPLY, key, structured)
        val pending = PendingIntent.getBroadcast(
            context, key.requestCode("reply"), intent,
            PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0),
        )
        val input = RemoteInput.Builder(CarActionReceiver.EXTRA_TEXT).setLabel(context.getString(R.string.car_reply_label)).build()
        return NotificationCompat.Action.Builder(R.drawable.ic_chat_reply, context.getString(R.string.car_reply), pending)
            .addRemoteInput(input)
            .setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_REPLY)
            .setShowsUserInterface(false)
            .build()
    }

    /** Mark as read: invisible on the phone (the car shows it), immutable; up to the newest message shown. */
    private fun readAction(context: Context, key: ConversationKey, structured: Boolean, upTo: Long?): NotificationCompat.Action {
        val pending = PendingIntent.getBroadcast(
            context, key.requestCode("read"), CarActionReceiver.intent(context, CarActionReceiver.ACTION_READ, key, structured, upTo),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Action.Builder(R.drawable.ic_check, context.getString(R.string.car_mark_read), pending)
            .setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_MARK_AS_READ)
            .setShowsUserInterface(false)
            .build()
    }
}

/**
 * One long-lived dynamic shortcut per room (id = room id, the same id Stage 2's
 * ConversationItem will use): with it, Android 11+ treats the main thread's notification as
 * a conversation (its section, priority, bubbles), and the LocusId ties it to the room.
 * Its intent is the room's deep link. Forgotten on sign-out ([removeAll]).
 */
object ConversationShortcuts {
    /** Publishes (or refreshes) [conversation]'s room shortcut; its id, or null when it could not. */
    fun push(context: Context, conversation: Conversation): String? {
        val label = conversation.roomTitle?.takeIf { it.isNotBlank() } ?: conversation.peer ?: return null
        val persons = conversation.messages.filterNot { it.self }.distinctBy { it.author }.takeLast(MAX_PERSONS)
            .map { Person.Builder().setName(it.name).setKey(it.author).setBot(it.bot).build() }
        return push(context, conversation.room, label, persons)
    }

    /** A room opened on screen (DeviceAlerts): its shortcut is fresh and ranks first among conversations. */
    fun push(context: Context, room: String, label: String, persons: List<Person> = emptyList()): String? {
        if (label.isBlank()) return null
        val intent = Intent(Intent.ACTION_VIEW, NotificationLinks.uri(RoomLink(room)).toUri(), context, MainActivity::class.java)
        val info = ShortcutInfoCompat.Builder(context, room)
            .setShortLabel(label.take(MAX_LABEL))
            .setLongLabel(label)
            .setIcon(IconCompat.createWithResource(context, R.mipmap.ic_launcher))
            .setIntent(intent)
            .setLongLived(true)
            .setIsConversation()
            .setLocusId(LocusIdCompat(room))
            .setPersons(persons.toTypedArray())
            .build()
        return runCatching { ShortcutManagerCompat.pushDynamicShortcut(context, info) }.map { room }.getOrNull()
    }

    /** Rooms you left (or that went away): their shortcuts go, long-lived ones included. */
    fun keepOnly(context: Context, rooms: Set<String>) {
        runCatching {
            val gone = ShortcutManagerCompat.getShortcuts(
                context, ShortcutManagerCompat.FLAG_MATCH_DYNAMIC or ShortcutManagerCompat.FLAG_MATCH_CACHED,
            ).map { it.id }.filterNot { it in rooms }.distinct()
            if (gone.isNotEmpty()) {
                ShortcutManagerCompat.removeDynamicShortcuts(context, gone)
                ShortcutManagerCompat.removeLongLivedShortcuts(context, gone)
            }
        }
    }

    /** Signed out: no room of the person stays among the device's conversations. */
    fun removeAll(context: Context) {
        runCatching {
            val ids = ShortcutManagerCompat.getShortcuts(
                context, ShortcutManagerCompat.FLAG_MATCH_DYNAMIC or ShortcutManagerCompat.FLAG_MATCH_CACHED,
            ).map { it.id }
            ShortcutManagerCompat.removeAllDynamicShortcuts(context)
            if (ids.isNotEmpty()) ShortcutManagerCompat.removeLongLivedShortcuts(context, ids)
        }
    }

    private const val MAX_PERSONS = 5
    private const val MAX_LABEL = 25
}
