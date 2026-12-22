package cx.deco.android.features.chat

import androidx.compose.ui.unit.sp

import androidx.compose.ui.semantics.contentDescription

import androidx.compose.ui.semantics.semantics

import androidx.compose.foundation.shape.CircleShape

import androidx.compose.ui.res.pluralStringResource

import cx.deco.android.core.ui.Radius
import cx.deco.android.core.ui.FailureLine
import cx.deco.android.core.ui.SendingLine
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cx.deco.android.core.ui.IconSize
import android.annotation.SuppressLint
import android.webkit.WebView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import cx.deco.android.designsystem.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import cx.deco.android.designsystem.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import cx.deco.android.R
import cx.deco.android.core.A11y
import cx.deco.android.core.LocalAppContainer
import cx.deco.android.core.chat.ChatJson
import cx.deco.android.core.chat.Message
import cx.deco.android.core.chat.Poll
import cx.deco.android.core.chat.RoomState
import cx.deco.android.core.ui.RelativeTime
import coil3.compose.AsyncImage
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import cx.deco.android.designsystem.DecoColors

/** The chat's model, for the interactive pieces deep in a row. */
val LocalChatModel = staticCompositionLocalOf<ChatModel?> { null }

/** The chart's series colours: the avatar palette (link, purple, success, warning, destructive, teal, pink). */
private val chartPalette = DecoColors.avatarPalette

/** Above a message's text: its poll and its card (and how the answer to its buttons goes). */
@Composable
fun InteractiveTop(message: Message, state: RoomState) {
    message.poll?.let { id -> state.polls[id]?.let { PollView(it, state) } }
    if (message.card != null) {
        CardView(message, state)
        if (Choices.of(message) == null) AnswerStatus(message)
    }
}

/** Below a message's text: the agent's options (and how the answer goes). */
@Composable
fun InteractiveBottom(message: Message, state: RoomState) {
    Choices.of(message)?.let {
        ChoicesView(message, it, state)
        AnswerStatus(message)
    }
}

/**
 * Under a card's or a permission's buttons (ds-aviso, linha inline): "Enviando…" while the answer goes, and one that
 * did not go "Não enviada · Tentar de novo" (not the room's snackbar), until it goes or is answered another way.
 */
@Composable
private fun AnswerStatus(message: Message) {
    val model = LocalChatModel.current ?: return
    val ui by model.ui.collectAsStateWithLifecycle()
    val failed = ui.answerFailed[message.id]
    when {
        message.id in ui.answerSending -> SendingLine(Modifier.padding(top = 4.dp).testTag(A11y.Interactive.sending(message.id)))
        failed != null && model.answer(message) == null ->
            FailureLine(stringResource(failed.text), failed.retry, Modifier.padding(top = 4.dp).testTag(A11y.Interactive.notSent(message.id)))
    }
}

/**
 * chat-interactive.choices / permission: the agent's options. Only its human
 * answers; a pick fills the reply (they send it). A permission ask answers at
 * once, with no confirmation (web PermissionAsk.svelte: one click, Gimenes #7427, #7430).
 */
@Composable
private fun ChoicesView(message: Message, choices: Choices, state: RoomState) {
    val model = LocalChatModel.current ?: return
    val answer = model.answer(message)
    val picked = answer?.text?.split(" · ")?.toSet().orEmpty()
    val canAnswer = model.canAnswer(message)
    val permission = Choices.isPermissionAsk(message)
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        for (option in choices.options) {
            val on = option in picked
            FoldControl { control, visible ->
                Row(
                    control.fillMaxWidth().heightIn(min = 40.dp)
                        .background(if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant, Radius.controlShape)
                        .clickable(enabled = canAnswer && visible) { if (permission) model.answerNow(option, message) else model.pick(option, message) }
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                        .testTag(A11y.Interactive.option(message.id, option)),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        option, Modifier.weight(1f), fontWeight = FontWeight.Medium,
                        color = when {
                            on -> MaterialTheme.colorScheme.onPrimary
                            canAnswer -> MaterialTheme.colorScheme.onSurface
                            else -> muted
                        },
                    )
                    if (on) Icon(painterResource(R.drawable.ic_chat_check), null, Modifier.size(IconSize.md), tint = MaterialTheme.colorScheme.onPrimary)
                }
            }
        }
        if (canAnswer && !permission) {
            FoldControl { control, visible ->
                TextButton(
                    onClick = { model.answerOther(message) },
                    enabled = visible,
                    modifier = control.testTag(A11y.Interactive.other(message.id)),
                ) { Text(stringResource(R.string.chat_other_answer)) }
            }
        }
        if (answer != null && picked.isNotEmpty() && choices.options.none { it in picked }) {
            Text(stringResource(R.string.chat_other), style = MaterialTheme.typography.labelSmall, color = muted)
        }
        when {
            choices.closed == Choices.Closed.Terminal -> Text(stringResource(R.string.chat_went_terminal), style = MaterialTheme.typography.labelSmall, color = muted)
            !canAnswer && answer == null -> Text(stringResource(R.string.chat_waiting_for, state.displayName(message.author)), style = MaterialTheme.typography.labelSmall, color = muted)
        }
    }
}

/** chat-interactive.polls: options with counts and who voted; the author closes it. */
@Composable
private fun PollView(poll: Poll, state: RoomState) {
    val model = LocalChatModel.current ?: return
    val total = maxOf(1, poll.votes.sumOf { it.size })
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Column(
        Modifier.fillMaxWidth().border(1.dp, MaterialTheme.colorScheme.outline, Radius.cardShape).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(painterResource(R.drawable.ic_chat_poll), null, Modifier.size(IconSize.md))
            Text(poll.question, fontWeight = FontWeight.SemiBold)
        }
        poll.options.forEachIndexed { i, option ->
            val voters = poll.votes.getOrElse(i) { emptyList() }
            val mine = state.me != null && state.me in voters
            FoldControl { control, visible ->
                Column(
                    control.fillMaxWidth().clickable(enabled = !poll.closed && visible) { model.vote(poll.id, i) }.testTag(A11y.Interactive.vote(poll.id, i)),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            if (poll.multi) (if (mine) "☑" else "☐") else (if (mine) "◉" else "○"),
                            color = if (mine) RichColors.mine else muted,
                        )
                        Text(option, Modifier.weight(1f).padding(start = 8.dp))
                        Text("${voters.size}", fontFamily = cx.deco.android.designsystem.DecoFonts.mono)
                    }
                    LinearProgressIndicator(
                        progress = { voters.size.toFloat() / total },
                        modifier = Modifier.fillMaxWidth(),
                        color = RichColors.mine,
                        trackColor = MaterialTheme.colorScheme.surfaceVariant,
                        drawStopIndicator = {},
                    )
                    if (voters.isNotEmpty()) PollVoters(option, voters, state, Modifier.testTag("chat.poll.voters.${poll.id}.$i"))
                }
            }
        }
        when {
            poll.closed -> Text(stringResource(R.string.chat_poll_closed), style = MaterialTheme.typography.labelSmall, color = muted)
            poll.author == state.me || poll.author == "ai" -> FoldControl { control, visible ->
                TextButton(
                    onClick = { model.closePoll(poll.id) },
                    enabled = visible,
                    modifier = control.testTag(A11y.Interactive.closePoll(poll.id)),
                ) { Text(stringResource(R.string.chat_poll_close)) }
            }
        }
    }
}

/**
 * chat-interactive.cards (+ card-charts, card-file-state): the web's card
 * catalog drawn natively. Buttons answer as replies; callTool / setState stay off, as on the web.
 */
@Composable
private fun CardView(message: Message, state: RoomState) {
    val spec = remember(message.card) { message.card?.let(CardSpec::parse) } ?: return
    val container = LocalAppContainer.current
    val room = LocalRichEnv.current.roomId
    var fileState by remember { mutableStateOf(JsonObject(emptyMap())) }
    var fileLine by remember { mutableStateOf<String?>(null) }
    var expanded by remember { mutableStateOf<String?>(null) }
    val bound = (spec.state["\$file"] as? JsonPrimitive)?.content
    val file = bound?.let { CardSpec.boundFile(it, state.files) }
    val loading = bound?.let { stringResource(R.string.chat_card_loading, it) }
    val failed = stringResource(R.string.chat_card_failed)
    val notObject = stringResource(R.string.chat_card_not_object)
    val updated = file?.let { stringResource(R.string.chat_card_updated, RelativeTime.relative(it.ts), bound) }
    LaunchedEffect(bound, file?.id, file?.ts) {
        if (bound == null) return@LaunchedEffect
        if (file == null) {
            fileLine = loading
            return@LaunchedEffect
        }
        fileLine = try {
            val bytes = container.api.file(room, file.id)
            val obj = if (bytes.size <= 256_000) ChatJson.parseToJsonElement(bytes.decodeToString()) as? JsonObject else null
            if (obj == null) "${failed.format(bound)}: $notObject" else {
                fileState = obj
                updated
            }
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            // The reason goes to the log, not on the card (Warnings).
            Warnings.log("card file", e)
            failed.format(bound)
        }
    }
    Column(
        Modifier.fillMaxWidth()
            .background(MaterialTheme.colorScheme.surface, Radius.cardShape)
            .border(1.dp, MaterialTheme.colorScheme.outline, Radius.cardShape)
            .padding(12.dp)
            .testTag(A11y.Interactive.card(message.id)),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        CardElement(spec.root, spec, fileState, message, state) { expanded = it }
        fileLine?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
    expanded?.let { id ->
        Dialog(onDismissRequest = { expanded = null }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            Column(
                Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).verticalScroll(rememberScrollState()).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Card", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    TextButton(onClick = { expanded = null }) { Text(stringResource(R.string.chat_close)) }
                }
                CompositionLocalProvider(LocalFoldViewport provides null) {
                    CardElement(id, spec, fileState, message, state, full = true) {}
                }
            }
        }
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun CardElement(
    id: String,
    spec: CardSpec,
    extra: JsonObject,
    message: Message,
    state: RoomState,
    full: Boolean = false,
    onExpand: (String) -> Unit,
) {
    val node = spec.elements[id] ?: return
    val props = node.props
    fun text(key: String) = spec.text(props[key], extra)
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val children: @Composable () -> Unit = { for (child in node.children) CardElement(child, spec, extra, message, state, full, onExpand) }
    when (node.type) {
        "Card" -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (text("title").isNotEmpty()) Text(text("title"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            if (text("subtitle").isNotEmpty()) Text(text("subtitle"), style = MaterialTheme.typography.bodyMedium, color = muted)
            children()
        }
        "Section" -> Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (text("title").isNotEmpty()) Text(text("title"), fontWeight = FontWeight.SemiBold)
            children()
        }
        "Text" -> {
            val style = (props["style"] as? JsonPrimitive)?.content
            FoldInlineText(
                text("content"),
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontFamily = if (style == "code") cx.deco.android.designsystem.DecoFonts.mono else null,
                    fontWeight = if (style == "bold") FontWeight.SemiBold else null,
                    color = if (style == "muted") muted else MaterialTheme.colorScheme.onSurface,
                ),
            )
        }
        "Fields" -> FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp), maxItemsInEachRow = 2) {
            for (child in node.children) Box(Modifier.weight(1f)) { CardElement(child, spec, extra, message, state, full, onExpand) }
        }
        "Field", "Stat" -> Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(text("label"), style = MaterialTheme.typography.labelMedium, color = muted)
            Text(text("value"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, fontFamily = cx.deco.android.designsystem.DecoFonts.mono)
            if (text("delta").isNotEmpty()) Text(text("delta"), style = MaterialTheme.typography.labelSmall)
        }
        "Table" -> {
            val headers = (spec.resolve(props["headers"], extra) as? JsonArray)?.map(CardSpec::plain).orEmpty()
            val rows = (spec.resolve(props["rows"], extra) as? JsonArray)?.take(50)?.map { row -> (row as? JsonArray)?.map(CardSpec::plain).orEmpty() }.orEmpty()
            FoldControl { control, visible ->
                Column(
                    control.horizontalScroll(rememberScrollState(), enabled = visible)
                        .clickable(enabled = visible) { onExpand(id) },
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    val all = listOf(headers) + rows
                    val columns = all.maxOfOrNull { it.size } ?: 0
                    val widths = (0 until columns).map { c -> (all.maxOf { it.getOrElse(c) { "" }.length } * 8 + 8).coerceIn(40, 220).dp }
                    all.forEachIndexed { r, row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                            for (c in 0 until columns) {
                                Text(
                                    row.getOrElse(c) { "" }, Modifier.width(widths[c]), style = MaterialTheme.typography.labelMedium,
                                    fontWeight = if (r == 0) FontWeight.SemiBold else null, maxLines = 3, overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        if (r == 0) HorizontalDivider()
                    }
                }
            }
        }
        "Chart", "LineChart", "AreaChart", "BarChart", "Sparkline" -> {
            val points = remember(spec, extra, id) { spec.points(node, extra) }
            val kind = when {
                node.type == "BarChart" || (props["kind"] as? JsonPrimitive)?.content == "bar" -> ChartKind.Bar
                node.type == "AreaChart" || (props["kind"] as? JsonPrimitive)?.content == "area" -> ChartKind.Area
                node.type == "Sparkline" -> ChartKind.Spark
                else -> ChartKind.Line
            }
            FoldControl { control, visible ->
                Box(control.clickable(enabled = visible) { onExpand(id) }.testTag(A11y.Interactive.chart(message.id))) {
                    Chart(points, kind, if (kind == ChartKind.Spark) 40.dp else if (full) 320.dp else 160.dp)
                }
            }
        }
        "Divider" -> HorizontalDivider()
        "Image" -> {
            val url = text("url")
            val link = ChatLink.parse(url, LocalRichEnv.current.hosts)
            AsyncImage(
                model = if (link?.file != null) fileUrl(link.roomId, link.file) else url,
                contentDescription = text("alt"),
                modifier = Modifier.fillMaxWidth().heightIn(max = 240.dp).clip(Radius.controlShape),
                contentScale = ContentScale.Fit,
            )
        }
        "Actions" -> FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { children() }
        "Button" -> {
            val model = LocalChatModel.current
            val action = props["action"] as? JsonObject
            val label = text("label")
            val reply = (action?.get("reply") as? JsonPrimitive)?.content ?: (props["value"] as? JsonPrimitive)?.content ?: label
            val off = action?.get("callTool") != null || action?.get("setState") != null
            val danger = (props["style"] as? JsonPrimitive)?.content == "danger"
            FoldControl { control, visible ->
                Button(
                    onClick = { model?.answerNow(reply, message) },
                    enabled = visible && !off && model?.canAnswer(message) == true,
                    colors = ButtonDefaults.buttonColors(containerColor = if (danger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary),
                    modifier = control.testTag(A11y.Interactive.button(message.id, label)),
                ) { Text(label) }
            }
        }
        "LinkButton" -> {
            val env = LocalRichEnv.current
            val origin = LocalAppContainer.current.api.origin.toString().trimEnd('/')
            val url = CardSpec.link(text("url"), origin, env.roomId)
            FoldControl { control, visible ->
                TextButton(onClick = { env.onLink(url) }, modifier = control, enabled = visible) {
                    Text(text("label"), fontWeight = FontWeight.Medium)
                }
            }
        }
        else -> Column(verticalArrangement = Arrangement.spacedBy(6.dp)) { children() }
    }
}

private enum class ChartKind { Bar, Line, Area, Spark }

/** card-charts: bars, lines, areas and sparklines drawn on a canvas, one colour per series. */
@Composable
private fun Chart(points: List<CardSpec.Point>, kind: ChartKind, height: androidx.compose.ui.unit.Dp) {
    if (points.isEmpty()) return
    val series = points.map { it.series }.distinct()
    val labels = points.map { it.label }.distinct()
    val max = maxOf(points.maxOf { it.value }, 0.0)
    val min = minOf(points.minOf { it.value }, 0.0)
    val span = (max - min).takeIf { it > 0 } ?: 1.0
    val axis = MaterialTheme.colorScheme.outline
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Canvas(Modifier.fillMaxWidth().height(height)) {
            fun y(v: Double) = (size.height * (1 - (v - min) / span)).toFloat()
            if (kind != ChartKind.Spark) drawLine(axis, Offset(0f, y(0.0)), Offset(size.width, y(0.0)), 1f)
            val step = size.width / labels.size
            when (kind) {
                ChartKind.Bar -> {
                    val group = step * 0.7f
                    val bar = group / series.size
                    points.forEach { p ->
                        val x = labels.indexOf(p.label) * step + (step - group) / 2 + series.indexOf(p.series) * bar
                        val top = minOf(y(p.value), y(0.0))
                        drawRect(chartPalette[series.indexOf(p.series) % chartPalette.size], Offset(x, top), Size(bar * 0.9f, kotlin.math.abs(y(p.value) - y(0.0))))
                    }
                }
                else -> series.forEachIndexed { s, name ->
                    val color = chartPalette[s % chartPalette.size]
                    val line = points.filter { it.series == name }
                    val path = Path()
                    line.forEachIndexed { i, p ->
                        val x = labels.indexOf(p.label) * step + step / 2
                        if (i == 0) path.moveTo(x, y(p.value)) else path.lineTo(x, y(p.value))
                    }
                    if (kind == ChartKind.Area && line.isNotEmpty()) {
                        val area = Path().apply {
                            addPath(path)
                            lineTo(labels.indexOf(line.last().label) * step + step / 2, y(0.0))
                            lineTo(labels.indexOf(line.first().label) * step + step / 2, y(0.0))
                            close()
                        }
                        drawPath(area, color.copy(alpha = 0.25f))
                    }
                    drawPath(path, color, style = Stroke(width = 2.dp.toPx()))
                }
            }
        }
        if (kind != ChartKind.Spark) {
            Row(Modifier.fillMaxWidth()) {
                for (label in labels) {
                    Text(label, Modifier.weight(1f), style = MaterialTheme.typography.labelSmall, color = muted, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                }
            }
            if (series.size > 1 || series.firstOrNull()?.isNotEmpty() == true) {
                FlowRowLegend(series)
            }
        }
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun FlowRowLegend(series: List<String>) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        series.forEachIndexed { i, name ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Box(Modifier.size(8.dp).background(chartPalette[i % chartPalette.size], RoundedCornerShape(2.dp)))
                Text(name, style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

/**
 * chat.embeds + chat.embed-permission: an app the agent attached, inline in an
 * isolated web view (no access to your account) with the room app bridge of
 * features/apps: its height follows the page up to 420 dp (55% of the screen),
 * "Abrir em tela cheia ↗" below; what it wants to do as you asks Permitir /
 * Cancelar under it (web Embed.svelte + apps/embed.ts).
 */
@Composable
fun EmbedView(file: Message.File, room: String, interactive: Boolean = true) {
    val max = (LocalConfiguration.current.screenHeightDp * 0.55f).coerceAtMost(420f).dp
    var full by remember { mutableStateOf(false) }
    val host = cx.deco.android.features.apps.rememberRoomAppHost(
        remember(file.id) { cx.deco.android.features.apps.AppSource.Room(file.name.ifEmpty { "app" }, file.id) },
    )
    Column(Modifier.fillMaxWidth().testTag(A11y.Interactive.embed(file.id)), horizontalAlignment = Alignment.End) {
        if (host != null) {
            cx.deco.android.features.apps.InlineApp(
                host, maxHeight = max, full = full, onCloseFull = { full = false },
                modifier = Modifier.fillMaxWidth(), inlineInteractive = interactive,
            )
        } else {
            PlainEmbed(file, room, max, full, interactive) { full = it }
        }
        FoldControl { control, visible ->
            TextButton(
                onClick = { full = true },
                enabled = interactive && visible,
                modifier = control.testTag(A11y.Interactive.embedFull(file.id)),
            ) { Text(stringResource(R.string.chat_embed_full)) }
        }
    }
}

/** Outside a room (no session to bridge to): the page only shows. */
@Composable
private fun PlainEmbed(
    file: Message.File,
    room: String,
    height: androidx.compose.ui.unit.Dp,
    full: Boolean,
    interactive: Boolean,
    setFull: (Boolean) -> Unit,
) {
    val api = LocalAppContainer.current.api
    var html by remember(file.id) { mutableStateOf<String?>(null) }
    LaunchedEffect(file.id) { html = runCatching { api.file(room, file.id).decodeToString() }.getOrDefault("") }
    FoldControl { control, visible ->
        Box(control.fillMaxWidth().height(height).border(1.dp, MaterialTheme.colorScheme.outline, Radius.controlShape).padding(1.dp)) {
            html?.let { WebHtml(it, Modifier.fillMaxSize(), interactive && visible) }
        }
    }
    if (full) {
        Dialog(onDismissRequest = { setFull(false) }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                TextButton(onClick = { setFull(false) }, modifier = Modifier.align(Alignment.End)) { Text(stringResource(R.string.chat_close)) }
                html?.let { WebHtml(it, Modifier.fillMaxSize()) }
            }
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun WebHtml(html: String, modifier: Modifier, interactive: Boolean = true) {
    AndroidView(
        factory = { context ->
            WebView(context).apply {
                settings.javaScriptEnabled = true
                settings.allowFileAccess = false
                settings.allowContentAccess = false
                setBackgroundColor(android.graphics.Color.TRANSPARENT)
            }
        },
        update = {
            if (it.tag != html) {
                it.tag = html
                it.loadDataWithBaseURL(null, html, "text/html", "utf-8", null)
            }
            cx.deco.android.features.apps.setInlineWebInteraction(it, interactive)
        },
        onRelease = { it.destroy() },
        modifier = modifier,
    )
}

/**
 * ds.hover-card (web PollView.svelte): an option's voters as up to 3 faces and "+N"; resting a mouse on them (400 ms),
 * or a tap, opens the card with "<option> · N votos" and each voter's face and name.
 */
@Composable
private fun PollVoters(option: String, voters: List<String>, state: RoomState, modifier: Modifier = Modifier) {
    val count = pluralStringResource(R.plurals.chat_poll_votes, voters.size, voters.size)
    val ring = MaterialTheme.colorScheme.surface
    cx.deco.android.designsystem.HoverCard(
        modifier = modifier,
        delayMs = 400,
        trigger = { wire ->
            Row(
                wire.semantics { contentDescription = "$option · $count" },
                horizontalArrangement = Arrangement.spacedBy((-4).dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                voters.take(3).forEach { email ->
                    Box(Modifier.size(21.dp).clip(CircleShape).background(ring), contentAlignment = Alignment.Center) {
                        cx.deco.android.core.ui.Avatar(email, state.displayName(email), size = 18.dp, photoVersion = state.avatars[email])
                    }
                }
                if (voters.size > 3) {
                    Box(
                        Modifier.size(21.dp).clip(CircleShape).background(ring).padding(1.5.dp).clip(CircleShape)
                            .background(MaterialTheme.colorScheme.surfaceVariant),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("+${voters.size - 3}", fontSize = 9.sp, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        },
    ) {
        Text("$option · $count", fontWeight = FontWeight.Medium, modifier = Modifier.padding(bottom = 2.dp))
        voters.forEach { email ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                cx.deco.android.core.ui.Avatar(email, state.displayName(email), size = 24.dp, photoVersion = state.avatars[email])
                Text(state.displayName(email), Modifier.weight(1f))
            }
        }
    }
}
