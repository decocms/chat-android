package cx.deco.android.features.home

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import cx.deco.android.designsystem.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import cx.deco.android.designsystem.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import cx.deco.android.R
import cx.deco.android.core.A11y
import cx.deco.android.core.chat.ChatApi
import cx.deco.android.core.chat.InboxAgents
import cx.deco.android.core.chat.RoomAgentsReads
import cx.deco.android.core.LocalAppContainer
import kotlinx.coroutines.flow.Flow
import cx.deco.android.core.ui.Spacing
import cx.deco.android.core.ui.glyph
import cx.deco.android.designsystem.AgentColors
import cx.deco.android.designsystem.AgentKind
import cx.deco.android.designsystem.DecoColors
import cx.deco.android.features.agents.Agents
import cx.deco.android.features.room.PaneSlot
import cx.deco.android.features.room.RoomPane
import cx.deco.android.features.room.RoomPaneScope
import java.text.SimpleDateFormat
import java.util.Date
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * "Seus agents" of your Inbox (web SmartAgents.svelte), in the bar where other rooms have Pessoas: the Inbox is a
 * room of one, so it has no Pessoas/Equipe ([cx.deco.android.features.room.RoomPanes.available]). Two tabs: Agents,
 * your agents here with each one's logo and its switch, and "Ligar como @nome" for an agent of a computer of yours that
 * never joined; Uso e ritmo, each plan's week with the mark of what the same pace would have used by now. The pace is a
 * quiet line; only "acaba" is red. iOS: `InboxAgentsSheet` in `SmartInbox.swift`.
 */
object InboxAgentsPane : RoomPane("inboxAgents", R.string.inbox_agents_title, R.drawable.ic_room_sparkles, PaneSlot.Bar) {
    @Composable
    override fun Content(room: RoomPaneScope, modifier: Modifier) {
        val changes = LocalAppContainer.current.me.agentsChanged
        val model = viewModel(key = "inboxAgents/${room.roomId}") { InboxAgentsModel(room.api, room.roomId, changes) }
        LaunchedEffect(model) { model.load() }
        InboxAgentsView(model, modifier)
    }
}

class InboxAgentsModel(private val api: ChatApi, private val roomId: String, changes: Flow<String>? = null) : ViewModel() {
    data class State(
        val data: InboxAgents? = null,
        /** "Não deu para <ação>." (a string resource); never the raw reason, which goes to the log. */
        @param:androidx.annotation.StringRes val error: Int? = null,
        /** The agent being switched or the "Ligar" option being added. */
        val busy: String? = null,
        val ligarFailed: Boolean = false,
    )

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    init {
        // /ws-me's `agents` notice for this room (debounced like web personal-channel.ts), not presence changes.
        if (changes != null) viewModelScope.launch { RoomAgentsReads.notices(changes, roomId).collect { refresh() } }
    }

    fun load() {
        viewModelScope.launch { refresh() }
    }

    private suspend fun refresh() {
        try {
            val data = api.inboxAgents(roomId)
            _state.update { it.copy(data = data, error = null) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            cx.deco.android.features.chat.Warnings.log("inbox agents", e)
            _state.update { it.copy(error = R.string.agents_read_failed) }
        }
    }

    /** The agent's switch in this room (`/delivery` with `agent`): at once on screen, the server's answer with the reload. */
    fun setOn(agent: InboxAgents.Agent, on: Boolean) {
        if (_state.value.busy != null) return
        _state.update { s ->
            s.copy(busy = agent.id, data = s.data?.copy(mine = s.data.mine.map { if (it.id == agent.id) it.copy(on = on) else it }))
        }
        viewModelScope.launch {
            try {
                api.setDelivery(roomId, on, agent = agent.id)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                cx.deco.android.features.chat.Warnings.log("inbox agents", e)
                _state.update { it.copy(error = if (on) R.string.agents_turn_on_failed else R.string.agents_turn_off_failed) }
            } finally {
                refresh()
                _state.update { it.copy(busy = null) }
            }
        }
    }

    /** "Ligar como @nome": the computer's agent joins this room by that name (web addAgent). */
    fun add(option: Ligar) {
        if (_state.value.busy != null) return
        _state.update { it.copy(busy = option.id, ligarFailed = false) }
        viewModelScope.launch {
            try {
                api.addRoomAgent(roomId, option.machine.id, option.kind, option.name)
                refresh()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(ligarFailed = true) }
            } finally {
                _state.update { it.copy(busy = null) }
            }
        }
    }
}

enum class InboxAgentsTab(val label: Int) { Agents(R.string.inbox_agents_tab_agents), Usage(R.string.inbox_agents_tab_usage) }

@Composable
fun InboxAgentsView(model: InboxAgentsModel, modifier: Modifier = Modifier, start: InboxAgentsTab = InboxAgentsTab.Agents) {
    val state by model.state.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableStateOf(start) }
    Column(modifier.fillMaxSize()) {
        SingleChoiceSegmentedButtonRow(
            Modifier.fillMaxWidth().padding(horizontal = Spacing.screen, vertical = Spacing.md).testTag(A11y.InboxAgents.TABS),
        ) {
            InboxAgentsTab.entries.forEachIndexed { i, t ->
                SegmentedButton(
                    selected = tab == t,
                    onClick = { tab = t },
                    shape = SegmentedButtonDefaults.itemShape(i, InboxAgentsTab.entries.size),
                    icon = {},
                    modifier = Modifier.testTag(A11y.InboxAgents.tab(t.name.lowercase())),
                ) { Text(stringResource(t.label), maxLines = 1) }
            }
        }
        val data = state.data
        if (data == null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                val error = state.error
                if (error != null) ErrorLine(stringResource(error)) else CircularProgressIndicator()
            }
            return@Column
        }
        LazyColumn(Modifier.fillMaxSize().testTag(A11y.InboxAgents.LIST)) {
            when (tab) {
                InboxAgentsTab.Agents -> agents(data, state, model)
                InboxAgentsTab.Usage -> usage(data)
            }
            state.error?.let { item(key = "error") { ErrorLine(stringResource(it)) } }
        }
    }
}

@Composable
private fun ErrorLine(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = DecoColors.destructive,
        modifier = Modifier.padding(horizontal = Spacing.screen, vertical = Spacing.md),
    )
}

private fun LazyListScope.section(key: String, text: Int) {
    item(key = "header/$key") {
        Text(
            stringResource(text),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = Spacing.screen, end = Spacing.screen, top = Spacing.lg, bottom = Spacing.xs),
        )
    }
}

private fun LazyListScope.note(key: String, text: Int) {
    item(key = "note/$key") {
        Text(
            stringResource(text),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = Spacing.screen, vertical = Spacing.xs),
        )
    }
}

private fun LazyListScope.agents(data: InboxAgents, state: InboxAgentsModel.State, model: InboxAgentsModel) {
    section("agents", R.string.inbox_agents_tab_agents)
    items(data.mine, key = { "agent/" + it.id }) { agent ->
        Row(
            Modifier.fillMaxWidth().padding(horizontal = Spacing.screen, vertical = Spacing.sm).testTag(A11y.InboxAgents.agent(agent.id)),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AgentTile(agent.kind, 36.dp)
            Column(Modifier.weight(1f).padding(horizontal = Spacing.lg)) {
                Text("@${agent.name}", fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    subtitle(agent),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            val label = stringResource(R.string.inbox_agents_switch, "@${agent.name}")
            Switch(
                checked = agent.on,
                onCheckedChange = { model.setOn(agent, it) },
                enabled = state.busy == null,
                modifier = Modifier.testTag(A11y.InboxAgents.toggle(agent.id)).semantics { contentDescription = label },
            )
        }
    }
    if (data.mine.isEmpty()) note("none", R.string.inbox_agents_none)
    note("plan", R.string.inbox_agents_plan_hint)
    item(key = "divider") { HorizontalDivider(Modifier.padding(top = Spacing.md)) }
    section("ligar", R.string.inbox_agents_ligar_header)
    val ligar = SmartInbox.ligar(data)
    items(ligar, key = { "ligar/" + it.id }) { option ->
        Row(
            Modifier.fillMaxWidth()
                .clickable(enabled = state.busy == null) { model.add(option) }
                .padding(horizontal = Spacing.screen, vertical = Spacing.sm)
                .testTag(A11y.InboxAgents.ligar(option.name)),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AgentTile(option.kind, 36.dp)
            Column(Modifier.weight(1f).padding(horizontal = Spacing.lg)) {
                Text(stringResource(R.string.inbox_agents_ligar, option.name), fontWeight = FontWeight.Medium)
                Text(
                    "${Agents.kindName(option.kind)} · ${option.machine.name}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (state.busy == option.id) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
        }
    }
    if (ligar.isEmpty()) note("ligarNone", R.string.inbox_agents_ligar_none) else note("ligarHint", R.string.inbox_agents_ligar_footer)
    if (state.ligarFailed) item(key = "ligarFailed") { ErrorLine(stringResource(R.string.inbox_agents_ligar_failed)) }
}

@Composable
private fun subtitle(agent: InboxAgents.Agent): String {
    val client = Agents.kindName(agent.kind)
    val place = agent.machineName?.takeIf { it.isNotBlank() }?.let { "$client · $it" } ?: client
    val state = stringResource(
        when {
            !agent.on -> R.string.inbox_agents_state_off
            agent.working -> R.string.inbox_agents_state_busy
            agent.listening || agent.online -> R.string.inbox_agents_state_free
            else -> R.string.inbox_agents_state_offline
        },
    )
    return "$place · $state"
}

private fun LazyListScope.usage(data: InboxAgents) {
    section("usage", R.string.inbox_usage_title)
    val lines = SmartInbox.usageLines(data)
    items(lines, key = { "usage/" + it.id }) { UsageRow(it) }
    if (lines.isEmpty()) note("usageNone", R.string.inbox_usage_none)
}

/**
 * One account's week: its logo, client and @name, "N% da semana", the bar with the mark of what the same pace would
 * have used by now, and the pace in a quiet line (red only when the week runs out first).
 */
@Composable
private fun UsageRow(line: UsageLine) {
    val locale = LocalConfiguration.current.locales[0]
    Column(
        Modifier.fillMaxWidth().padding(horizontal = Spacing.screen, vertical = Spacing.md).testTag(A11y.InboxAgents.usage(line.id)),
        verticalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            AgentTile(line.kind, 24.dp)
            Text(
                Agents.kindName(line.kind),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.padding(start = Spacing.md),
            )
            Text(
                "@${line.name}",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).padding(start = Spacing.sm),
            )
            val pace = line.pace
            if (pace != null) {
                Text(stringResource(R.string.inbox_usage_week, pace.week.roundToInt()), style = MaterialTheme.typography.bodyMedium)
            } else {
                Text(stringResource(R.string.inbox_usage_no_data), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        val pace = line.pace ?: return@Column
        PaceMeter(pace.week, pace.expected)
        val facts = listOfNotNull(
            pace.expected?.let { stringResource(R.string.inbox_usage_expected, it) },
            pace.resetsAtMs?.let { stringResource(R.string.inbox_usage_renews, SimpleDateFormat("EEEE HH:mm", locale).format(Date(it))) },
        )
        if (facts.isNotEmpty()) {
            Text(facts.joinToString(" "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        val tight = pace.tone == UsagePace.Tone.Tight
        Text(
            when (pace.tone) {
                UsagePace.Tone.Early -> stringResource(R.string.inbox_usage_early)
                UsagePace.Tone.Tight -> stringResource(R.string.inbox_usage_out, SimpleDateFormat("EEEE", locale).format(Date(pace.outAtMs ?: 0)))
                UsagePace.Tone.Ok -> stringResource(R.string.inbox_usage_left, pace.left ?: 0)
            },
            style = MaterialTheme.typography.bodySmall,
            fontWeight = if (tight) FontWeight.Medium else FontWeight.Normal,
            color = if (tight) DecoColors.destructive else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.testTag(A11y.InboxAgents.pace(line.id)),
        )
        pace.fiveHour?.let {
            Text(stringResource(R.string.inbox_usage_five, it.roundToInt()), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** The week's bar (web PaceMeter.svelte): a grey track, a dark fill, and the "esperado hoje" mark taller than the track. */
@Composable
fun PaceMeter(value: Double, expected: Int?, modifier: Modifier = Modifier) {
    val fill = MaterialTheme.colorScheme.onSurface
    androidx.compose.foundation.layout.BoxWithConstraints(modifier.fillMaxWidth().height(12.dp), contentAlignment = Alignment.CenterStart) {
        val width = maxWidth
        Box(Modifier.fillMaxWidth().height(6.dp).clip(CircleShape).background(fill.copy(alpha = 0.1f)))
        Box(Modifier.width(width * (value.coerceIn(0.0, 100.0) / 100).toFloat()).height(6.dp).clip(CircleShape).background(fill))
        if (expected != null) {
            val x: Dp = (width * (expected.coerceIn(0, 100) / 100f) - 1.dp).coerceAtLeast(0.dp)
            Box(Modifier.offset(x = x).width(2.dp).fillMaxHeight().clip(RoundedCornerShape(1.dp)).background(DecoColors.warning))
        }
    }
}

/** An agent's logo (iOS AgentTile): the tile in the colour of its client with ✻, as over its messages. */
@Composable
fun AgentTile(kind: String, size: Dp) {
    val agent = AgentKind.of(kind)
    val dark = MaterialTheme.colorScheme.background.let { 0.2126f * it.red + 0.7152f * it.green + 0.0722f * it.blue } < 0.5f
    Box(
        Modifier.size(size).clip(RoundedCornerShape(size * 0.3f)).background(AgentColors.tile(agent, dark)),
        contentAlignment = Alignment.Center,
    ) {
        Text("✻", color = AgentColors.onTile(agent, dark), fontWeight = FontWeight.Bold, style = glyph((size.value * 0.5f).sp))
    }
}
