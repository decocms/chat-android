package cx.deco.android.debug

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import cx.deco.android.core.chat.MAIN_THREAD
import cx.deco.android.core.chat.Me
import cx.deco.android.core.chat.MeRepository
import cx.deco.android.core.chat.RoomState
import cx.deco.android.core.ui.Spacing
import cx.deco.android.deco
import cx.deco.android.features.home.HomeModel
import cx.deco.android.features.home.NewRoomSheet
import cx.deco.android.features.home.PrefsOnboardingStore
import cx.deco.android.features.home.RoomIconHost
import cx.deco.android.features.home.RoomTitleMenu
import cx.deco.android.features.room.BackButton
import cx.deco.android.features.room.RoomBar
import cx.deco.android.features.room.RoomShell
import cx.deco.android.features.room.RoomTitle
import cx.deco.android.features.rooms.IconAgent
import cx.deco.android.features.rooms.RoomIconActions
import cx.deco.android.features.rooms.RoomIconHint
import cx.deco.android.features.rooms.RoomIconSheet
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody

/**
 * "Ícone da sala" and its places (decocms/chat#1759) over made-up rooms, for screenshots (`--es roomIcon <mode>`):
 * `dialog` (agent on), `off` (agent off: "Ligar agent"), `picked` (an idea picked: the preview), `more` (after "Gerar
 * outras"), `banner` (a new room's top bar with "Dê uma cara pra esta sala"), `menu` (the long press on the room's name:
 * the room menu), `newroom` ("Nova sala" with "Escolher ícone · opcional"), `draft` (the dialog from Nova sala). The
 * real composables; a fake /api/me that answers every write with {}. Nothing leaves the device.
 */
@Composable
fun RoomIconGallery(activity: ComponentActivity, mode: String) {
    val now = remember { System.currentTimeMillis() }
    val home = remember {
        val api = ChatApi("https://example.invalid/".toHttpUrl(), fakeServer(now))
        val rt = ChatRealtime(api.origin, OkHttpClient(), token = { "tok" })
        HomeModel(MeRepository(api, rt, activity.lifecycleScope), api, { _, _, _ -> }, PrefsOnboardingStore(activity))
    }
    LaunchedEffect(home) { home.refresh() }
    val state by home.me.collectAsStateWithLifecycle()
    val nothing = object : RoomIconActions {
        override suspend fun save(png: ByteArray): Int? = null
    }
    CompositionLocalProvider(LocalAppContainer provides activity.deco) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            val book = state.me?.books?.firstOrNull { it.id == ROOM }
            Column(Modifier.fillMaxSize().safeDrawingPadding()) {
                if (book == null) return@Column
                when (mode) {
                    "dialog" -> RoomIconHost(home, ROOM, onDismiss = {})
                    "off" -> RoomIconHost(home, ROOM_OFF, onDismiss = {})
                    "picked", "more" -> RoomIconSheet(
                        title = book.title, tint = book.tint, roomId = ROOM, icon = null, agent = IconAgent.On,
                        actions = nothing, onDismiss = {}, startPick = if (mode == "picked") 1 else null, startRound = if (mode == "more") 1 else 0,
                    )
                    "draft" -> RoomIconSheet(
                        title = "Lançar o app Android", tint = null, roomId = null, icon = null, agent = null,
                        actions = nothing, onDismiss = {},
                    )
                    "newroom" -> NewRoomSheet(home, onDismiss = {}, opened = {})
                    "banner", "menu" -> {
                        TopBar(book, state.me?.email, home, menu = mode == "menu")
                        if (mode == "banner") RoomIconHint(book.title, book.tint, onOpen = {}, onClose = {})
                        Box(Modifier.fillMaxWidth().padding(Spacing.screen)) {
                            Text(
                                "Sala criada agora. Escreva a primeira mensagem.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
}

/** The room's top bar as RoomScreen draws it on a phone: ←, the icon and name (2 online), with its title menu. */
@Composable
private fun TopBar(book: Book, me: String?, home: HomeModel, menu: Boolean) {
    RoomBar(
        navigation = { BackButton(waiting = 0, description = "Suas salas", onClick = {}) },
        title = {
            Box(Modifier.weight(1f)) {
                RoomTitle(
                    modifier = Modifier.fillMaxWidth(),
                    onLongPress = {},
                    roomId = book.id,
                    book = book,
                    icon = book.icon,
                    me = me,
                    state = RoomState(title = book.title, me = me),
                    roomTitle = book.title,
                    thread = MAIN_THREAD,
                    group = false,
                    crumb = false,
                    paneTitle = null,
                    subtitle = RoomShell.Subtitle.Online(online = 2, agents = 1),
                )
                if (menu) RoomTitleMenu(home, book.id, expanded = true, onDismiss = {}, onNotice = {})
            }
        },
        actions = {},
    )
}

private const val ROOM = "aurora000001"
private const val ROOM_OFF = "aurora000002"

/** /api/me with two rooms Dex made an hour ago, no icon (one with Dex's agent on, one off); every write answers {}. */
private fun fakeServer(now: Long): OkHttpClient {
    val at = now.toDouble() - 3_600_000
    val me = Me(
        email = "dex@deco.cx",
        name = "Dex",
        books = listOf(
            Book(ROOM, "Aurora Casa · lançamento", updatedAt = at, owner = "dex@deco.cx", createdAt = at, members = "dex@deco.cx,ana@deco.cx", agentOn = true),
            Book(ROOM_OFF, "Aurora Casa · lançamento", updatedAt = at, owner = "dex@deco.cx", createdAt = at, members = "dex@deco.cx,ana@deco.cx"),
        ),
    )
    return OkHttpClient.Builder().addInterceptor { chain ->
        val request = chain.request()
        val answer = if (request.url.encodedPath == "/api/me") ChatJson.encodeToString(Me.serializer(), me) else "{}"
        Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200).message("OK").body(answer.toResponseBody()).build()
    }.build()
}
