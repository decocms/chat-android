package cx.deco.android.debug

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import cx.deco.android.core.AppContainer
import cx.deco.android.core.LocalAppContainer
import cx.deco.android.core.LocalRoomSession
import cx.deco.android.core.chat.ChatApi
import cx.deco.android.core.chat.ChatRealtime
import cx.deco.android.core.chat.Epic
import cx.deco.android.core.chat.MeRepository
import cx.deco.android.core.chat.Message
import cx.deco.android.core.chat.RoomEvent
import cx.deco.android.core.chat.RoomSnapshot
import cx.deco.android.core.chat.RoomState
import cx.deco.android.deco
import cx.deco.android.features.chat.ChatPane
import cx.deco.android.features.home.HomeModel
import cx.deco.android.features.home.PhoneTab
import cx.deco.android.features.home.PhoneTabStore
import cx.deco.android.features.home.PrefsOnboardingStore
import cx.deco.android.features.room.LocalRoomActions
import cx.deco.android.features.room.RoomActions
import cx.deco.android.navigation.RailShell
import cx.deco.android.navigation.ShellModel
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody

/**
 * "Pedido de ok" (decocms/chat#1660), `--es review one|many|inbox`: the real ChatPane over a made-up room whose socket
 * never opens, with /api/me answered here. `one`: one task of yours in review, its chip over the composer; `many`: two
 * of them (and a message for you), "2 esperando você"; a tap on the chip scrolls to the agent's ask and lights it.
 * `inbox`: the Threads list with the review's row; a tap opens the thread at the agent's ask. No server.
 */
@Composable
fun ReviewGallery(activity: ComponentActivity, mode: String, width: Int = 0) {
    val fakeApi = remember { ChatApi("https://example.invalid/".toHttpUrl(), reviewHttp(mode)) }
    val fakeMe = remember { MeRepository(fakeApi, ChatRealtime(fakeApi.origin, OkHttpClient(), token = { "tok" }), activity.lifecycleScope) }
    LaunchedEffect(fakeMe) { fakeMe.load() }
    val app = activity.deco
    val container = remember {
        object : AppContainer by app {
            override val api: ChatApi = fakeApi
            override val me: MeRepository = fakeMe
        }
    }
    // `--ei width 320`: the screen at a phone's least width, to see the chip's words cut with … and never spill.
    androidx.compose.foundation.layout.Box(
        if (width > 0) Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).wrapContentWidth(Alignment.Start).width(width.dp)
        else Modifier.fillMaxSize(),
    ) {
    CompositionLocalProvider(LocalAppContainer provides container) {
        if (mode != "inbox") {
            ReviewRoom(container, null)
            return@CompositionLocalProvider
        }
        val shell = remember { ShellModel() }
        val home = remember {
            PhoneTabStore.save(activity, PhoneTab.Threads)
            HomeModel(fakeMe, fakeApi, { _, _, _ -> }, PrefsOnboardingStore(activity))
        }
        RailShell(
            shellModel = shell,
            homeModel = home,
            // The room as RoomScreen opens it: the route's message is the session's focus (scrolled to, lit).
            room = { route, _, _ -> ReviewRoom(container, route.messageId) },
            onOpenRoom = { route, from -> shell.open(route, from) },
            onCompany = {},
            onSearch = {},
            onNewRoom = {},
            onNewMessage = {},
            onEdit = {},
            onOpenSettings = {},
            onOpenArchived = {},
            onSignOut = {},
            userCenter = {},
        )
    }
    }
}

@Composable
private fun ReviewRoom(container: AppContainer, messageId: Long?) {
    val scope = rememberCoroutineScope()
    val session = remember { container.roomSession(ROOM, THREAD, scope, reviewRoom()) }
    LaunchedEffect(messageId) { messageId?.let { session.focus.value = it } }
    val actions = remember {
        object : RoomActions {
            override fun openThread(thread: String, messageId: Long?) {
                session.open(thread)
                messageId?.let { session.focus.value = it }
            }
            override fun openRoom(roomId: String, thread: String?) {}
            override fun openProfile(who: String) {}
            override fun openPane(id: String) {}
            override fun closePane() {}
            override fun notify(text: String) {}
        }
    }
    // The room's pane sits in a Surface that sets the text colour; so does this.
    CompositionLocalProvider(LocalRoomSession provides session, LocalRoomActions provides actions) {
        androidx.compose.material3.Surface(color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).safeDrawingPadding()) {
            Text(
                "Login no Android", Modifier.padding(16.dp), style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onBackground,
            )
            HorizontalDivider()
            ChatPane(ROOM, THREAD, Modifier.fillMaxSize())
        }
        }
    }
}

private const val ROOM = "galleryreview"
private const val THREAD = "e1"

private fun reviewRoom(): RoomState {
    val now = System.currentTimeMillis()
    fun m(id: Long, author: String, text: String, ago: Double, name: String? = null) =
        Message(
            id = id, author = author, ts = now - ago * 60_000.0, text = text, thread = THREAD,
            kind = name?.let { "agent" }, agentName = name,
        )
    return RoomState().apply(
        RoomEvent.State(
            RoomSnapshot(
                me = "dex@deco.cx",
                members = listOf("dex@deco.cx", "ana@deco.cx"),
                names = mapOf("dex@deco.cx" to "Dex", "ana@deco.cx" to "Ana"),
                messages = listOf(
                    m(1, "dex@deco.cx", "Claude, o login não volta pro app depois do Permitir. Consegue olhar?", 95.0),
                    m(2, "dex@deco.cx", "Achei: o código chegava antes da rede do app voltar. Agora a troca espera o app estar na frente.", 80.0, "claude"),
                    m(3, "dex@deco.cx", "Pronto: o login volta pro app depois do Permitir, testei no emulador. Pode dar seu ok?", 70.0, "claude"),
                    m(4, "ana@deco.cx", "Testei aqui no meu também, funcionou.", 60.0),
                    m(5, "dex@deco.cx", "Codex, escreve as notas da versão enquanto isso?", 50.0),
                    m(6, "dex@deco.cx", "Notas da versão prontas em docs/release.md. Pode aprovar?", 40.0, "codex"),
                    m(7, "ana@deco.cx", "Dex, a gente sobe hoje ou amanhã?", 30.0),
                    m(8, "dex@deco.cx", "Hoje, depois do ok.", 25.0),
                    m(9, "ana@deco.cx", "Combinado. Vou avisar o time.", 20.0),
                    m(10, "ana@deco.cx", "Dex, revisa o texto do aviso antes?", 10.0),
                ),
                epics = listOf(Epic(id = THREAD, title = "Login no Android", owner = "dex@deco.cx", fromMsg = 1)),
            ),
        ),
        THREAD,
    )
}

private fun reviewHttp(mode: String): OkHttpClient {
    val now = System.currentTimeMillis()
    fun about(agent: String, msg: Long) = "\"{\\\"agent\\\":\\\"$agent\\\",\\\"msg\\\":$msg}\""
    val claude = """{"book_id":"$ROOM","room":"Android","ref":"tT1","thread":"$THREAD","topic":"Login no Android","text":"Login volta pro app","ts":${now - 4_200_000},"about":${about("claude", 3)}}"""
    val codex = """{"book_id":"$ROOM","room":"Android","ref":"tT2","thread":"$THREAD","topic":"Login no Android","text":"Notas da versão","ts":${now - 2_400_000},"about":${about("codex", 6)}}"""
    val ana = """{"book_id":"$ROOM","room":"Android","ref":"m10","thread":"$THREAD","topic":"Login no Android","author":"ana@deco.cx","author_name":"Ana","text":"Dex, revisa o texto do aviso antes?","ts":${now - 600_000}}"""
    val waits = if (mode == "many") "[$claude,$codex,$ana]" else "[$claude]"
    val me = """{"email":"dex@deco.cx","name":"Dex","dm":"self","books":[
        {"id":"$ROOM","title":"Android","updated_at":${now - 600_000},"last_human_id":10,"read_id":10,"last_text":"Dex, revisa o texto do aviso antes?","last_by_name":"Ana"}],
        "waits":$waits,"counts":{},"notification_level":"activity"}"""
    val threads = """{"threads":[
        {"book_id":"$ROOM","room":"Android","thread":"$THREAD","title":"Login no Android","why":["wrote"],"creator":"dex@deco.cx","creator_agent":null,
         "last":{"id":10,"author":"ana@deco.cx","author_name":"Ana","kind":null,"name":null,"via":null,"text":"Dex, revisa o texto do aviso antes?"},
         "ts":${now - 600_000},"done":false,"status":"review","tasks":{"done":1,"total":1}}],"next":null}"""
    return OkHttpClient.Builder().addInterceptor { chain ->
        val path = chain.request().url.encodedPath
        val body = when (path) {
            "/api/me" -> me
            "/api/inbox" -> """{"waits":$waits}"""
            "/api/inbox/threads" -> threads
            else -> "{}"
        }
        Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK").body(body.toResponseBody()).build()
    }.build()
}

