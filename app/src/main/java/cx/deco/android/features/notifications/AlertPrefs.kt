package cx.deco.android.features.notifications

import cx.deco.android.core.Prefs
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * This device's two alert switches, as the web's (web/features/notifications/device.ts):
 * **Notificações** (off until the person turns it on) and **Som** (the in-app
 * chime, on by default). Never sent to the server. Also keeps what the
 * background check already showed ([seen]), so nothing is announced twice.
 */
class AlertPrefs(private val store: Prefs.Store) {
    private val _sound = MutableStateFlow(store.string(SOUND) != OFF)
    val sound: StateFlow<Boolean> = _sound.asStateFlow()

    private val _notifications = MutableStateFlow(store.bool(NOTIFY))
    val notifications: StateFlow<Boolean> = _notifications.asStateFlow()

    fun setSound(on: Boolean) {
        store.putString(SOUND, if (on) ON else OFF)
        _sound.value = on
    }

    fun setNotifications(on: Boolean) {
        store.putBool(NOTIFY, on)
        _notifications.value = on
    }

    /** True once this device asked the system for the permission (a later "no" without a dialog = blocked). */
    var asked: Boolean
        get() = store.bool(ASKED)
        set(value) = store.putBool(ASKED, value)

    /** True once the app asked on its own, the first time it opened signed in ([AskNotificationsOnce]): never again. */
    var prompted: Boolean
        get() = store.bool(PROMPTED)
        set(value) = store.putBool(PROMPTED, value)

    /** What was already there (or shown) at the last look; null = never looked. */
    var seen: Seen?
        get() = store.string(SEEN)?.let(Seen::decode)
        set(value) = store.putString(SEEN, value?.encode())

    /** FCM's registration token, once the server took it (features/notifications FcmPush). */
    var pushToken: String?
        get() = store.string(PUSH_TOKEN)
        set(value) = store.putString(PUSH_TOKEN, value)

    /**
     * The server sent a structured push (decocms/chat#901), so `POST /api/books/:id/read` takes
     * `{thread, upTo}`: the car app's "Marcar como lida" then reads one thread, not the room
     * ([ReadPolicy]). A server fact, not the person's: kept across sign-outs.
     */
    var threadReads: Boolean
        get() = store.bool(THREAD_READS)
        set(value) = store.putBool(THREAD_READS, value)

    /**
     * Which signed-in account this is, as a number that changes on every sign-out. A car reply
     * queued under one account carries it, and its worker stays quiet (no post, no draft, no
     * "Não enviado") when the account changed meanwhile (the session has no account id of its own).
     */
    val accountEpoch: Long get() = store.string(EPOCH)?.toLongOrNull() ?: 0

    /** Signed out: forget what was seen and this device's push registration (the switches stay: they are the device's). */
    fun clearPerson() {
        seen = null
        pushToken = null
        store.putString(EPOCH, (accountEpoch + 1).toString())
    }

    companion object {
        const val SOUND = "alerts.sound"
        const val NOTIFY = "alerts.notifications"
        const val ASKED = "alerts.asked"
        const val PROMPTED = "alerts.prompted"
        const val SEEN = "alerts.seen"
        const val PUSH_TOKEN = "alerts.pushToken"
        const val EPOCH = "alerts.accountEpoch"
        const val THREAD_READS = "alerts.threadReads"
        private const val ON = "1"
        private const val OFF = "0"
    }
}
