package cx.deco.android

import android.app.Application
import androidx.datastore.preferences.preferencesDataStore
import cx.deco.android.core.auth.AuthModel
import cx.deco.android.core.auth.DataStoreTokenStore
import cx.deco.android.core.auth.KeystoreSealer
import cx.deco.android.core.chat.ChatApi
import cx.deco.android.core.chat.ChatHttp
import cx.deco.android.core.chat.ChatOAuth
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import okhttp3.HttpUrl.Companion.toHttpUrl

private val android.content.Context.tokens by preferencesDataStore(name = "tokens")

/** Process-wide state: the session and the HTTP clients, built once. */
class DecoApplication : Application() {
    /** Outlives screens, so a sign-in survives rotation. */
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    val origin by lazy { BuildConfig.CHAT_ORIGIN.toHttpUrl() }
    private val baseHttp by lazy { ChatOAuth.newHttpClient() }

    val auth by lazy { AuthModel(ChatOAuth(origin, baseHttp), DataStoreTokenStore(tokens, KeystoreSealer()), appScope) }
    val api by lazy { ChatApi(origin, ChatHttp.client(auth, baseHttp)) }

    override fun onCreate() {
        super.onCreate()
        appScope.launch { auth.restore() }
    }
}

val android.content.Context.deco: DecoApplication get() = applicationContext as DecoApplication
