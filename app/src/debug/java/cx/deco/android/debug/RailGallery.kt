package cx.deco.android.debug

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import cx.deco.android.core.LocalAppContainer
import cx.deco.android.core.chat.Book
import cx.deco.android.core.chat.ChatApi
import cx.deco.android.core.chat.ChatJson
import cx.deco.android.core.chat.ChatRealtime
import cx.deco.android.core.chat.Me
import cx.deco.android.core.chat.MeRepository
import cx.deco.android.deco
import cx.deco.android.features.home.HomeModel
import cx.deco.android.features.home.PrefsOnboardingStore
import cx.deco.android.features.home.Rail
import cx.deco.android.features.home.RailColumn
import cx.deco.android.features.home.RailOthers
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody

/**
 * navigation.rail-active with made-up rooms (`--es rail on`): the rail column and, beside it, the search with only the
 * quiet rooms outside folders ("Outras salas (N)", [RailOthers]). Geral has your agent on, Produto a star; "Sala do link"
 * was opened 2 h ago (the 24 h window, deco.chat thread ee29f46e: a room opened by a link and left stays), Arquivo 3
 * days ago; Marketing and Financeiro were never opened. Nothing leaves the device.
 */
@Composable
fun RailGallery(activity: ComponentActivity) {
    val now = remember { System.currentTimeMillis() }
    val me = remember { railMe(now) }
    val home = remember {
        val api = ChatApi("https://example.invalid/".toHttpUrl(), railServer(me))
        val rt = ChatRealtime(api.origin, OkHttpClient(), token = { "tok" })
        HomeModel(MeRepository(api, rt, activity.lifecycleScope), api, { _, _, _ -> }, PrefsOnboardingStore(activity))
    }
    LaunchedEffect(home) { home.refresh() }
    val state by home.me.collectAsStateWithLifecycle()
    val quiet = Rail.drawn(Rail.entries(state.me)) { Rail.isActiveRoom(state.me, it, null) }.second
    CompositionLocalProvider(LocalAppContainer provides activity.deco) {
        Row(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).safeDrawingPadding()) {
            RailColumn(
                model = home, selected = null, onHome = {}, onOpenRoom = {}, onCompany = {}, onSearch = {},
                onNewRoom = {}, onNewMessage = {}, onEdit = {}, onOpenSettings = {}, onOpenArchived = {}, onSignOut = {},
                modifier = Modifier.fillMaxHeight(),
            )
            Box(Modifier.weight(1f).fillMaxHeight()) {
                RailOthers(state.me, "", quiet, onOpenRoom = {}, onAgentOn = {})
            }
        }
    }
}

private fun railMe(now: Long): Me {
    val at = now.toDouble()
    val hour = 3_600_000.0
    return Me(
        email = "ana@example.test",
        name = "Ana",
        books = listOf(
            Book("g1", "Geral", tint = "purple", position = 0.0, agentOn = true),
            Book("g2", "Produto", tint = "yellow", position = 1.0, favoriteAt = at - 48 * hour),
            Book("g3", "Sala do link", tint = "blue", position = 2.0, openedAt = at - 2 * hour),
            Book("g4", "Arquivo", tint = "green", position = 3.0, openedAt = at - 72 * hour),
            Book("g5", "Marketing", tint = "pink", position = 4.0),
            Book("g6", "Financeiro", tint = "orange", position = 5.0),
        ),
    )
}

private fun railServer(me: Me): OkHttpClient = OkHttpClient.Builder().addInterceptor { chain ->
    val request = chain.request()
    val answer = if (request.url.encodedPath == "/api/me") ChatJson.encodeToString(Me.serializer(), me) else "{}"
    Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200).message("OK").body(answer.toResponseBody()).build()
}.build()
