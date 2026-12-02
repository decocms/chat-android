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
import cx.deco.android.deco
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * One push from the server (decocms/chat `src/fcm.ts`): a data-only FCM message whose
 * values are all strings — `title`, `body`, `url` (/b/<room>?t=<thread>#m<msg>), `tag`
 * (vb-<room>), `book`, `thread`, `msg`. The app draws it, so the tap opens the Room route.
 * The server's test push (`POST /api/push/test`) has no room (`url` "/"): [link] is null
 * and the tap opens the app.
 */
data class PushMessage(val title: String, val body: String, val tag: String, val link: RoomLink?) {
    /** The server's test push (welcome on turning Notificações on): no room, tag "test". */
    val isTest: Boolean get() = link == null && tag == "test"

    companion object {
        private val URL = Regex("""^/b/([a-z0-9]+)(?:\?t=([^#&]+))?(?:#m(\d+))?""")

        fun parse(data: Map<String, String>): PushMessage? {
            val fromUrl = data["url"]?.let(URL::find)?.groupValues
            val book = data["book"]?.takeIf { it.isNotEmpty() } ?: fromUrl?.get(1)?.takeIf { it.isNotEmpty() }
            val title = data["title"]?.takeIf { it.isNotBlank() }
            // No room and nothing to say: not a push of ours.
            if (book == null && title == null) return null
            val thread = data["thread"]?.takeIf { it.isNotEmpty() }
                ?: fromUrl?.get(2)?.takeIf { it.isNotEmpty() }?.let { java.net.URLDecoder.decode(it, "UTF-8") }
            val msg = data["msg"]?.toLongOrNull() ?: fromUrl?.get(3)?.toLongOrNull()
            return PushMessage(
                title = title ?: "deco.chat",
                body = data["body"].orEmpty(),
                tag = data["tag"]?.takeIf { it.isNotEmpty() } ?: book?.let { "vb-$it" } ?: "deco-chat",
                link = book?.let { RoomLink(it, thread, msg) },
            )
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
