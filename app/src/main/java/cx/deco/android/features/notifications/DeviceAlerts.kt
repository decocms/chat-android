package cx.deco.android.features.notifications

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import cx.deco.android.core.AppForeground
import cx.deco.android.core.auth.AuthModel
import cx.deco.android.core.chat.ChatApi
import cx.deco.android.core.chat.MeRepository
import cx.deco.android.deco
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.TimeUnit

/**
 * This device's alerts, for the whole process (held by DecoApplication as `alerts`):
 * - the chime on a /ws-me `alert` for a room not on screen (notifications.sound);
 * - with the app closed and no push, a look at /api/me + /api/inbox every
 *   15 minutes ([InboxCheckWorker]) that notifies what is new (notifications.push);
 * - with FCM (a build with google-services.json and a server that takes the
 *   token), real push instead of the 15-minute look ([FcmPush], [pushed]);
 * - forgetting it all on sign-out.
 *
 * With the app on screen only the chime plays, as the web shows a browser
 * notification only with the tab hidden; /ws-me lives only on screen (a
 * background socket would show you online to your contacts).
 */
class DeviceAlerts(
    private val context: Context,
    val prefs: AlertPrefs,
    private val auth: AuthModel,
    private val api: ChatApi,
    private val me: MeRepository,
    private val scope: CoroutineScope,
    /** FCM, when the build has a Firebase config (null in tests). */
    private val push: FcmPush? = null,
    /** car.notifications: each conversation's unread messages (in memory in tests). */
    val conversations: ConversationStore = ConversationStore(),
) {
    /** The room on screen (DecoNavHost sets it from the back stack): its alerts don't ring. */
    val openRoom = MutableStateFlow<String?>(null)

    /** The thread on screen in [openRoom] (room, thread), from the room screen's focus. */
    val openThread = MutableStateFlow<Pair<String, String>?>(null)

    /** True when this device gets real push (FCM registered): the 15-minute look is not needed then. */
    val pushActive = MutableStateFlow(false)

    private val chime by lazy { ChimePlayer(context) }

    fun start() {
        SystemNotifications.createChannel(context)
        // inbox.wait-badges: an alert for the room on screen draws no red number (web onAlert skips the current room).
        me.openRoom = { openRoom.value }
        scope.launch {
            me.alerts.collect { book ->
                if (AlertPolicy.rings(book, openRoom.value, prefs.sound.value, AppForeground.visible.value)) chime.play()
            }
        }
        // Opening a room clears its notifications: the plain one and every thread's conversation
        // (car.notifications), and refreshes the room's conversation shortcut (it ranks first).
        scope.launch {
            openRoom.filterNotNull().collect { room ->
                runCatching { SystemNotifications.cancel(context, room) }
                conversations.removeRoom(room) { gone -> gone.forEach { cancelConversation(it.key) } }
                me.state.value.me?.books?.firstOrNull { it.id == room }?.let { book ->
                    val label = if (book.isDM) book.peerName ?: book.title else book.title
                    ConversationShortcuts.push(context, room, label)
                }
            }
        }
        // A thread focused on screen (another thread of the open room, later): its conversation was seen.
        scope.launch {
            combine(openRoom, openThread, AppForeground.visible) { room, thread, visible ->
                thread?.takeIf { visible && it.first == room }?.let { ConversationKey(it.first, it.second) }
            }.distinctUntilChanged().filterNotNull().collect { key -> // back on the same thread later clears it again
                conversations.remove(key) { cancelConversation(key) }
            }
        }
        // Each /api/me from the server (the /ws-me {t:"me"} poke in the foreground, the car's list): a conversation
        // the server no longer counts unread was read elsewhere, and its notification goes.
        scope.launch { me.fresh.collect { forgetRead(it) } }
        // notifications.app-icon: the icon's number follows the tray's (web notifications/appBadge.ts). Looked at again
        // on each return to the app, so a permission granted in the system's settings puts it there.
        scope.launch {
            combine(me.state.map { AppBadge.count(it.me) }, prefs.notifications, AppForeground.visible) { total, on, _ ->
                if (on && AppBadge.allowed(context)) total else 0
            }.collect { AppBadge.set(context, it) }
        }
        // A room you left (or that went away) loses its conversation shortcut.
        scope.launch {
            me.state.map { state -> state.me?.books?.mapTo(HashSet()) { it.id } }.filterNotNull().distinctUntilChanged().collect { rooms ->
                ConversationShortcuts.keepOnly(context, rooms)
            }
        }
        // Leaving the app: what is there now was seen, so the background look announces only what comes after.
        scope.launch {
            AppForeground.visible.drop(1).distinctUntilChanged().collect { visible ->
                if (!visible && auth.state.value == AuthModel.State.SignedIn && prefs.notifications.value) baseline()
            }
        }
        // FCM: register while signed in with Notificações on; the server's answer decides pushActive.
        scope.launch {
            combine(auth.state, prefs.notifications) { state, on -> state to on }
                .distinctUntilChanged()
                .collect { (state, on) -> syncPush(state, on) }
        }
        scope.launch {
            combine(auth.state, prefs.notifications, pushActive) { state, on, push -> Triple(state, on, push) }
                .distinctUntilChanged()
                .collect { (state, on, push) ->
                    when (state) {
                        AuthModel.State.SignedIn -> if (on && !push) schedule() else unschedule()
                        AuthModel.State.SignedOut -> {
                            unschedule()
                            // A new account epoch first: a car reply still running sees it and stays quiet.
                            prefs.clearPerson()
                            CarReplyWorker.cancelAll(context)
                            conversations.clear()
                            runCatching { SystemNotifications.cancelAll(context) }
                            AppBadge.reset(context)
                            ConversationShortcuts.removeAll(context)
                        }
                        else -> Unit
                    }
                }
        }
    }

    private suspend fun syncPush(state: AuthModel.State, on: Boolean) {
        val push = push ?: return
        try {
            when (state) {
                AuthModel.State.SignedIn -> if (on) {
                    pushActive.value = push.register()
                    if (pushActive.value && welcome) {
                        welcome = false
                        // The server's test push (web: turning Notificações on sends one), to this device only.
                        prefs.pushToken?.let { token -> runCatching { api.pushTest(token) } }
                    }
                } else {
                    push.unregister()
                    pushActive.value = false
                }
                AuthModel.State.SignedOut -> {
                    pushActive.value = false
                    push.forget()
                }
                else -> Unit
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Offline or no Play services: the 15-minute look stays; the next start tries again.
            pushActive.value = false
        }
    }

    /** FCM made a new token: give it to the server. */
    fun tokenChanged() {
        scope.launch { syncPush(auth.state.value, prefs.notifications.value) }
    }

    /**
     * A push arrived (FCM's thread). On screen the /ws-me alert already chimed, so
     * only a closed app shows it; nothing for a signed-out device or with the switch off.
     */
    fun pushed(message: PushMessage) {
        runBlocking { withTimeoutOrNull(3_000) { auth.state.first { it != AuthModel.State.Restoring } } }
        val signedIn = auth.state.value == AuthModel.State.SignedIn
        // The server reads one thread at a time once it sends structured pushes: the car app's "Marcar como lida" uses that.
        if (message.structured && !prefs.threadReads) prefs.threadReads = true
        if (!PushPolicy.shows(signedIn, prefs.notifications.value, AppForeground.visible.value, message.isTest)) return
        // A message, mention or ask: its thread's conversation (Android Auto reads it); anything else plain (Play rule MF-5).
        val added = if (message.conversation) {
            conversations.add(message) { (conversation, fresh) ->
                ConversationNotifications.post(context, conversation, PushPolicy.alerts(fresh, message.silent), message.structured)
            }
        } else {
            null
        }
        if (added == null) SystemNotifications.post(context, message.title, message.body, message.tag, message.link)
    }

    /**
     * car.notifications: [fresh]'s `counts` are the conversations unread for you on the server; any other one the
     * device still holds was read elsewhere (web, Mac, another phone), so it is forgotten and its notification
     * cancelled (the car neither shows nor reads it again). A failed reply's "Não enviado" notice stays. No-op
     * without `counts` (an older server).
     */
    fun forgetRead(fresh: MeRepository.Fresh) {
        val unread = fresh.me.counts ?: return
        conversations.forgetRead(unread, fresh.asked) { gone -> gone.forEach { ConversationNotifications.cancel(context, it.key) } }
    }

    private fun cancelConversation(key: ConversationKey) {
        ConversationNotifications.cancel(context, key)
        ConversationNotifications.cancelUnsent(context, key)
    }

    /** Set by [enabled]: the next FCM registration asks the server for the welcome push. */
    @Volatile private var welcome = false

    /** Notifications turned on: start from what is there now, and a test push shows it works. */
    fun enabled() {
        welcome = true
        prefs.setNotifications(true)
        scope.launch { baseline() }
    }

    private suspend fun baseline() {
        val current = me.state.value.me ?: return
        val inbox = try { api.inbox() } catch (e: CancellationException) { throw e } catch (_: Exception) { null }
        prefs.seen = Seen.of(current, inbox)
    }

    private fun schedule() {
        val request = PeriodicWorkRequestBuilder<InboxCheckWorker>(15, TimeUnit.MINUTES)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        runCatching { WorkManager.getInstance(context).enqueueUniquePeriodicWork(WORK, ExistingPeriodicWorkPolicy.KEEP, request) }
    }

    private fun unschedule() {
        runCatching { WorkManager.getInstance(context).cancelUniqueWork(WORK) }
    }

    /** One background look: what is new since the last one becomes notifications. */
    suspend fun check() {
        if (AppForeground.visible.value || !prefs.notifications.value) return
        if (SystemNotifications.permission(context, prefs.asked) != Permission.Granted) return
        val asked = System.currentTimeMillis()
        val fresh = api.me()
        forgetRead(MeRepository.Fresh(fresh, asked))
        AppBadge.set(context, AppBadge.count(fresh))
        val inbox = try { api.inbox() } catch (e: CancellationException) { throw e } catch (_: Exception) { null }
        Notices.new(prefs.seen, fresh, inbox).forEach { SystemNotifications.post(context, it) }
        prefs.seen = Seen.of(fresh, inbox)
    }

    private companion object {
        const val WORK = "deco.inbox-check"
    }
}

/** Whether a push becomes a notification. Pure, for the tests. */
object PushPolicy {
    /** A room's push shows only with the app closed (on screen the chime already rang); the test push always shows. */
    fun shows(signedIn: Boolean, notificationsOn: Boolean, visible: Boolean, test: Boolean = false): Boolean =
        signedIn && notificationsOn && (test || !visible)

    /**
     * A conversation's update sounds (and the car announces it) only for a new message the server
     * did not mark `silent`; FCM redelivering one already shown updates it quietly.
     */
    fun alerts(fresh: Boolean, silent: Boolean): Boolean = fresh && !silent
}

/** The 15-minute look while the app is closed (no push). Restores the session first if the process just started. */
class InboxCheckWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext.deco
        val state: StateFlow<AuthModel.State> = app.auth.state
        withTimeoutOrNull(10_000) { state.first { it != AuthModel.State.Restoring } }
        if (state.value != AuthModel.State.SignedIn) return Result.success()
        return try {
            app.alerts.check()
            Result.success()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Offline or the server said no: the next look tries again.
            Result.success()
        }
    }
}
