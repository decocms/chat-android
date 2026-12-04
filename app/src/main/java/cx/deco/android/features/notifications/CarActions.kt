package cx.deco.android.features.notifications

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.RemoteInput
import androidx.core.net.toUri
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import cx.deco.android.R
import cx.deco.android.core.auth.AuthModel
import cx.deco.android.core.chat.ApiException
import cx.deco.android.core.chat.AuthException
import cx.deco.android.core.chat.SentVia
import cx.deco.android.deco
import cx.deco.android.features.car.CarRefresh
import cx.deco.android.features.chat.Drafts
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.net.URLEncoder
import java.util.UUID
import java.util.concurrent.TimeUnit

/**
 * The conversation notification's two actions (Android Auto calls them with the app closed):
 * a voice reply ([ACTION_REPLY]) and "Marcar como lida" ([ACTION_READ]); and its delete intent
 * ([ACTION_DISMISS], swiped away on the phone). Explicit and not
 * exported: only this app's PendingIntents reach it. A receiver has ~10 s, so the network
 * work goes to WorkManager ([CarReplyWorker], [CarReadWorker]), as Signal's job queue.
 *
 * The app lock (account.device-lock) does not apply here: Dex decided that a reply from the
 * car goes out with the app locked, to the conversation of the notification and nowhere
 * else, without opening any screen. The session is read from the token store, whose
 * Keystore key needs no unlock (KeystoreSealer), as the 15-minute look already does.
 */
class CarActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val key = ConversationKey.parse(intent.getStringExtra(EXTRA_KEY)) ?: return
        val structured = intent.getBooleanExtra(EXTRA_STRUCTURED, false)
        when (intent.action) {
            ACTION_REPLY -> {
                val text = RemoteInput.getResultsFromIntent(intent)?.getCharSequence(EXTRA_TEXT)?.toString()?.trim()
                if (text.isNullOrEmpty()) {
                    // Nothing said: put the notification back as it was (no spinner left behind).
                    context.deco.conversations.get(key) { it?.let { c -> ConversationNotifications.post(context, c, alert = false, structured = structured) } }
                    return
                }
                CarActions.reply(context, key, text, structured)
            }
            ACTION_READ -> CarActions.read(context, key, structured, intent.getLongExtra(EXTRA_UP_TO, -1).takeIf { it > 0 })
            // The notification is already gone from the tray; only the store forgets it.
            ACTION_DISMISS -> context.deco.conversations.dismiss(key, intent.getLongExtra(EXTRA_UP_TO, -1).takeIf { it > 0 })
        }
    }

    companion object {
        const val ACTION_REPLY = "cx.deco.android.car.REPLY"
        const val ACTION_READ = "cx.deco.android.car.READ"
        /** The notification was swiped away (its delete intent). */
        const val ACTION_DISMISS = "cx.deco.android.car.DISMISS"
        const val EXTRA_KEY = "conversation"
        /** The push that built the notification came from a server with per-thread read. */
        const val EXTRA_STRUCTURED = "structured"
        /** The newest message id the notification showed. */
        const val EXTRA_UP_TO = "up_to"
        /** The RemoteInput's result key. */
        const val EXTRA_TEXT = "text"

        /** The data URI makes each conversation's PendingIntent distinct even if two requestCodes collide. */
        fun intent(context: Context, action: String, key: ConversationKey, structured: Boolean, upTo: Long? = null): Intent =
            Intent(context, CarActionReceiver::class.java)
                .setAction(action)
                .setData("cx.deco.android://car/${URLEncoder.encode(key.id, "UTF-8")}".toUri())
                .putExtra(EXTRA_KEY, key.id)
                .putExtra(EXTRA_STRUCTURED, structured)
                .apply { if (upTo != null) putExtra(EXTRA_UP_TO, upTo) }
    }
}

/**
 * A conversation's two car actions, whoever asks: the notification's ([CarActionReceiver]) and the car
 * app's list (features/car). Both act on that one conversation only, also with the app lock on.
 */
object CarActions {
    /**
     * Your voice reply to [key], sent by [CarReplyWorker] (sent_via "android-auto", with retries). [routed] = the text came
     * from the car app's "Novo prompt…" and the ask router picked [key] (`POST /api/route`).
     */
    fun reply(context: Context, key: ConversationKey, text: String, structured: Boolean, routed: Boolean = false, clientId: String = UUID.randomUUID().toString()) {
        CarReplyWorker.enqueue(context, key, text, clientId, structured, context.deco.alerts.prefs.accountEpoch, routed)
    }

    /** "Marcar como lida" up to [upTo] (or the newest message its notification had), per [ReadPolicy]. */
    fun read(context: Context, key: ConversationKey, structured: Boolean, upTo: Long?) {
        // Gone from the store and the tray together: nothing posts it back afterwards.
        val gone = context.deco.conversations.remove(key) { ConversationNotifications.cancel(context, key) }
        CarReadWorker.enqueue(context, key, ReadPolicy.of(key, structured), maxOf(upTo ?: 0, gone?.lastId ?: 0).takeIf { it > 0 })
    }
}

/** How "Marcar como lida" reaches the server. Pure, for the tests. */
enum class ReadPolicy {
    /** `POST /api/books/:id/read {thread, upTo}`: this thread alone, main included (a server that sends structured pushes). */
    Thread,
    /** The whole room's read (today's endpoint): only for the main thread, as the room's own conversation. */
    Room,
    /** An older server and a thread: reading the room would clear the other threads, so only the notification goes. */
    Local;

    companion object {
        /** [structured] comes from the push that built the notification (its PendingIntent), never from the store. */
        fun of(key: ConversationKey, structured: Boolean): ReadPolicy = when {
            structured -> Thread
            key.isMain -> Room
            else -> Local
        }
    }
}

/** Whether a failed car reply is tried again. Pure, for the tests. */
object ReplyRetry {
    /** Attempts in all (the first + retries). */
    const val MAX_ATTEMPTS = 5

    /** WorkManager's exponential backoff from this: retries after 30 s, 1, 2 and 4 min (~7.5 min in all). */
    const val BACKOFF_SECONDS = 30L

    /** [attempt] = WorkManager's runAttemptCount (0 on the first run). */
    fun again(error: Throwable, attempt: Int): Boolean = attempt + 1 < MAX_ATTEMPTS && transient(error)

    /** Offline, a timeout, the server busy or down: worth another try. A refusal (4xx) or no session is not. */
    fun transient(error: Throwable): Boolean = when (error) {
        is AuthException.SignedOut -> false
        is AuthException.Http -> !error.isPermanent
        is ApiException -> error.status == 0 || error.status == 408 || error.status == 429 || error.status >= 500
        is IOException -> true
        else -> false
    }

    /** The reply belongs to the account that queued it: after a sign-out (another epoch) it is dropped silently. */
    fun sameAccount(queued: Long, now: Long, signedIn: Boolean): Boolean = signedIn && queued == now
}

/**
 * Sends the car's voice reply: `POST /api/books/:id/post` with a client_id (a retry never
 * posts twice) and `sent_via: "android-auto"` ([SentVia]: the message can say it came from
 * the car), then reposts the conversation with your message in it, which also ends the
 * reply spinner. A failure shows "Não enviado — toque para abrir" and tries again for a few
 * minutes; the last failure leaves the text as the thread's draft. Nothing at all happens
 * once the account that queued it signed out (its work is cancelled then, too).
 */
class CarReplyWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val key = ConversationKey(inputData.getString(ROOM) ?: return Result.failure(), inputData.getString(THREAD) ?: return Result.failure())
        val text = inputData.getString(TEXT)?.takeIf { it.isNotBlank() } ?: return Result.failure()
        val clientId = inputData.getString(CLIENT_ID) ?: return Result.failure()
        val structured = inputData.getBoolean(STRUCTURED, false)
        val routed = inputData.getBoolean(ROUTED, false)
        val epoch = inputData.getLong(EPOCH, -1)
        val app = applicationContext.deco
        // A cold process: the session is still being read from the store (DecoApplication.onCreate).
        withTimeoutOrNull(10_000) { app.auth.state.first { it != AuthModel.State.Restoring } }
        fun mine() = ReplyRetry.sameAccount(epoch, app.alerts.prefs.accountEpoch, app.auth.state.value == AuthModel.State.SignedIn)
        if (!mine()) return Result.failure()
        return try {
            app.api.post(key.room, text, key.thread, clientId = clientId, routed = routed, sentVia = SentVia.ANDROID_AUTO)
            ConversationNotifications.cancelUnsent(applicationContext, key)
            // The car app's list shows your message in its conversation.
            CarRefresh.poke()
            // Your message joins the conversation it answers, posted under the store's lock; one read meanwhile stays gone.
            app.conversations.addSelf(key, text, clientId) { conversation ->
                if (conversation != null) ConversationNotifications.post(applicationContext, conversation, alert = false, structured = structured)
                else ConversationNotifications.cancel(applicationContext, key)
            }
            Result.success()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!mine()) return Result.failure()
            // Back as it was, without the spinner; the notice says what happened.
            val conversation = app.conversations.get(key) { it?.let { c -> ConversationNotifications.post(applicationContext, c, alert = false, structured = structured) } }
            ConversationNotifications.postUnsent(applicationContext, key, text, conversation?.title)
            if (ReplyRetry.again(e, runAttemptCount)) {
                Result.retry()
            } else {
                keepAsDraft(key, text)
                Result.failure()
            }
        }
    }

    /** Below Android 12 an expedited job runs as a foreground service, which needs this notification. */
    override suspend fun getForegroundInfo(): ForegroundInfo {
        val manager = applicationContext.getSystemService(NotificationManager::class.java)
        manager?.createNotificationChannel(
            NotificationChannel(SENDING_CHANNEL, applicationContext.getString(R.string.car_sending_channel), NotificationManager.IMPORTANCE_MIN),
        )
        val notification = NotificationCompat.Builder(applicationContext, SENDING_CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(applicationContext.getString(R.string.car_sending))
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setOngoing(true)
            .build()
        // Only asked below Android 12 (above, an expedited job is a job, not a service): no service type then.
        return ForegroundInfo(SENDING_ID, notification)
    }

    /** The text waits in the thread's composer, so the notice's tap finds it there (unless you were already writing). */
    private fun keepAsDraft(key: ConversationKey, text: String) {
        runCatching {
            val drafts = Drafts.of(key.room)
            if (drafts[key.thread].isNullOrBlank()) Drafts.save(key.room, drafts + (key.thread to text))
        }
    }

    companion object {
        /** Every car reply and read; cancelled together on sign-out. */
        const val TAG = "car-action"
        private const val ROOM = "room"
        private const val THREAD = "thread"
        private const val TEXT = "text"
        private const val CLIENT_ID = "client_id"
        private const val STRUCTURED = "structured"
        private const val ROUTED = "routed"
        private const val EPOCH = "epoch"
        private const val SENDING_CHANNEL = "car-sending"
        private const val SENDING_ID = 3

        /**
         * Expedited (the car waits for it), once there is a network; retries back off over a few
         * minutes ([ReplyRetry]). [epoch] = the account that queued it (AlertPrefs.accountEpoch).
         * [routed] = the ask router chose [key] (the car app's "Novo prompt…").
         */
        fun enqueue(context: Context, key: ConversationKey, text: String, clientId: String, structured: Boolean, epoch: Long, routed: Boolean = false) {
            val request = OneTimeWorkRequestBuilder<CarReplyWorker>()
                .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, ReplyRetry.BACKOFF_SECONDS, TimeUnit.SECONDS)
                .addTag(TAG)
                .setInputData(
                    workDataOf(
                        ROOM to key.room, THREAD to key.thread, TEXT to text, CLIENT_ID to clientId,
                        STRUCTURED to structured, ROUTED to routed, EPOCH to epoch,
                    ),
                )
                .build()
            runCatching { WorkManager.getInstance(context).enqueueUniqueWork("car-reply-$clientId", ExistingWorkPolicy.KEEP, request) }
        }

        /** Signed out: no queued reply or read of that account runs any more. */
        fun cancelAll(context: Context) {
            runCatching { WorkManager.getInstance(context).cancelAllWorkByTag(TAG) }
        }
    }
}

/** "Marcar como lida" on the server, per [ReadPolicy]; the notification is already gone. */
class CarReadWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val room = inputData.getString(ROOM) ?: return Result.failure()
        val thread = inputData.getString(THREAD) ?: return Result.failure()
        val policy = inputData.getString(POLICY)?.let { runCatching { ReadPolicy.valueOf(it) }.getOrNull() } ?: return Result.failure()
        val upTo = inputData.getLong(UP_TO, -1).takeIf { it > 0 }
        val app = applicationContext.deco
        withTimeoutOrNull(10_000) { app.auth.state.first { it != AuthModel.State.Restoring } }
        if (app.auth.state.value != AuthModel.State.SignedIn) return Result.success()
        return try {
            when (policy) {
                ReadPolicy.Thread -> app.api.markRead(room, thread, upTo)
                ReadPolicy.Room -> app.api.markRead(room)
                ReadPolicy.Local -> Unit
            }
            Result.success()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (ReplyRetry.again(e, runAttemptCount)) Result.retry() else Result.failure()
        }
    }

    companion object {
        private const val ROOM = "room"
        private const val THREAD = "thread"
        private const val POLICY = "policy"
        private const val UP_TO = "up_to"

        fun enqueue(context: Context, key: ConversationKey, policy: ReadPolicy, upTo: Long?) {
            if (policy == ReadPolicy.Local) return
            val request = OneTimeWorkRequestBuilder<CarReadWorker>()
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, ReplyRetry.BACKOFF_SECONDS, TimeUnit.SECONDS)
                .addTag(CarReplyWorker.TAG)
                .setInputData(workDataOf(ROOM to key.room, THREAD to key.thread, POLICY to policy.name, UP_TO to (upTo ?: -1L)))
                .build()
            runCatching { WorkManager.getInstance(context).enqueueUniqueWork("car-read-${key.id}", ExistingWorkPolicy.REPLACE, request) }
        }
    }
}
