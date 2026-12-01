package cx.deco.android

import android.app.Application
import androidx.datastore.preferences.preferencesDataStore
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import cx.deco.android.core.AppContainer
import cx.deco.android.core.AppForeground
import cx.deco.android.core.FileCache
import cx.deco.android.core.auth.AuthModel
import cx.deco.android.core.auth.DataStoreTokenStore
import cx.deco.android.core.auth.KeystoreSealer
import cx.deco.android.core.chat.ChatApi
import cx.deco.android.core.chat.ChatHttp
import cx.deco.android.core.chat.ChatOAuth
import cx.deco.android.core.chat.ChatRealtime
import cx.deco.android.core.chat.MeRepository
import cx.deco.android.core.ui.chatImageLoader
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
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

    override val auth by lazy { AuthModel(ChatOAuth(origin, baseHttp), DataStoreTokenStore(tokens, KeystoreSealer()), appScope) }
    val http by lazy { ChatHttp.client(auth, baseHttp) }
    override val api by lazy { ChatApi(origin, http) }
    override val realtime by lazy { ChatRealtime(origin, http, auth::accessToken) }

    /** The cache of what the person's screens last showed; cleared on sign-out. */
    override val cache by lazy { FileCache(File(cacheDir, "chat")) }
    override val me by lazy { MeRepository(api, realtime, appScope, cache) }

    override val foreground get() = AppForeground.visible

    override val imageLoader by lazy { chatImageLoader(this, http) }

    override fun newImageLoader(context: PlatformContext): ImageLoader = imageLoader

    override fun onCreate() {
        super.onCreate()
        AppForeground.install()
        appScope.launch {
            auth.restore()
            // /ws-me lives while signed in and in the foreground; signing out forgets the person's data.
            auth.state.collect { state ->
                when (state) {
                    AuthModel.State.SignedIn -> me.start(foreground)
                    AuthModel.State.SignedOut -> me.clear()
                    else -> Unit
                }
            }
        }
    }
}

val android.content.Context.deco: DecoApplication get() = applicationContext as DecoApplication
