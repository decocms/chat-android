package cx.deco.android.debug

import cx.deco.android.deco

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import cx.deco.android.core.chat.Ack
import cx.deco.android.core.chat.Book
import cx.deco.android.core.chat.Me
import cx.deco.android.core.chat.MAIN_THREAD
import cx.deco.android.core.chat.Message
import cx.deco.android.core.chat.Receipt
import cx.deco.android.core.chat.RoomEvent
import cx.deco.android.core.chat.RoomSnapshot
import cx.deco.android.core.chat.RoomState
import cx.deco.android.designsystem.DecoTheme
import cx.deco.android.features.chat.Footers
import cx.deco.android.features.chat.MessageRow
import cx.deco.android.features.chat.RowActions
import cx.deco.android.features.home.RoomRow
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.res.painterResource
import cx.deco.android.R
import cx.deco.android.core.chat.Attachment
import cx.deco.android.core.chat.Epic
import cx.deco.android.features.chat.AttachButton
import cx.deco.android.features.chat.ChatModel
import cx.deco.android.features.chat.ChatRoom
import cx.deco.android.features.chat.Composer
import cx.deco.android.features.chat.ComposerSlots
import cx.deco.android.features.chat.DaySeparator
import cx.deco.android.features.chat.Timeline
import cx.deco.android.features.chat.TimelineItem
import cx.deco.android.features.chat.WorkingCard
import cx.deco.android.features.chat.hangBelow
import cx.deco.android.features.chat.RoundControl
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.serialization.json.JsonObject

/**
 * Debug builds only: pieces of the app drawn with made-up rows, so their look can be checked on a device
 * without signing in (`adb shell am start -n cx.deco.android/.debug.GalleryActivity [--ez dark true] [--ez room true] [--ez mentions true] [--ez badges true]`;
 * `room`: a room on a phone, room-shell.phone-layout; `--es delete menu|member|confirm|busy|refused`: "Apagar sala";
 * `--es inbox threads|rooms|agents|usage`: the new Inbox, [InboxGallery]; `--es brief summary|remind|triage|stamp|end|queue|answered|undo|triageundo|undofail|dismissedlist|restored|shortcut`:
 * chat's summary of the day, [BriefGallery]; `--es team list|menu|sheet|mine`: Pessoas with the agent chips, [TeamGallery];
 * `--es folders on`: rename, move, new and delete folders, [FolderGallery]; `--es rail on`: the rail's active rooms and
 * "Outras salas (N)", [RailGallery]; `--es parity <screen>`: the parity sweep's screens, [ParityGallery];
 * `--es threadNews on|read`: "N novas" on thread cards, [ThreadNewsGallery];
 * `--es threadRows inbox|room|sidebar`: a thread row's 50/50 icon in each state, [ThreadRowsGallery];
 * `--es addAgent on`: "Adicionar agent", [AddAgentGallery];
 * `--es links on`: a tap on `#doc:<thread>` / `#doc` / `#e` / `#m` links in the real chat and Doc panes, [LinksGallery];
 * `--es review one|many|inbox`: "Pedido de ok", the review chip and the Inbox row that go to the agent's ask, [ReviewGallery];
 * `--es welcome connect|wait`: the welcome's "Qual IA você usa?" and the wait after a pick, [WelcomeGallery];
 * `--es whatsNew few|many|none|failed|loading`: "O que há de novo", [WhatsNewGallery];
 * `--es roomIcon dialog|off|picked|more|banner|menu|newroom|draft`: "Ícone da sala" and its places, [RoomIconGallery];
 * `--es seen on`: the faces and ✓/✓✓ under a thread's message, per thread, [SeenGallery]).
 * Nothing here talks to a server.
 */
class GalleryActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val forceDark = if (intent.hasExtra("dark")) intent.getBooleanExtra("dark", false) else null
        // "Ícone da sala" and its places (decocms/chat#1759): `--es roomIcon dialog|off|picked|more|banner|menu|newroom|draft`.
        intent.getStringExtra("roomIcon")?.let { mode ->
            setContent { DecoTheme(dark = forceDark ?: isSystemInDarkTheme()) { RoomIconGallery(this, mode) } }
            return
        }
        // The parity sweep's screens (doc versions, files, reminders, message menu, polls): ParityGallery.
        intent.getStringExtra("parity")?.let { mode ->
            setContent { DecoTheme(dark = forceDark ?: isSystemInDarkTheme()) { ParityGallery(mode) } }
            return
        }
        // room-sidebar.thread-card-news (decocms/chat#1615): `--es threadNews on|read`, [ThreadNewsGallery].
        intent.getStringExtra("threadNews")?.let { mode ->
            setContent { DecoTheme(dark = forceDark ?: isSystemInDarkTheme()) { ThreadNewsGallery(mode) } }
            return
        }
        // navigation.sidebar-box: `--es threadRows inbox|room|sidebar`, [ThreadRowsGallery].
        intent.getStringExtra("threadRows")?.let { mode ->
            plainPictures(this)
            setContent { DecoTheme(dark = forceDark ?: isSystemInDarkTheme()) { ThreadRowsGallery(mode) } }
            return
        }
        // "Pedido de ok" (decocms/chat#1660): `--es review one|many|inbox` (`--ei width 320`: a narrow phone), [ReviewGallery].
        intent.getStringExtra("review")?.let { mode ->
            val width = intent.getIntExtra("width", 0)
            setContent { DecoTheme(dark = forceDark ?: isSystemInDarkTheme()) { ReviewGallery(this, mode, width) } }
            return
        }
        // The welcome's "Qual IA você usa?" and the wait (thread 84a670d1): `--es welcome connect|wait`
        // (`--es lang en`, `--ei width 360`), [WelcomeGallery].
        intent.getStringExtra("welcome")?.let { mode ->
            val lang = intent.getStringExtra("lang") ?: "pt"
            val width = intent.getIntExtra("width", 0)
            setContent { DecoTheme(dark = forceDark ?: isSystemInDarkTheme()) { WelcomeGallery(mode, lang, width) } }
            return
        }
        // home.update-notes, "O que há de novo" (thread 1497d9bb): `--es whatsNew few|many|none|failed|loading`, [WhatsNewGallery].
        intent.getStringExtra("whatsNew")?.let { mode ->
            setContent { DecoTheme(dark = forceDark ?: isSystemInDarkTheme()) { WhatsNewGallery(mode) } }
            return
        }
        // "Adicionar agent" with the in-app prompt line (thread 84a670d1): `--es addAgent on`, [AddAgentGallery].
        if (intent.hasExtra("addAgent")) {
            setContent { DecoTheme(dark = forceDark ?: isSystemInDarkTheme()) { AddAgentGallery(deco) } }
            return
        }
        // chat.day-pill (thread a87db314): `--es dayPill main|thread|dm|inbox`, [DayPillGallery].
        intent.getStringExtra("dayPill")?.let { mode ->
            setContent { DecoTheme(dark = forceDark ?: isSystemInDarkTheme()) { DayPillGallery(deco, mode) } }
            return
        }
        // In-room links (deco.chat thread 84ea1892): `--es links on`, [LinksGallery].
        if (intent.hasExtra("links")) {
            setContent { DecoTheme(dark = forceDark ?: isSystemInDarkTheme()) { LinksGallery(deco) } }
            return
        }
        // chat.receipts per thread (deco.chat thread 91d2d2bb): `--es seen on`, [SeenGallery].
        if (intent.hasExtra("seen")) {
            setContent { DecoTheme(dark = forceDark ?: isSystemInDarkTheme()) { SeenGallery() } }
            return
        }
        // The new Inbox (decocms/chat #1238): the bar, Salas and "Seus agents", full screen (they scroll themselves).
        // chat's summary of the day in the smart Inbox (decocms/chat #1355): [BriefGallery].
        intent.getStringExtra("brief")?.let { mode ->
            setContent { DecoTheme(dark = forceDark ?: isSystemInDarkTheme()) { BriefGallery(this, mode) } }
            return
        }
        // Pessoas, design "B" (decocms/chat#1374): [TeamGallery].
        intent.getStringExtra("team")?.let { mode ->
            setContent { DecoTheme(dark = forceDark ?: isSystemInDarkTheme()) { TeamGallery(mode) } }
            return
        }
        // navigation.rail-active: the rail and "Outras salas (N)" over made-up rooms (agent on, star, opened today), [RailGallery].
        if (intent.hasExtra("rail")) {
            setContent { DecoTheme(dark = forceDark ?: isSystemInDarkTheme()) { RailGallery(this) } }
            return
        }
        // navigation.folders: the home in "Minha ordem" over a fake server that keeps what it is told, [FolderGallery].
        if (intent.hasExtra("folders")) {
            setContent { DecoTheme(dark = forceDark ?: isSystemInDarkTheme()) { FolderGallery(this) } }
            return
        }
        // deco.chat thread 04b8d09e: a thread's and a room's menus (Renomear thread, the read item), [ReadMenuGallery].
        intent.getStringExtra("readmenu")?.let { mode ->
            setContent { DecoTheme(dark = forceDark ?: isSystemInDarkTheme()) { ReadMenuGallery(this, mode) } }
            return
        }
        intent.getStringExtra("inbox")?.let { mode ->
            setContent { DecoTheme(dark = forceDark ?: isSystemInDarkTheme()) { InboxGallery(this, mode) } }
            return
        }
        // reminders.edit: Lembretes, one with an error (`--ez reminders true`): RemindersGallery.
        if (intent.getBooleanExtra("reminders", false)) {
            setContent { DecoTheme(dark = forceDark ?: isSystemInDarkTheme()) { RemindersGallery() } }
            return
        }
        setContent {
            DecoTheme(dark = forceDark ?: isSystemInDarkTheme()) {
                // The app's screens sit in a Scaffold/Surface that sets the text colour; the gallery has none.
                androidx.compose.runtime.CompositionLocalProvider(androidx.compose.material3.LocalContentColor provides MaterialTheme.colorScheme.onBackground) {
                Column(
                    Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).safeDrawingPadding()
                        .verticalScroll(rememberScrollState()),
                ) {
                    if (intent.getBooleanExtra("room", false)) {
                        // room-shell.phone-layout: a room's timeline, its working card and its composer.
                        androidx.compose.runtime.CompositionLocalProvider(
                            // The audio card downloads through the app's api (only when tapped).
                            cx.deco.android.core.LocalAppContainer provides this@GalleryActivity.deco,
                            // A sample: its audio card asks the server for a file that is not there and shows ▶ again.
                            cx.deco.android.features.chat.LocalRichEnv provides cx.deco.android.features.chat.RichEnv(
                                roomId = "gallery",
                                context = cx.deco.android.features.chat.richContext(remember { phoneRoom() }, "gallery"),
                            ),
                        ) { PhoneRoom() }
                        return@Column
                    }
                    if (intent.getBooleanExtra("mentions", false)) {
                        // decocms/chat#1404: @room, @sala and @todos draw purple, as your own mention; @ana stays plain.
                        androidx.compose.runtime.CompositionLocalProvider(
                            cx.deco.android.features.chat.LocalRichEnv provides cx.deco.android.features.chat.RichEnv(
                                context = cx.deco.android.features.chat.RichContext(me = setOf("dex")),
                            ),
                        ) {
                            Text("Gallery · @room mentions", Modifier.padding(16.dp), style = MaterialTheme.typography.titleMedium)
                            HorizontalDivider()
                            Column(Modifier.padding(16.dp), verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(12.dp)) {
                                for (text in MENTION_SAMPLES) cx.deco.android.features.chat.MarkdownText(text)
                            }
                        }
                        return@Column
                    }
                    if (intent.getBooleanExtra("badges", false)) {
                        // decocms/chat#1401, #1409: a thread's red badge, "@" for a mention, else the number, by level.
                        Text("Gallery · thread badges", Modifier.padding(16.dp), style = MaterialTheme.typography.titleMedium)
                        HorizontalDivider()
                        for ((level, heading) in listOf("activity" to "Atividade / Detalhado", "mentions" to "Só menções")) {
                            Text(heading, Modifier.padding(start = 16.dp, top = 16.dp, bottom = 4.dp), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            for ((title, refs) in BADGE_SAMPLES) {
                                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                                    Text(title, Modifier.weight(1f), fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
                                    cx.deco.android.core.ui.StateBadge.of(refs, refs.size, level)?.let { cx.deco.android.features.room.ThreadBadge(it, title) }
                                }
                            }
                        }
                        return@Column
                    }
                    intent.getStringExtra("delete")?.let { mode ->
                        // navigation.room-delete: the room menu (yours / someone else's) and "Apagar sala"'s confirm.
                        androidx.compose.runtime.CompositionLocalProvider(
                            cx.deco.android.core.LocalAppContainer provides this@GalleryActivity.deco,
                        ) { DeleteRoom(mode) }
                        return@Column
                    }
                    Text("Gallery · home rows", Modifier.padding(16.dp), style = MaterialTheme.typography.titleMedium)
                    HorizontalDivider()
                    HomeRows()
                    Text("Gallery · chat.receipts", Modifier.padding(16.dp), style = MaterialTheme.typography.titleMedium)
                    HorizontalDivider()
                    Receipts()
                }
                }
            }
        }
    }
}

private val MENTION_SAMPLES = listOf(
    "@room o deploy da API nova saiu, podem testar?",
    "Bom dia @sala, a call começa às 10h.",
    "@todos revisem o PR antes do almoço.",
    "@dex olha isso (sua menção); @ana (outra pessoa).",
)

/** A thread's waits (refs): an m wait is a mention. */
private val BADGE_SAMPLES = listOf(
    "Deploy da API nova" to listOf("u1", "u2", "t3"),
    "Pagamentos com Pix" to listOf("m42", "u1"),
    "Onboarding" to listOf("u1"),
    "Relatório semanal" to List(12) { "u$it" },
)

private const val NOW = 1_764_590_400_000L
private const val MIN = 60_000.0

private fun sampleRoom(): RoomState {
    fun m(id: Long, author: String, text: String, ago: Double, kind: String? = null, name: String? = null, reactions: Map<String, List<String>> = emptyMap()) =
        Message(id = id, author = author, ts = NOW - ago * MIN, text = text, kind = kind, agentName = name, reactions = reactions)
    return RoomState().apply(
        RoomEvent.State(
            RoomSnapshot(
                me = "dex@deco.cx",
                members = listOf("dex@deco.cx", "ana@deco.cx", "gui@deco.cx", "rui@deco.cx"),
                names = mapOf("dex@deco.cx" to "Dex", "ana@deco.cx" to "Ana", "gui@deco.cx" to "Gui", "rui@deco.cx" to "Rui"),
                messages = listOf(
                    m(1, "ana@deco.cx", "Bom dia! Subi a nova versão do onboarding.", 50.0),
                    m(2, "dex@deco.cx", "Valeu, vou olhar agora.", 40.0, reactions = mapOf("👍" to listOf("ana@deco.cx", "gui@deco.cx"))),
                    m(3, "dex@deco.cx", "Claude, revisa o PR #42 e me diz o que falta.", 39.0),
                    m(4, "dex@deco.cx", "Revisei: falta o teste do fluxo de convite.", 30.0, kind = "agent", name = "claude-2"),
                    m(5, "gui@deco.cx", "Fechado, eu escrevo o teste.", 5.0),
                ),
                acks = listOf(
                    Ack(3, "dex@deco.cx", "Claude", "done", NOW - 30 * MIN, name = "claude-2"),
                    Ack(5, "dex@deco.cx", "Claude", "doing", NOW - 2 * MIN, name = "claude-3"),
                ),
                receipts = listOf(
                    Receipt("ana@deco.cx", read = 3, delivered = 3, person = true),
                    Receipt("rui@deco.cx", read = 2, delivered = 5, person = true),
                    Receipt("gui@deco.cx", read = 5, delivered = 5, person = true),
                    Receipt("ana@deco.cx", who = "Claude", read = 5, delivered = 5, name = "claude"),
                    Receipt("dex@deco.cx", read = 5, delivered = 5, person = true),
                ),
            ),
        ),
        MAIN_THREAD,
    )
}

@Composable
private fun HomeRows() {
    // Badges: a wait (red, on the face) and "@" on Design; 2 digits on Vendas; 99+ on Suporte (core/ui DecoBadge).
    val me = Me(
        email = "dex@deco.cx",
        name = "Dex",
        waits = listOf(Me.Wait(bookId = "r3", ref = "m12"), Me.Wait(bookId = "r4", ref = "t3")) +
            List(12) { Me.Wait(bookId = "r5", ref = "t$it") },
    )
    val books = listOf(
        Book("r3", "Design", updatedAt = NOW - 2 * MIN, lastHumanId = 13, readId = 12, lastByName = "Rui", lastText = "@Dex olha o protótipo", tint = "pink"),
        Book("r4", "Vendas", updatedAt = NOW - 8 * MIN, lastHumanId = 40, readId = 28, lastByName = "Bia", lastText = "Fechamos o mês", tint = "green"),
        Book("r5", "Suporte", updatedAt = NOW - 20 * MIN, lastHumanId = 400, readId = 1, lastByName = "Caio", lastText = "Fila zerada?", tint = "orange"),
        Book("r1", "Produto", updatedAt = NOW - 3 * MIN, lastHumanId = 9, readId = 5, lastByName = "Ana", lastText = "Subi a nova versão do onboarding", tint = "purple"),
        Book("r2", "Infra", updatedAt = NOW - 90 * MIN, lastAgentId = 4, readId = 3, lastByName = "claude", lastText = "Deploy feito ✅", lastAgent = true),
        Book("d1", "", dm = true, peerName = "Gui", members = "dex@deco.cx,gui@deco.cx", updatedAt = NOW - 26 * 60 * MIN, lastByName = "Gui", lastText = "Fechado, eu escrevo o teste."),
    )
    for (book in books) RoomRow(book, me, setOf("gui@deco.cx"), NOW)
}

/**
 * navigation.room-delete: `menu` = your room's menu (with "Apagar sala"), `member` = a room someone else owns (none),
 * `confirm` / `busy` / `refused` = the confirm, waiting, or refused by a server without the route.
 */
@Composable
private fun DeleteRoom(mode: String) {
    val me = Me(email = "dex@deco.cx", name = "Dex")
    val yours = Book("r1", "Produto", updatedAt = NOW - 3 * MIN, lastHumanId = 9, readId = 5, lastByName = "Ana",
        lastText = "Subi a nova versão do onboarding", tint = "purple", owner = "dex@deco.cx")
    val theirs = Book("r2", "Infra", updatedAt = NOW - 90 * MIN, lastAgentId = 4, readId = 3, lastByName = "claude",
        lastText = "Deploy feito ✅", lastAgent = true, owner = "ana@deco.cx")
    val dm = Book("d1", "", dm = true, peerName = "Gui", members = "dex@deco.cx,gui@deco.cx", updatedAt = NOW - 26 * 60 * MIN,
        lastByName = "Gui", lastText = "Fechado, eu escrevo o teste.")
    Text("Gallery · Apagar sala", Modifier.padding(16.dp), style = MaterialTheme.typography.titleMedium)
    HorizontalDivider()
    for (book in listOf(yours, theirs, dm)) {
        androidx.compose.foundation.layout.Box {
            RoomRow(book, me, emptySet(), NOW)
            cx.deco.android.features.home.RoomMenu(
                book = book,
                me = me,
                expanded = (mode == "menu" && book == yours) || (mode == "member" && book == theirs),
                onDismiss = {}, onMarkRead = {}, onMarkUnread = {}, onEdit = {}, onArchive = {}, onLeave = {},
                you = me.email,
            )
        }
    }
    if (mode in setOf("confirm", "busy", "refused")) {
        cx.deco.android.features.home.DeleteRoomDialog(
            title = yours.title,
            busy = mode == "busy",
            issue = if (mode == "refused") cx.deco.android.features.home.RoomDelete.Issue.Unavailable else null,
            onConfirm = {}, onDismiss = {},
        )
    }
}

@Composable
private fun Receipts() {
    val state = sampleRoom()
    val footers = Footers.of(state, MAIN_THREAD, NOW)
    val actions = RowActions({}, {}, {}, {}, {}, {}, { _, _ -> }, {})
    for (message in state.messages(MAIN_THREAD)) {
        MessageRow(
            state = state, message = message, grouped = false, runs = 1, focused = false,
            selecting = false, selected = false, now = NOW, actions = actions, footer = footers[message.id],
        )
    }
}

/** A room that sends nowhere: the composer's model needs one. */
private class GalleryRoom(state: RoomState) : ChatRoom {
    override val roomId = "gallery"
    override val state = MutableStateFlow(state)
    override val thread = MutableStateFlow(MAIN_THREAD)
    override val loadingOlder = MutableStateFlow(false)
    override val events = MutableSharedFlow<RoomEvent>()
    override fun open(thread: String) = Unit
    override fun loadOlder() = Unit
    override suspend fun send(text: String, thread: String, replyTo: Long?, clientId: String, files: List<String>) = Unit
    override suspend fun command(method: String, params: JsonObject) = Unit
    override suspend fun upload(bytes: ByteArray, name: String, type: String) = Attachment("x", name, type)
}

private fun phoneRoom(): RoomState {
    fun m(id: Long, author: String, text: String, ago: Double, kind: String? = null, name: String? = null, via: String? = null,
          replyTo: Long? = null, reactions: Map<String, List<String>> = emptyMap(), files: List<Message.File> = emptyList(), tag: String? = null) =
        Message(id = id, author = author, ts = NOW - ago * MIN, text = text, kind = kind, agentName = name, via = via,
            replyTo = replyTo, reactions = reactions, files = files, tag = tag)
    return RoomState().apply(
        RoomEvent.State(
            RoomSnapshot(
                me = "dex@deco.cx",
                members = listOf("dex@deco.cx", "ana@deco.cx", "gui@deco.cx", "rui@deco.cx"),
                names = mapOf("dex@deco.cx" to "Dex", "ana@deco.cx" to "Ana", "gui@deco.cx" to "Gui", "rui@deco.cx" to "Rui"),
                messages = listOf(
                    m(1, "ana@deco.cx", "Bom dia! Subi a nova versão do onboarding.", 50.0),
                    m(2, "ana@deco.cx", "Dá uma olhada quando puder", 49.0),
                    m(3, "dex@deco.cx", "Valeu, vou olhar agora.", 40.0, reactions = mapOf("👍" to listOf("ana@deco.cx", "gui@deco.cx", "dex@deco.cx"), "🎉" to listOf("rui@deco.cx"))),
                    m(4, "dex@deco.cx", "Claude, revisa o PR #42 e me diz o que falta.", 39.0),
                    m(5, "dex@deco.cx", "Revisei: falta o teste do fluxo de convite e um caso de erro no link expirado.", 30.0, kind = "agent", name = "claude-2", via = "claude-code"),
                    m(6, "gui@deco.cx", "Fechado, eu escrevo o teste.", 8.0, replyTo = 5),
                    m(7, "rui@deco.cx", "Relatório da semana", 6.0, files = listOf(Message.File("f1", "relatorio-semana.pdf", "application/pdf"))),
                    m(8, "ana@deco.cx", "🎉", 5.0),
                    // The chat's papercuts in one place: a call line, a link and your mention, an audio file.
                    m(9, "gui@deco.cx", "📞 Call de 12 min.", 4.0, tag = "call"),
                    m(10, "rui@deco.cx", "Spec em https://chat.decocms.com/docs e @dex dá uma olhada no `código`", 3.0,
                        reactions = mapOf("👀" to listOf("ana@deco.cx"), "✅" to listOf("gui@deco.cx", "dex@deco.cx"))),
                    m(11, "ana@deco.cx", "Áudio do call", 2.0, files = listOf(Message.File("f2", "nota.m4a", "audio/mp4"))),
                ),
                epics = listOf(
                    Epic(
                        id = "e1", title = "Revisar o PR #42", owner = "dex@deco.cx", fromMsg = 4,
                        tasks = listOf(Epic.Task("t1", done = true), Epic.Task("t2", done = true), Epic.Task("t3"), Epic.Task("t4"), Epic.Task("t5")),
                    ),
                ),
                counts = mapOf("e1" to 3),
                acks = listOf(Ack(8, "ana@deco.cx", "claude-code", "doing", NOW - 1 * MIN, name = "claude")),
                receipts = listOf(
                    Receipt("ana@deco.cx", read = 11, delivered = 11, person = true),
                    Receipt("rui@deco.cx", read = 11, delivered = 11, person = true),
                    Receipt("gui@deco.cx", read = 11, delivered = 11, person = true),
                    Receipt("dex@deco.cx", read = 11, delivered = 11, person = true),
                ),
            ),
        ),
        MAIN_THREAD,
    )
}

/** The room's chat on a phone, drawn like ChatPane's list (oldest first here, not reversed) over the composer. */
@Composable
private fun PhoneRoom() {
    val state = remember { phoneRoom() }
    val model = remember { ChatModel(GalleryRoom(state)) }
    val ui by model.ui.collectAsState()
    val footers = remember { Footers.of(state, MAIN_THREAD, NOW) }
    val actions = RowActions({}, {}, {}, {}, {}, {}, { _, _ -> }, {})
    val items = remember { Timeline.build(state.messages(MAIN_THREAD), state.me) }
    var above: TimelineItem.Line? = null
    for (item in items) {
        val hung = above?.let { hangBelow(it.message, footers[it.message.id]) } ?: 0.dp
        when (item) {
            is TimelineItem.Day -> DaySeparator(item.ts, NOW, hung)
            is TimelineItem.Line -> MessageRow(
                state = state, message = item.message, grouped = item.grouped, runs = item.runs, focused = false,
                selecting = false, selected = false, now = NOW, actions = actions, footer = footers[item.message.id],
                above = hung,
            )
        }
        above = item as? TimelineItem.Line
    }
    val working = remember { Footers.working(state, MAIN_THREAD, NOW) }
    WorkingCard(working, listOf("claude de Ana"))
    Composer(
        model, ui, state, MAIN_THREAD, remember { FocusRequester() },
        slots = ComposerSlots(
            leading = { AttachButton(onPhotos = {}, onFiles = {}, onPoll = {}) },
            trailing = {
                RoundControl(onClick = {}, label = "emoji") {
                    Icon(painterResource(R.drawable.ic_chat_emoji), null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            },
            dictate = {
                RoundControl(onClick = {}, label = "mic") {
                    Icon(painterResource(R.drawable.ic_chat_mic), null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            },
        ),
    )
}
