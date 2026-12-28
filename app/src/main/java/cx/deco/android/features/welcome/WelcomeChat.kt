package cx.deco.android.features.welcome

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import cx.deco.android.designsystem.Button
import cx.deco.android.designsystem.CircularProgressIndicator
import cx.deco.android.designsystem.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import cx.deco.android.designsystem.OutlinedButton
import cx.deco.android.designsystem.OutlinedTextField
import androidx.compose.material3.Text
import cx.deco.android.designsystem.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import cx.deco.android.R
import cx.deco.android.core.LocalAppContainer
import cx.deco.android.core.chat.CompanyRooms
import cx.deco.android.core.ui.AgentFace
import cx.deco.android.core.ui.Avatar
import cx.deco.android.core.ui.AvatarSize
import cx.deco.android.core.ui.ChatMark
import cx.deco.android.core.ui.LocalChatOrigin
import cx.deco.android.core.ui.RoomIcon
import cx.deco.android.designsystem.DecoColors
import cx.deco.android.designsystem.rememberReducedMotion
import cx.deco.android.features.home.HomeModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Test tags of the welcome (web `data-welcome-*`). */
object WelcomeTags {
    const val ROOT = "welcome"
    fun line(i: Int) = "welcome.line.$i"
    fun agent(kind: String) = "welcome.agent.$kind"
    const val SKIP = "welcome.skip"
    /** "Conectar depois" under the waiting card (web data-welcome-later). */
    const val LATER = "welcome.later"
    const val PROMPT = "welcome.prompt"
    const val COPY = "welcome.copy"
    const val STEP = "welcome.step"
    const val CONNECT = "welcome.connect"
    fun room(id: String) = "welcome.room.$id"
    fun org(id: String) = "welcome.org.$id"
    const val ORG_SEARCH = "welcome.orgSearch"
    const val CREATE_FIELD = "welcome.create"
    const val CREATE = "welcome.createButton"
    const val SUGGESTED = "welcome.suggested"
    fun pick(id: String) = "welcome.pick.$id"
}

/**
 * onboarding.welcome-chat (decocms/chat web/features/welcome/WelcomeChat.svelte): the first run of a new person is a
 * conversation with @chat. Its lines come one after another as typed ([WelcomeModel.lineDelay]); its cards are where
 * there is something to do: which AI you use, the prompt to copy and the wait for your agent ("Conectar" with one tap
 * on a computer of yours that has it), your rooms, the company's open rooms ("Entrar"), how the chat works, and making
 * or picking the room it ends in, where your agent is called with your request ([WelcomeSession.land]).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WelcomeChat(model: HomeModel, modifier: Modifier = Modifier, opened: (String) -> Unit) {
    val container = LocalAppContainer.current
    val api = container.api
    val context = LocalContext.current
    val me = model.me.collectAsStateWithLifecycle().value.me ?: return
    val lang = stringResource(R.string.agents_stage_lang)
    val origin = LocalChatOrigin.current?.toString()?.trimEnd('/') ?: "https://decocms.com/chat"
    val session = remember(me.email) {
        WelcomeSession(me.email, PrefsWelcomeStore(context), ApiWelcomeServer(api), model.viewModelScope)
    }
    DisposableEffect(session) {
        val job = session.watch()
        onDispose { job.cancel() }
    }
    val view by session.state.collectAsStateWithLifecycle()
    val progress = view.progress
    val live = view.live
    fun say(key: String, vars: Map<String, Any> = emptyMap()) = WelcomeCopy.text(lang, key, vars)
    val first = (me.name?.takeIf { it.isNotBlank() } ?: me.email).split(Regex("\\s+")).firstOrNull().orEmpty()
    val client = progress.pick?.let { WelcomeModel.AI_NAME[it] }.orEmpty()
    val tool = progress.pick?.let { WelcomeModel.AGENT_NAME[it] }.orEmpty()
    val scope = rememberCoroutineScope()

    // The rooms open to your company that you did not join.
    var open by remember { mutableStateOf<List<CompanyRooms.Room>?>(null) }
    var joined by remember { mutableStateOf(setOf<String>()) }
    var joining by remember { mutableStateOf<String?>(null) }
    var query by remember { mutableStateOf("") }
    LaunchedEffect(Unit) { open = runCatching { api.companyRooms().rooms }.getOrDefault(emptyList()) }

    val cards = WelcomeModel.roomCards(me.books)
    val facts = WelcomeModel.Facts(
        rooms = cards.count { it.id !in joined && it.id != progress.created?.id && it.id != progress.landed?.id },
        org = open?.size,
    )
    val lines = WelcomeModel.script(progress, live, say("skip"), facts)
    // The guide's lines come one after another, as typed; a conversation you come back to shows at once.
    var shown by remember { mutableIntStateOf(if (progress.pick != null || progress.skipped) Int.MAX_VALUE else 1) }
    val reduced = rememberReducedMotion()
    fun lineText(item: WelcomeModel.Line?): String = when (item) {
        is WelcomeModel.Line.Guide -> say(item.key, mapOf("name" to first, "client" to client, "agent" to (live.online ?: progress.pick ?: "")))
        is WelcomeModel.Line.You -> item.text
        WelcomeModel.Line.Machine -> live.machine?.let { say("found", mapOf("client" to tool, "machine" to it.name)) }.orEmpty()
        else -> ""
    }
    LaunchedEffect(shown, lines.size) {
        if (shown >= lines.size) {
            shown = minOf(shown, lines.size)
            return@LaunchedEffect
        }
        val next = lines[shown]
        delay(WelcomeModel.lineDelay(next, lineText(lines.getOrNull(shown - 1)), reduced))
        shown += 1
    }
    val visible = lines.take(shown)

    // The last step: the room you made or picked; your agent is called there with your request.
    var going by remember { mutableStateOf<String?>(null) }
    fun land(id: String, title: String, made: Boolean = false, about: String = "") {
        if (going != null || progress.landed != null) return
        going = id
        session.land(
            WelcomeModel.RoomRef(id, title), made, about,
            kickoff = if (live.online != null) { agent -> say(if (made) "kickoffMade" else "kickoffPicked", mapOf("agent" to agent, "idea" to about)) } else null,
        )
    }
    // After the guide's last line: 600 ms to read it, then the room.
    LaunchedEffect(progress.landed, shown, lines.size) {
        val room = progress.landed ?: return@LaunchedEffect
        if (shown < lines.size) return@LaunchedEffect
        delay(if (reduced) 0 else 850)
        WelcomeLanding.update(room.id) { it.copy(at = System.currentTimeMillis()) }
        model.finishOnboarding()
        opened(room.id)
    }

    val prompt = WelcomePrompt.of(progress.pick ?: "claude", lang, origin, me.name.orEmpty(), me.email)
    var copied by remember { mutableStateOf("idle") }
    var helpOpen by remember { mutableStateOf(false) }
    var idea by remember { mutableStateOf("") }
    var making by remember { mutableStateOf("idle") }

    val list = rememberLazyListState()
    LaunchedEffect(visible.size) { if (visible.isNotEmpty()) list.animateScrollToItem(visible.size - 1) }

    LazyColumn(
        modifier.fillMaxSize().imePadding().testTag(WelcomeTags.ROOT),
        state = list,
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        itemsIndexed(visible) { i, item ->
            val previous = visible.getOrNull(i - 1)
            val speaker = if (item is WelcomeModel.Line.You) "you" else "guide"
            val prevSpeaker = previous?.let { if (it is WelcomeModel.Line.You) "you" else "guide" }
            val head = speaker != prevSpeaker
            Row(Modifier.fillMaxWidth().testTag(WelcomeTags.line(i)), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.width(AvatarSize.message)) {
                    if (head) {
                        if (speaker == "you") Avatar(me.email, me.name ?: me.email, size = AvatarSize.message, photoVersion = me.avatar)
                        else ChatMark(AvatarSize.message)
                    }
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (head) {
                        Text(
                            if (speaker == "you") me.name ?: me.email else say("guide"),
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Medium),
                        )
                    }
                    when (item) {
                        is WelcomeModel.Line.Guide, is WelcomeModel.Line.You -> Text(lineText(item), style = MaterialTheme.typography.bodyLarge)
                        WelcomeModel.Line.Machine -> if (live.machine != null && progress.pick != null) {
                            Card {
                                Text(lineText(item), style = MaterialTheme.typography.bodyMedium)
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    AgentFace(me.email, tool, progress.pick, size = 32.dp)
                                    Text(live.machine.name, Modifier.weight(1f), style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Button(
                                        onClick = { scope.launch { session.connect() } },
                                        enabled = view.connecting != "busy",
                                        modifier = Modifier.testTag(WelcomeTags.CONNECT),
                                    ) { Text(say(if (view.connecting == "busy") "connecting" else "connect")) }
                                }
                                if (view.connecting == "failed") Text(say("connectFailed"), color = DecoColors.destructive, style = MaterialTheme.typography.bodySmall)
                            }
                            if (live.online == null && !progress.skipped) LaterButton(lang, session::skip)
                        }
                        WelcomeModel.Line.Connect -> ConnectCard(lang, progress.pick, progress.skipped, live.online != null, session::pick, session::skip)
                        WelcomeModel.Line.Prompt -> {
                            PromptCard(lang, prompt, copied, { copied = it }, progress.pick ?: "claude", me.email, client, live, helpOpen, origin) { helpOpen = !helpOpen }
                            if (live.online == null && !progress.skipped) LaterButton(lang, session::skip)
                        }
                        WelcomeModel.Line.Rooms -> Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            cards.forEach { room ->
                                Row(
                                    Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surface)
                                        .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(12.dp))
                                        .clickable(enabled = going == null) { land(room.id, room.title) }
                                        .padding(10.dp).testTag(WelcomeTags.room(room.id)),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    RoomIcon(room, size = 24.dp)
                                    Column(Modifier.weight(1f)) {
                                        Text(room.title, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(
                                            room.lastText?.let { t -> listOfNotNull(room.lastByName?.takeIf { it.isNotBlank() }, t).joinToString(": ") } ?: say("peekNone"),
                                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    Icon(painterResource(R.drawable.ic_arrow_forward), null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                        WelcomeModel.Line.Org -> Card {
                            val rooms = open.orEmpty()
                            if (rooms.size > WelcomeModel.ORG_SEARCH_AT) {
                                OutlinedTextField(
                                    query, { query = it }, singleLine = true,
                                    placeholder = { Text(say("orgSearch")) },
                                    modifier = Modifier.fillMaxWidth().testTag(WelcomeTags.ORG_SEARCH),
                                )
                            }
                            val shownRooms = WelcomeModel.filterRooms(rooms, query) { it.title }
                            Column(Modifier.heightIn(max = 280.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                shownRooms.forEach { room ->
                                    val inside = room.id in joined
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.testTag(WelcomeTags.org(room.id))) {
                                        RoomIcon(room.id, room.title, room.icon, null, size = 24.dp)
                                        Column(Modifier.weight(1f)) {
                                            Text(room.title, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            Text(
                                                if (room.people == 1) say("person") else say("people", mapOf("count" to room.people)),
                                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                        val label = say(if (inside) "open" else "join")
                                        val onClick = {
                                            if (inside) land(room.id, room.title) else scope.launch {
                                                joining = room.id
                                                if (runCatching { api.join(room.id) }.isSuccess) {
                                                    joined = joined + room.id
                                                    runCatching { container.me.load() }
                                                }
                                                joining = null
                                            }
                                            Unit
                                        }
                                        if (inside) Button(onClick = onClick, enabled = joining != room.id) { Text(label) }
                                        else OutlinedButton(onClick = onClick, enabled = joining != room.id) { Text(label) }
                                    }
                                }
                                if (shownRooms.isEmpty()) Text(say("orgEmpty"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        WelcomeModel.Line.How -> Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf(
                                R.drawable.ic_chat_thread to "howThreads",
                                R.drawable.ic_room_doc to "howDoc",
                                R.drawable.ic_at to "howMention",
                            ).forEach { (icon, key) ->
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Icon(painterResource(icon), null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Text(say(key), style = MaterialTheme.typography.bodyMedium)
                                }
                            }
                        }
                        WelcomeModel.Line.Create -> if (progress.created == null && progress.landed == null) {
                            val suggested = WelcomeModel.suggestTitle(idea)
                            fun make() {
                                val text = idea.trim()
                                if (text.isEmpty() || making == "busy") return
                                making = "busy"
                                scope.launch {
                                    val id = model.startRoom(text)
                                    if (id == null) {
                                        making = "failed"
                                    } else {
                                        val room = WelcomeModel.RoomRef(id, WelcomeModel.suggestTitle(text).ifEmpty { text })
                                        session.created(room)
                                        making = "idle"
                                        land(room.id, room.title, made = true, about = text)
                                    }
                                }
                            }
                            Card {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    RoomIcon("", suggested.ifEmpty { "·" }, null, null, size = 24.dp)
                                    Column(Modifier.weight(1f)) {
                                        OutlinedTextField(
                                            idea, { idea = it }, singleLine = true,
                                            placeholder = { Text(say("createPlaceholder")) },
                                            modifier = Modifier.fillMaxWidth().testTag(WelcomeTags.CREATE_FIELD),
                                        )
                                        if (suggested.isNotEmpty()) {
                                            Text(say("createName", mapOf("title" to suggested)), style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.testTag(WelcomeTags.SUGGESTED))
                                        }
                                    }
                                    Button(onClick = ::make, enabled = idea.isNotBlank() && making != "busy", modifier = Modifier.testTag(WelcomeTags.CREATE)) {
                                        Text(say(if (making == "busy") "creating" else "create"))
                                    }
                                }
                                if (making == "failed") Text(say("failed"), color = DecoColors.destructive, style = MaterialTheme.typography.bodySmall)
                                // Or one of your rooms, one tap: the welcome ends there the same way.
                                val picks = cards.map { it.id to it.title } +
                                    open.orEmpty().filter { it.id in joined && cards.none { c -> c.id == it.id } }.map { it.id to it.title }
                                if (picks.isNotEmpty()) {
                                    Text(say("pickOne"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        picks.forEach { (id, title) ->
                                            OutlinedButton(
                                                onClick = { land(id, title) },
                                                enabled = going == null && making != "busy",
                                                modifier = Modifier.testTag(WelcomeTags.pick(id)),
                                            ) {
                                                RoomIcon(id, title, null, null, size = 16.dp)
                                                Spacer(Modifier.width(6.dp))
                                                Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun Card(content: @Composable () -> Unit) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surface)
            .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(16.dp)).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) { content() }
}

/** The prompt to copy and the wait for your agent (web WelcomeChat `prompt` line: PromptLine and `waitingView`). */
@Composable
internal fun PromptCard(
    lang: String, prompt: String, copied: String, onCopied: (String) -> Unit, pick: String, email: String, client: String,
    live: WelcomeModel.Live, helpOpen: Boolean, origin: String, onHelp: () -> Unit,
) {
    val context = LocalContext.current
    fun say(key: String) = WelcomeCopy.text(lang, key)
    Card {
        // Once your agent is online the prompt is done with: the card keeps only who is online.
        if (live.online == null) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SelectionContainer(Modifier.weight(1f)) {
                    Text(
                        prompt,
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = if (copied == "failed") Int.MAX_VALUE else 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.surfaceVariant)
                            .padding(8.dp).then(if (copied == "failed") Modifier.heightIn(max = 160.dp).verticalScroll(rememberScrollState()) else Modifier)
                            .testTag(WelcomeTags.PROMPT),
                    )
                }
                if (copied != "failed") {
                    Button(onClick = {
                        onCopied(
                            runCatching {
                                (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("prompt", prompt))
                                "done"
                            }.getOrDefault("failed"),
                        )
                    }, modifier = Modifier.testTag(WelcomeTags.COPY)) {
                        if (copied == "done") Icon(painterResource(R.drawable.ic_check), null, Modifier.size(14.dp).padding(end = 2.dp))
                        Text(say(if (copied == "done") "copied" else "copyPrompt"))
                    }
                }
            }
            if (copied == "failed") Text(say("copyFailed"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        WaitingView(lang, pick, email, client, live, copied == "done", helpOpen, origin, onHelp)
    }
}

/**
 * "Conectar depois" (web WelcomeChat `later`, Pamela in deco.chat thread 84a670d1): the DS secondary button, its own
 * width, under the waiting card from the first second; the onboarding goes on and the AI you picked stays picked.
 * Its words wrap, never cut.
 */
@Composable
internal fun LaterButton(lang: String, onClick: () -> Unit) {
    FilledTonalButton(onClick = onClick, modifier = Modifier.padding(top = 6.dp).testTag(WelcomeTags.LATER)) {
        Text(WelcomeCopy.text(lang, "skip"))
    }
}

/** web ConnectCard.svelte: Claude or ChatGPT (each opens its agent), and "Conectar depois" under them. */
@Composable
internal fun ConnectCard(lang: String, picked: String?, skipped: Boolean, online: Boolean, onPick: (String) -> Unit, onSkip: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        WelcomeModel.AGENTS.forEach { agent ->
            val chosen = picked == agent
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                    .background(if (picked != null && !chosen) MaterialTheme.colorScheme.surfaceVariant else MaterialTheme.colorScheme.surface)
                    .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(12.dp))
                    .clickable(enabled = !online) { onPick(agent) }
                    .padding(horizontal = 14.dp, vertical = 12.dp)
                    .testTag(WelcomeTags.agent(agent)),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(Modifier.alpha(if (picked != null && !chosen) 0.6f else 1f)) { AgentFace("", WelcomeModel.AI_NAME[agent].orEmpty(), agent, size = 36.dp) }
                Column(Modifier.weight(1f)) {
                    Text(WelcomeModel.AI_NAME[agent].orEmpty(), style = MaterialTheme.typography.titleSmall)
                    Text(WelcomeCopy.text(lang, if (agent == "claude") "viaClaude" else "viaCodex"), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Icon(painterResource(if (chosen) R.drawable.ic_check else R.drawable.ic_arrow_forward), null, Modifier.size(18.dp))
            }
        }
        // "Conectar depois" (Pamela, thread 84a670d1): a secondary button of its own width under the two AIs, weaker than
        // them; once you picked one it moves under the waiting card ([LaterButton]).
        if (picked == null && !online) {
            FilledTonalButton(
                onClick = onSkip,
                modifier = Modifier.padding(top = 4.dp).testTag(WelcomeTags.SKIP).semantics { selected = skipped },
            ) { Text(WelcomeCopy.text(lang, "skip")) }
        }
    }
}

/** The wait for your agent (web WelcomeChat `waitingView`, the "mix"): its face and, under it, the step you are on. */
@Composable
internal fun WaitingView(lang: String, pick: String, email: String, client: String, live: WelcomeModel.Live, copied: Boolean, helpOpen: Boolean, origin: String, onHelp: () -> Unit) {
    val step = WelcomeModel.waitingStep(copied, live)
    fun say(key: String) = WelcomeCopy.text(lang, key, mapOf("client" to client))
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(Modifier.alpha(if (step == "online") 1f else 0.5f)) {
            AgentFace(email, client, pick, size = 32.dp)
            Box(
                Modifier.align(Alignment.BottomEnd).size(10.dp).clip(CircleShape)
                    .background(if (step == "online") DecoColors.success else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)),
            )
        }
        Column(Modifier.weight(1f)) {
            Text(live.online?.let { "@$it" } ?: client, style = MaterialTheme.typography.labelLarge)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.testTag(WelcomeTags.STEP)) {
                if (step == "paste" || step == "connecting") CircularProgressIndicator(Modifier.size(12.dp), strokeWidth = 1.5.dp)
                Text(
                    say(when (step) { "online" -> "agentOnline"; "connecting" -> "mixConnecting"; "paste" -> "mixPaste"; else -> "mixCopy" }),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (step == "online") DecoColors.success else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (step != "online" && live.late) TextButton(onClick = onHelp) { Text(say("notShown")) }
    }
    if (helpOpen && live.online == null) {
        val context = LocalContext.current
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("helpFolder", "helpLogin", "help", "helpDesktop").forEach { key ->
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(painterResource(R.drawable.ic_arrow_forward), null, Modifier.size(14.dp).padding(top = 2.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(say(key), style = MaterialTheme.typography.bodySmall)
                }
            }
            OutlinedButton(onClick = {
                runCatching {
                    context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("$origin/download"))
                        .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
                }
            }) { Text(say("getApp")) }
        }
    }
}
