package cx.deco.android

import android.app.Application
import androidx.datastore.preferences.preferencesDataStore
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import cx.deco.android.core.AppContainer
import cx.deco.android.core.AppForeground
import cx.deco.android.core.AppLock
import cx.deco.android.core.Connectivity
import cx.deco.android.core.Prefs
import cx.deco.android.core.FileCache
import cx.deco.android.features.chat.Drafts
import cx.deco.android.features.chat.OutboxStore
import cx.deco.android.core.auth.AndroidExchangeGate
import cx.deco.android.core.auth.AuthModel
import cx.deco.android.core.auth.DataStoreTokenStore
import cx.deco.android.core.auth.KeystoreSealer
import cx.deco.android.core.chat.ChatApi
import cx.deco.android.core.chat.ChatHttp
import cx.deco.android.core.chat.ChatOAuth
import cx.deco.android.core.chat.ChatRealtime
import cx.deco.android.core.chat.MeRepository
import cx.deco.android.core.ui.chatImageLoader
import cx.deco.android.features.notifications.AlertPrefs
import cx.deco.android.features.notifications.ConversationStore
import cx.deco.android.features.notifications.DeviceAlerts
import cx.deco.android.features.notifications.FcmPush
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import okhttp3.HttpUrl.Companion.toHttpUrl
import java.io.File

private val android.content.Context.tokens by preferencesDataStore(name = "tokens")

/** Process-wide state: the session, the HTTP clients and the live /api/me, built once. */
class DecoApplication : Application(), AppContainer, SingletonImageLoader.Factory {
    /** Outlives screens, so a sign-in survives rotation. */
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    val origin by lazy { BuildConfig.CHAT_ORIGIN.toHttpUrl() }
    private val baseHttp by lazy { ChatOAuth.newHttpClient() }

    override val auth by lazy { AuthModel(ChatOAuth(origin, baseHttp), DataStoreTokenStore(tokens, KeystoreSealer()), appScope, gate = AndroidExchangeGate(this)) }
    val http by lazy { ChatHttp.client(auth, baseHttp) }
    override val api by lazy { ChatApi(origin, http) }
    override val realtime by lazy { ChatRealtime(origin, http, auth::accessToken, unauthorized = { auth.tokenAfterRejection(it) }) }

    /** The cache of what the person's screens last showed; cleared on sign-out. */
    override val cache by lazy { FileCache(File(cacheDir, "chat")) }
    override val me by lazy { MeRepository(api, realtime, appScope, cache) }

    /** This device's preferences: theme, language, lock. */
    val prefs by lazy { Prefs(Prefs.store(this)) }
    val lock by lazy { AppLock(enabled = { prefs.lockEnabled }) }

    /** ⇅ "Ordenar e mostrar": each list's choice, per person (features/home/ListView). */
    val listViews by lazy { cx.deco.android.features.home.ListViewStore(Prefs.store(this)) }

    /** The chime, local notifications and push (features/notifications). */
    val alerts by lazy {
        val prefs = AlertPrefs(Prefs.store(this))
        DeviceAlerts(this, prefs, auth, api, me, appScope, FcmPush(this, api, prefs), conversations)
    }

    /** car.notifications: each conversation's unread messages, in the files dir (outlives the process); cleared on sign-out. */
    val conversations by lazy { ConversationStore(FileCache(File(filesDir, "conversations"))) }

    /**
     * Visible and online: sockets stop while there is no network and reconnect
     * the moment it is back, instead of waiting out the backoff.
     */
    override val foreground: StateFlow<Boolean> by lazy {
        combine(AppForeground.visible, Connectivity.online) { visible, online -> visible && online }
            .stateIn(appScope, SharingStarted.Eagerly, AppForeground.visible.value && Connectivity.online.value)
    }

    override val imageLoader by lazy { chatImageLoader(this, http) }

    override fun newImageLoader(context: PlatformContext): ImageLoader = imageLoader

    override fun onCreate() {
        super.onCreate()
        AppForeground.install()
        // composer.drafts: kept in the files dir (not the evictable cache), forgotten on sign-out.
        Drafts.install(FileCache(File(filesDir, "drafts")))
        // chat.optimistic-send: the unsent messages, kept the same way and forgotten on sign-out.
        OutboxStore.install(FileCache(File(filesDir, "outbox")))
        Connectivity.install(this)
        alerts.start()
        // The lock counts its 5 minutes from when the last screen left.
        appScope.launch {
            AppForeground.visible.drop(1).collect { visible -> if (visible) lock.willEnterForeground() else lock.didEnterBackground() }
        }
        appScope.launch {
            auth.restore()
            // /ws-me lives while signed in and in the foreground; signing out forgets the person's data.
            auth.state.collect { state ->
                when (state) {
                    AuthModel.State.SignedIn -> me.start(foreground)
                    AuthModel.State.SignedOut -> { me.clear(); Drafts.clear(); OutboxStore.clear() }
                    else -> Unit
                }
            }
        }
    }
}

val android.content.Context.deco: DecoApplication get() = applicationContext as DecoApplication
