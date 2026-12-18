package cx.deco.android.features.notifications

import android.content.Context
import com.google.android.gms.tasks.Task
import com.google.firebase.FirebaseApp
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import cx.deco.android.BuildConfig
import cx.deco.android.core.chat.ApiException
import cx.deco.android.core.chat.ChatApi
import cx.deco.android.core.chat.MAIN_THREAD
import cx.deco.android.deco
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * One push from the server (decocms/chat `src/fcm.ts`): a data-only FCM message whose
 * values are all strings — `title`, `body`, `url` (/b/<room>?t=<thread>#m<msg>), `tag`
 * (vb-<room>), `book`, `thread`, `msg`, and `again` ("1": the conversation was already unread).
 * The app draws it, so the tap opens the Room route.
 * The server's test push (`POST /api/push/test`) has no room (`url` "/"): [link] is null
 * and the tap opens the app.
 *
 * Android Auto (car.notifications): a newer server adds `room_title`, `thread_title`,
 * `author`, `author_name`, `author_kind` (human|agent), `ts` (epoch ms), `kind`
 * (message|mention|ask|agent_wait|call|test), `speech` (short plain text) and `dm` ("1"/"0").
 * Without them (an older server) the same facts come from the title ("Ana · Produto",
 * "Ana espera sua resposta · Produto", "❓ Seu agent pergunta · Produto", a DM's bare "Ana")
 * and the body, so a message is a car conversation either way ([conversation]).
 */
data class PushMessage(
    val title: String,
    val body: String,
    val tag: String,
    val link: RoomLink?,
    val kind: Kind = Kind.Message,
    /** The room's title; null in a DM or when the old title has none. */
    val roomTitle: String? = null,
    /** The thread's title (null on main, or from an older server). */
    val threadTitle: String? = null,
    /** Who wrote: an email or id (null from an older server). */
    val author: String? = null,
    /** The name the car reads out. */
    val authorName: String? = null,
    /** The author is an agent ([androidx.core.app.Person.isBot]). */
    val agent: Boolean = false,
    /** When it was written (epoch ms); null from an older server. */
    val ts: Long? = null,
    /** Short plain text for text-to-speech; null from an older server. */
    val speech: String? = null,
    val dm: Boolean = false,
    /** `silent: "1"`: update the conversation without sound or heads-up (the server's coalesced or repeated pushes). */
    val silent: Boolean = false,
    /**
     * The server sent the structured fields. Such a server also reads one thread
     * (`POST /api/books/:id/read` with `{thread, upTo}`), so "Marcar como lida" in
     * the car reads only that thread.
     */
    val structured: Boolean = false,
    /**
     * This message made its conversation unread for you: the thread had nothing unread before it. Since
     * decocms/chat #956 ("notificação = não lido", src/book.ts `pingUnread`) the server pushes a conversation only
     * on that change, never again while it stays unread, and tags the push per conversation (`vb-<room>-<thread>`);
     * an older server pushed every message under the room's tag (`vb-<room>`). So whatever the device kept of that
     * conversation from before was read since, here or elsewhere: the notification starts over from this message
     * ([ConversationStore.add]). Since decocms/chat #1377 a new @mention or reply also pushes while the
     * conversation stays unread, with `again: "1"`: that one is not first, so it joins the messages already there.
     */
    val firstUnread: Boolean = false,
) {
    /** What the push is about (`kind`): only a conversation goes to the car (Play rule MF-5). */
    enum class Kind {
        Message, Mention, Ask, AgentWait, Call, Test, Other;

        companion object {
            fun of(raw: String?): Kind? = when (raw?.trim()?.lowercase()) {
                null, "" -> null
                "message" -> Message
                "mention" -> Mention
                "ask" -> Ask
                "agent_wait" -> AgentWait
                "call" -> Call
                "test" -> Test
                else -> Other
            }
        }
    }

    /** The server's test push (welcome on turning Notificações on): no room, tag "test". */
    val isTest: Boolean get() = link == null && tag == "test"

    /** A message, a mention or an ask, in a room: a MessagingStyle conversation (car and phone). Anything else stays a plain notification. */
    val conversation: Boolean
        get() = link != null && !isTest && kind in CONVERSATION_KINDS

    /** What the car reads and the phone shows: the server's [speech], else the body without Markdown. */
    val text: String get() = Speech.of(speech, body)

    /** room:thread. */
    val key: ConversationKey? get() = link?.let { ConversationKey(it.roomId, it.thread ?: MAIN_THREAD) }

    companion object {
        private val URL = Regex("""^/b/([a-z0-9]+)(?:\?t=([^#&]+))?(?:#m(\d+))?""")
        private val CONVERSATION_KINDS = setOf(Kind.Message, Kind.Mention, Kind.Ask)

        /** The separator the server puts between who and where ("Ana · Produto"). */
        const val SEPARATOR = " · "

        private val ASKS = listOf(" espera sua resposta", " is waiting for your answer")
        private val CALLS = listOf(" iniciou uma call", " started a call", " está ligando para você", " is calling you")

        fun parse(data: Map<String, String>): PushMessage? {
            val fromUrl = data["url"]?.let(URL::find)?.groupValues
            val book = data["book"]?.takeIf { it.isNotEmpty() } ?: fromUrl?.get(1)?.takeIf { it.isNotEmpty() }
            val title = data["title"]?.takeIf { it.isNotBlank() }
            // No room and nothing to say: not a push of ours.
            if (book == null && title == null) return null
            val thread = data["thread"]?.takeIf { it.isNotEmpty() }
                ?: fromUrl?.get(2)?.takeIf { it.isNotEmpty() }?.let { java.net.URLDecoder.decode(it, "UTF-8") }
            val msg = data["msg"]?.toLongOrNull() ?: fromUrl?.get(3)?.toLongOrNull()
            val body = data["body"].orEmpty()
            val tag = data["tag"]?.takeIf { it.isNotEmpty() } ?: book?.let { "vb-$it" } ?: "deco-chat"
            val legacy = Legacy.of(title, body, tag)
            val kind = Kind.of(data["kind"])
            val structured = kind != null || listOf("room_title", "author", "author_name", "ts", "speech").any { !data[it].isNullOrBlank() }
            val dm = data["dm"]?.let { it == "1" || it.equals("true", ignoreCase = true) } ?: legacy.dm
            return PushMessage(
                title = title ?: "deco.chat",
                body = body,
                tag = tag,
                link = book?.let { RoomLink(it, thread, msg) },
                kind = kind ?: legacy.kind,
                roomTitle = (data["room_title"]?.takeIf { it.isNotBlank() } ?: legacy.room).takeUnless { dm },
                threadTitle = data["thread_title"]?.takeIf { it.isNotBlank() && thread != null && thread != MAIN_THREAD },
                author = data["author"]?.takeIf { it.isNotBlank() },
                authorName = data["author_name"]?.takeIf { it.isNotBlank() } ?: legacy.name,
                agent = data["author_kind"]?.let { it == "agent" || it == "ai" } ?: legacy.agent,
                ts = data["ts"]?.toLongOrNull()?.takeIf { it > 0 },
                speech = data["speech"]?.takeIf { it.isNotBlank() },
                dm = dm,
                silent = data["silent"].let { it == "1" || it.equals("true", ignoreCase = true) },
                structured = structured,
                firstUnread = book != null && data["again"] != "1" && tag == conversationTag(book, thread ?: MAIN_THREAD),
            )
        }

        /** A newer server's tag: one per conversation (decocms/chat src/book.ts `notify`). */
        fun conversationTag(room: String, thread: String): String = "vb-$room-$thread"

    }

    /** What an older server's title says (decocms/chat src/book.ts `notify` callers). Pure. */
    internal data class Legacy(val kind: Kind, val name: String?, val room: String?, val agent: Boolean, val dm: Boolean) {
        companion object {
            fun of(title: String?, body: String, tag: String): Legacy {
                val t = title.orEmpty().trim()
                // A DM's push is titled by who wrote; a room's adds " · <room>".
                val cut = t.indexOf(SEPARATOR)
                val head = if (cut < 0) t else t.substring(0, cut).trim()
                val room = if (cut < 0) null else t.substring(cut + SEPARATOR.length).trim().takeIf { it.isNotEmpty() }
                fun named(kind: Kind, name: String?, agent: Boolean = false) =
                    Legacy(kind, name?.takeIf { it.isNotBlank() }, room, agent, dm = room == null)
                return when {
                    tag == "test" -> named(Kind.Test, null)
                    body == "📞" || CALLS.any { head.endsWith(it) } -> named(Kind.Call, head)
                    // "⏸ Seu agent espera você no terminal" / "pede permissão": an alert, not a message.
                    head.startsWith("⏸") -> named(Kind.AgentWait, head)
                    // "❓ Seu agent pergunta": your agent's question (often buttons to choose). The new server
                    // sends it as agent_wait too: plain, no voice reply from the car (Play rule MF-5).
                    head.startsWith("❓") -> named(Kind.AgentWait, head.removePrefix("❓").trim(), agent = true)
                    else -> ASKS.firstOrNull { head.endsWith(it) }
                        ?.let { named(Kind.Ask, head.removeSuffix(it)) }
                        ?: named(Kind.Message, head)
                }
            }
        }
    }
}

/**
 * FCM for this device, only in a build with `app/google-services.json` ([BuildConfig.FCM]).
 * Registers the token with the server while Notificações is on and the person signed
 * in; a server without the route (404) leaves the 15-minute look in charge.
 */
class FcmPush(private val context: Context, private val api: ChatApi, private val prefs: AlertPrefs) {
    fun available(): Boolean =
        BuildConfig.FCM && runCatching { FirebaseApp.getApps(context).isNotEmpty() }.getOrDefault(false)

    /** True when the server took this device's token. */
    suspend fun register(): Boolean {
        if (!available()) return false
        val token = FirebaseMessaging.getInstance().token.await()
        return try {
            api.pushSubscribe(token)
            prefs.pushToken = token
            true
        } catch (e: ApiException) {
            if (e.status == 404) false else throw e
        }
    }

    /** Notificações turned off: the server stops pushing here. */
    suspend fun unregister() {
        val token = prefs.pushToken ?: return
        runCatching { api.pushUnsubscribe(token) }
        prefs.pushToken = null
    }

    /**
     * Signed out: the token dies here, so the server's next push to it fails as
     * UNREGISTERED and it drops the row (the person's Bearer is already gone).
     */
    suspend fun forget() {
        if (!available()) return
        runCatching { FirebaseMessaging.getInstance().deleteToken().await() }
    }
}

/** FCM's entry point (AndroidManifest). */
class DecoMessagingService : FirebaseMessagingService() {
    override fun onNewToken(token: String) {
        applicationContext.deco.alerts.tokenChanged()
    }

    override fun onMessageReceived(message: RemoteMessage) {
        val push = PushMessage.parse(message.data) ?: return
        // A DM's call ringing: a call notification with Atender/Recusar instead (features/call).
        val room = push.link?.roomId
        if (room != null && cx.deco.android.features.call.RingNotification.handle(applicationContext, room, push.title, push.body)) return
        applicationContext.deco.alerts.pushed(push)
    }
}

private suspend fun <T> Task<T>.await(): T = suspendCancellableCoroutine { cont ->
    addOnCompleteListener { task ->
        val error = task.exception
        when {
            error != null -> cont.resumeWithException(error)
            task.isCanceled -> cont.cancel()
            else -> cont.resume(task.result)
        }
    }
}
