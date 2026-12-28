package cx.deco.android.features.chat

import android.view.KeyEvent as AndroidKeyEvent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import cx.deco.android.designsystem.Button
import androidx.compose.material3.Icon
import cx.deco.android.designsystem.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.nativeKeyCode
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cx.deco.android.R
import cx.deco.android.core.ui.FailureLine
import cx.deco.android.core.chat.ComposerAsks
import cx.deco.android.core.chat.Message
import cx.deco.android.core.chat.Me
import cx.deco.android.core.chat.PermissionInput
import cx.deco.android.core.chat.WaitDone
import androidx.compose.ui.res.pluralStringResource
import cx.deco.android.core.ui.IconSize
import cx.deco.android.core.ui.Radius
import cx.deco.android.core.ui.RoomLayout
import cx.deco.android.core.ui.Spacing

/** composer.agent-ask: the card's and the pill's title (web ComposerAsk.svelte `titleOf`). */
@Composable
private fun askTitle(view: ComposerAsks.View) = stringResource(
    when (view.kind) {
        ComposerAsks.Kind.Plan -> R.string.composer_ask_title_plan
        ComposerAsks.Kind.Permission -> R.string.composer_ask_title_permission
        ComposerAsks.Kind.Question -> R.string.composer_ask_title_question
    },
) + if (view.header.isNotEmpty()) " · ${view.header}" else ""

/** The options of a permission or a plan come from the hook in Portuguese ("Aprovar", "Negar"); the answer stays. */
@Composable
private fun optionLabel(option: String) = when (option) {
    "Aprovar" -> stringResource(R.string.composer_ask_approve)
    "Negar" -> stringResource(R.string.composer_ask_deny)
    else -> option
}

/**
 * composer.agent-ask (decocms/chat `web/features/composer/ComposerAsk.svelte`): your Claude's questions that wait on
 * you in this thread ([asks], oldest first), in the composer's place. Its options are numbered: a tap, or 1–9 on a
 * hardware keyboard, picks. One question alone is sent at once (no confirmation, #718) as your reply to it. Several are
 * a slider (tabs, ←/→ on a keyboard): an answer is kept and the next question without one shows, then Revisar, whose
 * "Enviar tudo" sends only the answered ones, in the thread's order (docs/agents_deliberate_decisions.md
 * "2026-12-01 · feat/composer-ask"). A multi-select toggles its options and sends them joined with " · " (Enviar, or
 * Próxima in a slider). On a permission whose hook said its tool and hosts, "Aprovar sempre para <host>" (right after
 * Aprovar) makes the room's rule (`approveRule.add`) and then approves it. "Outra coisa…" (the last option) hands the
 * turn to the composer, whose draft then answers the question ([ComposerAskPill]). × (or Esc) closes every question on
 * screen without an answer (`ask.dismiss`). While an answer goes out, options, × and Esc wait.
 */
@Composable
fun ComposerAskCard(model: ChatModel, ui: ChatUi, asks: List<Message>) {
    if (asks.isEmpty()) return
    val slider = asks.size > 1
    val reviewing = slider && ui.askAt == ComposerAsks.REVIEW
    val ask = if (reviewing) null else asks.firstOrNull { it.id == ui.askAt } ?: asks.first()
    val open = asks.map { it.id }
    val answers = ui.askAnswers.filterKeys { it in open }
    val busy = ui.askBusy
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val label = stringResource(R.string.composer_ask_label)
    val focus = remember { FocusRequester() }
    LaunchedEffect(ask?.id, reviewing) { runCatching { focus.requestFocus() } }

    val view = ask?.let { remember(it.id, it.text) { ComposerAsks.askView(it) } }
    val choices = ask?.let { remember(it.id, it.choices) { ComposerAsks.choicesOf(it.choices) } }
    if (ask != null && choices == null) return
    val rule = ask?.let { remember(it.id, it.text, it.choices) { ComposerAsks.askRule(it) } }
    val rows = if (choices != null) ComposerAsks.rows(choices, rule) else emptyList()
    var picked by remember(ask?.id) { mutableStateOf(emptyList<Int>()) }

    fun step(by: Int) {
        if (slider && !busy) model.askGo(ComposerAsks.step(open, if (reviewing) ComposerAsks.REVIEW else ask!!.id, by))
    }
    /** web `answer`: sent at once when it is the only question, else kept for "Enviar tudo". */
    fun answer(text: String) {
        val a = ask ?: return
        if (busy || text.isBlank()) return
        if (slider) model.askKeep(open, a.id, text) else model.answerAsk(a, text)
    }
    fun choose(index: Int) {
        val a = ask ?: return
        if (busy || choices == null) return
        when (val row = rows.getOrNull(index)) {
            null -> Unit
            ComposerAsks.Row.Type -> model.typeAskAnswer(a)
            ComposerAsks.Row.Always -> rule?.let { model.approveAlways(it) { answer("Aprovar") } }
            is ComposerAsks.Row.Option ->
                if (choices.multi) picked = if (row.at in picked) picked - row.at else picked + row.at
                else answer(choices.options[row.at])
        }
    }
    fun confirmMulti() {
        if (choices != null && picked.isNotEmpty()) answer(ComposerAsks.answerText(choices, picked, ""))
    }
    fun sendAll() {
        if (!busy) model.answerAsks(ComposerAsks.toSend(asks, { it.id }, answers))
    }

    val shape = RoundedCornerShape(RoomLayout.fieldCorner)
    Column(
        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.background)
            .padding(start = RoomLayout.composerSide, end = RoomLayout.composerSide, top = RoomLayout.composerTop, bottom = RoomLayout.composerBottom)
            .clip(shape).background(MaterialTheme.colorScheme.surfaceVariant)
            .focusRequester(focus).focusable()
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown || event.isAltPressed || event.isCtrlPressed || event.isMetaPressed) return@onPreviewKeyEvent false
                val code = event.key.nativeKeyCode
                val enter = event.key == Key.Enter || event.key == Key.NumPadEnter
                when {
                    event.key == Key.Escape -> { model.dismissAsks(open); true }
                    slider && (event.key == Key.DirectionLeft || event.key == Key.DirectionRight) -> {
                        step(if (event.key == Key.DirectionRight) 1 else -1); true
                    }
                    reviewing -> { if (enter && answers.isNotEmpty()) sendAll(); enter }
                    code in AndroidKeyEvent.KEYCODE_1..AndroidKeyEvent.KEYCODE_9 && code - AndroidKeyEvent.KEYCODE_1 < rows.size -> {
                        choose(code - AndroidKeyEvent.KEYCODE_1); true
                    }
                    enter && choices?.multi == true -> { confirmMulti(); true }
                    else -> false
                }
            }
            .semantics { contentDescription = label }
            .testTag(TAG)
            .padding(Spacing.md),
        verticalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        if (slider) AskTabs(asks, ask?.id, reviewing, answers.keys, busy, onGo = model::askGo, onClose = { model.dismissAsks(open) })
        if (reviewing) {
            AskReview(asks, answers, busy, onGo = model::askGo, onSendAll = ::sendAll)
        } else if (ask != null && view != null && choices != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    askTitle(view), Modifier.weight(1f), style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                if (!slider) CloseAsks(busy) { model.dismissAsks(open) }
            }
            // A permission's body: what it does, and its input read as a command or fields (web ComposerAsk `parts`;
            // an empty one draws no box).
            val parts = remember(ask.id, ask.text) {
                if (view.kind == ComposerAsks.Kind.Permission) PermissionInput.parts(view.body, view.header)
                else PermissionInput.Parts(view.body, PermissionInput.Input.None)
            }
            if (parts.about.isNotEmpty() || parts.input != PermissionInput.Input.None) {
                Column(
                    Modifier.fillMaxWidth().heightIn(max = 220.dp).clip(Radius.controlShape)
                        .background(MaterialTheme.colorScheme.background)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = Spacing.md, vertical = Spacing.sm)
                        .testTag("$TAG.body"),
                    verticalArrangement = Arrangement.spacedBy(Spacing.sm),
                ) {
                    if (parts.about.isNotEmpty()) MarkdownText(parts.about)
                    AskInput(parts.input)
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                rows.forEachIndexed { index, row ->
                    val on = row is ComposerAsks.Row.Option &&
                        (if (choices.multi) row.at in picked else answers[ask.id] == choices.options[row.at])
                    val text = when (row) {
                        ComposerAsks.Row.Type -> stringResource(R.string.composer_ask_other)
                        ComposerAsks.Row.Always -> stringResource(R.string.composer_ask_always, ComposerAsks.alwaysTarget(rule!!))
                        is ComposerAsks.Row.Option -> optionLabel(choices.options[row.at])
                    }
                    AskOption(index, text, on, busy) { choose(index) }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(if (slider) R.string.composer_ask_keys_slider else R.string.composer_ask_keys),
                    Modifier.weight(1f), style = MaterialTheme.typography.labelSmall, color = muted,
                )
                if (choices.multi) {
                    Button(onClick = ::confirmMulti, enabled = !busy && picked.isNotEmpty(), modifier = Modifier.testTag("$TAG.send")) {
                        Text(stringResource(if (slider) R.string.composer_ask_next else R.string.chat_send))
                    }
                }
            }
        }
        if (busy && !reviewing) Text(stringResource(R.string.composer_ask_sending), style = MaterialTheme.typography.labelSmall, color = muted)
        // ds-aviso, linha inline: an answer, a close or a rule that did not go says so here, under the options, not on
        // the room's snackbar ("Não enviada · Tentar de novo").
        val failed = ui.askFailed
        if (!busy && failed != null) FailureLine(stringResource(failed.text), failed.retry, Modifier.testTag("$TAG.failed"))
    }
}

@Composable
private fun CloseAsks(busy: Boolean, onClose: () -> Unit) {
    IconButton(onClick = onClose, enabled = !busy, modifier = Modifier.size(32.dp).testTag("$TAG.close")) {
        Icon(
            painterResource(R.drawable.ic_chat_close), stringResource(R.string.composer_ask_close), Modifier.size(IconSize.sm),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** web ComposerAsk.svelte `tabOf`: a question's header, else its kind (Plano, Permissão, Pergunta). */
@Composable
private fun tabOf(ask: Message): String {
    val view = remember(ask.id, ask.text) { ComposerAsks.askView(ask) }
    return view.header.ifEmpty {
        stringResource(
            when (view.kind) {
                ComposerAsks.Kind.Plan -> R.string.chat_system_ask_plan
                ComposerAsks.Kind.Permission -> R.string.chat_system_ask_permission
                ComposerAsks.Kind.Question -> R.string.chat_system_ask_question
            },
        )
    }
}

/** The slider's tabs (web `data-ask-tabs`): each question (✓ once answered, else its number), then Revisar, and ×. */
@Composable
private fun AskTabs(asks: List<Message>, at: Long?, reviewing: Boolean, answered: Set<Long>, busy: Boolean, onGo: (Long) -> Unit, onClose: () -> Unit) {
    val tabs = stringResource(R.string.composer_ask_tabs)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier.weight(1f).horizontalScroll(rememberScrollState()).semantics { contentDescription = tabs },
            horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
        ) {
            asks.forEachIndexed { index, ask ->
                AskTab(ask.id == at || (at == null && index == 0 && !reviewing), busy, "$TAG.tab.${ask.id}", { onGo(ask.id) }) {
                    if (ask.id in answered) {
                        Icon(painterResource(R.drawable.ic_chat_check), null, Modifier.size(12.dp), tint = LocalContentColor.current)
                    } else {
                        Text("${index + 1}", style = MaterialTheme.typography.labelSmall)
                    }
                    Text(tabOf(ask), style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            AskTab(reviewing, busy, "$TAG.tab.review", { onGo(ComposerAsks.REVIEW) }) {
                Text(stringResource(R.string.composer_ask_review), style = MaterialTheme.typography.labelMedium)
            }
        }
        CloseAsks(busy, onClose)
    }
}

@Composable
private fun AskTab(on: Boolean, busy: Boolean, tag: String, onClick: () -> Unit, content: @Composable () -> Unit) {
    val fg = if (on) MaterialTheme.colorScheme.background else MaterialTheme.colorScheme.onSurfaceVariant
    CompositionLocalProvider(LocalContentColor provides fg) {
        Row(
            Modifier.clip(RoundedCornerShape(50))
                .background(if (on) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.background)
                .clickable(enabled = !busy, onClick = onClick)
                .semantics { selected = on }
                .padding(horizontal = Spacing.sm, vertical = Spacing.xs)
                .testTag(tag),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
        ) { content() }
    }
}

/** Revisar (web `data-ask-review`): each question and its kept answer (or "sem resposta"); a tap goes back to it. */
@Composable
private fun AskReview(asks: List<Message>, answers: Map<Long, String>, busy: Boolean, onGo: (Long) -> Unit, onSendAll: () -> Unit) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Column(Modifier.testTag("$TAG.review"), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        Text(stringResource(R.string.composer_ask_review_title), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
        for (ask in asks) {
            val answer = answers[ask.id]
            Row(
                Modifier.fillMaxWidth().heightIn(min = 44.dp).clip(Radius.controlShape).background(MaterialTheme.colorScheme.background)
                    .clickable(enabled = !busy) { onGo(ask.id) }
                    .padding(horizontal = Spacing.md, vertical = Spacing.sm)
                    .testTag("$TAG.review.${ask.id}"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
            ) {
                Text(tabOf(ask), style = MaterialTheme.typography.bodySmall, color = muted)
                Text(
                    answer?.let { optionLabel(it) } ?: stringResource(R.string.composer_ask_no_answer),
                    Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium,
                    fontWeight = if (answer != null) FontWeight.Medium else null,
                    fontStyle = if (answer == null) FontStyle.Italic else null,
                    color = if (answer != null) Color.Unspecified else muted,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Icon(painterResource(R.drawable.ic_chat_edit), null, Modifier.size(14.dp), tint = muted)
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (asks.any { it.id !in answers }) {
                Text(stringResource(R.string.composer_ask_only_answered), Modifier.weight(1f), style = MaterialTheme.typography.labelSmall, color = muted)
            } else {
                Box(Modifier.weight(1f))
            }
            Button(onClick = onSendAll, enabled = !busy && answers.isNotEmpty(), modifier = Modifier.testTag("$TAG.sendAll")) {
                Text(stringResource(if (busy) R.string.composer_ask_sending else R.string.composer_ask_send_all))
            }
        }
    }
}

/**
 * web AskInput.svelte: what your Claude's permission will do, read from its input ([PermissionInput]): a command or one
 * value as code, an object as "key: value" rows. A long value shows cut; a tap shows all of it. Long words wrap, so
 * nothing scrolls sideways. An empty input draws nothing.
 */
@Composable
private fun AskInput(input: PermissionInput.Input) {
    val mono = MaterialTheme.typography.bodySmall.copy(fontFamily = cx.deco.android.designsystem.DecoFonts.mono)
    when (input) {
        PermissionInput.Input.None -> Unit
        is PermissionInput.Input.Code -> Text(input.text, Modifier.fillMaxWidth().testTag("$TAG.input.code"), style = mono)
        is PermissionInput.Input.Fields -> Column(
            Modifier.fillMaxWidth().testTag("$TAG.input.fields"),
            verticalArrangement = Arrangement.spacedBy(Spacing.xxs),
        ) {
            var open by remember(input) { mutableStateOf(emptySet<Int>()) }
            input.fields.forEachIndexed { index, field ->
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
                    Text(field.key, style = mono, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    val long = field.value.length > PermissionInput.FIELD_LIMIT
                    val shown = index in open
                    Text(
                        if (!long || shown) field.value else PermissionInput.cut(field.value),
                        Modifier.weight(1f)
                            .then(
                                if (long) Modifier.clickable { open = if (shown) open - index else open + index } else Modifier,
                            )
                            .testTag("$TAG.input.field.$index"),
                        style = mono,
                    )
                }
            }
        }
    }
}

/** One numbered option (a radio, a multi-select's checkbox, "Aprovar sempre…", "Outra coisa…"). */
@Composable
private fun AskOption(index: Int, text: String, on: Boolean, busy: Boolean, onClick: () -> Unit) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        Modifier.fillMaxWidth().heightIn(min = 44.dp).clip(Radius.controlShape)
            .background(if (on) MaterialTheme.colorScheme.primary.copy(alpha = 0.1f) else MaterialTheme.colorScheme.background)
            .border(1.dp, if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.background, Radius.controlShape)
            .clickable(enabled = !busy, onClick = onClick)
            .padding(horizontal = Spacing.md, vertical = Spacing.sm)
            .testTag("$TAG.option.$index"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.md),
    ) {
        Box(
            Modifier.size(20.dp).clip(RoundedCornerShape(6.dp))
                .background(if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.background)
                .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(6.dp)),
            contentAlignment = Alignment.Center,
        ) {
            if (on) {
                Icon(painterResource(R.drawable.ic_chat_check), null, Modifier.size(12.dp), tint = MaterialTheme.colorScheme.onPrimary)
            } else if (index < 9) {
                Text("${index + 1}", style = MaterialTheme.typography.labelSmall, color = muted)
            }
        }
        Text(text, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
    }
}

/**
 * composer.agent-ask "Outra coisa…" (web Composer.svelte's `data-ask-pill`): over the composer while its draft answers
 * [ask], the question's title and "voltar pro pedido" (back to the card, the text stays); on a permission or a plan,
 * that the text counts as Negar (askReplyText sends it with "Negar: ").
 */
@Composable
fun ComposerAskPill(model: ChatModel, ask: Message, count: Int) {
    val view = remember(ask.id, ask.text) { ComposerAsks.askView(ask) }
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.xxs)) {
        Row(
            Modifier.clip(RoundedCornerShape(50)).border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(50))
                .clickable { model.backToAsk() }
                .padding(horizontal = Spacing.md, vertical = Spacing.xs)
                .testTag("$TAG.pill"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
        ) {
            Text(askTitle(view), Modifier.weight(1f, fill = false), style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (count > 1) Text("$count", style = MaterialTheme.typography.labelMedium, color = muted)
            Text(stringResource(R.string.composer_ask_back), style = MaterialTheme.typography.labelMedium, color = muted)
        }
        if (view.kind != ComposerAsks.Kind.Question) {
            Text(stringResource(R.string.composer_ask_deny_hint), style = MaterialTheme.typography.labelSmall, color = muted)
        }
    }
}

/** composer.wait-done: the bar's title for a wait of the thread (web doneAction.ts `doneTitle`). */
@Composable
private fun waitTitle(wait: Me.Wait) = when (WaitDone.kind(wait.ref)) {
    'b' -> stringResource(R.string.composer_wait_title_b)
    else -> stringResource(R.string.composer_wait_title_m)
}

/** web badge.ts BADGE_ICON: b alert-circle (red), m at-sign (t check: [ComposerReviewChip]). */
@Composable
private fun WaitIcon(wait: Me.Wait, size: androidx.compose.ui.unit.Dp) {
    when (WaitDone.kind(wait.ref)) {
        'b' -> Icon(painterResource(R.drawable.ic_room_alert_circle), null, Modifier.size(size), tint = MaterialTheme.colorScheme.error)
        else -> Text("@", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, color = LocalContentColor.current)
    }
}

@Composable
private fun waitLabel(label: WaitDone.Label) = stringResource(
    when (label) {
        WaitDone.Label.Reply -> R.string.composer_wait_reply
        WaitDone.Label.Done -> R.string.composer_wait_done
        WaitDone.Label.Other -> R.string.composer_ask_other
    },
)

/** The card's place over the composer: the composer's margins, its corner, the muted fill (web `data-ask-wait`). */
private fun Modifier.waitCardFrame(page: Color, fill: Color): Modifier {
    val shape = RoundedCornerShape(RoomLayout.fieldCorner)
    return fillMaxWidth().background(page)
        .padding(start = RoomLayout.composerSide, end = RoomLayout.composerSide, top = RoomLayout.composerTop, bottom = RoomLayout.composerBottom)
        .clip(shape).background(fill)
}

/**
 * composer.wait-done (web ComposerAsk.svelte `data-ask-wait`): the thread's highest wait on you, opened from its pill
 * ([ComposerWaitPill]), in the composer's place: its title, its text and its actions ([WaitDone.actions]): Responder /
 * ✓ Feito (m, b). A tap or 1–9 runs one; × (or Esc) folds it back to the pill. A `t` has no card: its chip goes to the
 * agent's ask ([ComposerReviewChip]).
 */
@Composable
fun ComposerWaitCard(
    wait: Me.Wait,
    busy: Boolean,
    onAction: (WaitDone.Action) -> Unit,
    onClose: () -> Unit,
) {
    val actions = remember(wait.ref) { WaitDone.actions(wait) }
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val focus = remember { FocusRequester() }
    LaunchedEffect(wait.id) { runCatching { focus.requestFocus() } }
    val title = waitTitle(wait)
    Column(
        Modifier.waitCardFrame(MaterialTheme.colorScheme.background, MaterialTheme.colorScheme.surfaceVariant)
            .focusRequester(focus).focusable()
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown || event.isAltPressed || event.isCtrlPressed || event.isMetaPressed) return@onPreviewKeyEvent false
                val code = event.key.nativeKeyCode
                when {
                    event.key == Key.Escape -> { onClose(); true }
                    code in AndroidKeyEvent.KEYCODE_1..AndroidKeyEvent.KEYCODE_9 && code - AndroidKeyEvent.KEYCODE_1 < actions.size -> {
                        if (!busy) onAction(actions[code - AndroidKeyEvent.KEYCODE_1]); true
                    }
                    event.key == Key.Enter || event.key == Key.NumPadEnter -> {
                        if (!busy) actions.firstOrNull { it.primary }?.let(onAction); true
                    }
                    else -> false
                }
            }
            .semantics { contentDescription = title }
            .testTag("$TAG.wait")
            .padding(Spacing.md),
        verticalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            Box(Modifier.size(24.dp).clip(RoundedCornerShape(6.dp)).background(MaterialTheme.colorScheme.background), contentAlignment = Alignment.Center) {
                CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.primary) { WaitIcon(wait, 14.dp) }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Spacing.xxs)) {
                Text(title, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                wait.text?.takeIf { it.isNotBlank() }?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = muted, maxLines = 3, overflow = TextOverflow.Ellipsis)
                }
            }
            IconButton(onClick = onClose, enabled = !busy, modifier = Modifier.size(32.dp).testTag("$TAG.wait.close")) {
                Icon(
                    painterResource(R.drawable.ic_chat_close), stringResource(R.string.composer_wait_close), Modifier.size(IconSize.sm),
                    tint = muted,
                )
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            actions.forEachIndexed { index, action ->
                val label = waitLabel(action.label)
                AskOption(index, if (action.check) "✓ $label" else label, false, busy) { onAction(action) }
            }
        }
        Text(stringResource(R.string.composer_ask_keys), style = MaterialTheme.typography.labelSmall, color = muted)
    }
}

/**
 * composer.wait-done (web Composer.svelte `data-ask-pill` for a wait): over the composer, the thread's wait folded to a
 * pill (its icon, its title and "Responder"); a tap opens [ComposerWaitCard].
 */
@Composable
fun ComposerWaitPill(wait: Me.Wait, onOpen: () -> Unit) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val title = waitTitle(wait)
    Row(
        Modifier.clip(RoundedCornerShape(50)).border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(50))
            .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(50))
            .clickable(onClick = onOpen)
            .padding(horizontal = Spacing.md, vertical = Spacing.xs)
            .testTag("$TAG.wait.pill"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        WaitIcon(wait, 12.dp)
        Text(title, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(stringResource(R.string.composer_wait_reply), style = MaterialTheme.typography.labelMedium, color = muted)
    }
}

/**
 * "Pedido de ok" (decocms/chat#1660, web Composer.svelte `data-review-chip`): the thread's tasks of yours in review are
 * no card. A chip over the composer, beside the other pills: "<Agent> pede seu ok · <task>" for one, "N esperando você"
 * for two or more, with "Ver" (or "Próximo" after a tap, with more than one). A tap goes to the agent's message that
 * asks for the ok, scrolled to and lit as a #m link does ([onJump] with its id); each tap the next one, the oldest
 * first, round again after the last. You answer the agent there, in the conversation.
 */
@Composable
fun ComposerReviewChip(jumps: List<WaitDone.ReviewJump>, onJump: (Long) -> Unit) {
    val chip = WaitDone.reviewChip(jumps) ?: return
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    // Back to the first when the set of asks changes (web `jumpKey`).
    var at by remember(jumps.map { it.msg }) { mutableStateOf(0) }
    val title = when (chip) {
        is WaitDone.ReviewChip.Many -> pluralStringResource(R.plurals.composer_review_waiting, chip.count, chip.count)
        is WaitDone.ReviewChip.One -> {
            val who = chip.agent?.let { stringResource(R.string.composer_review_chip, it) } ?: stringResource(R.string.composer_review_chip_none)
            if (chip.task.isNotEmpty()) "$who · ${chip.task}" else who
        }
    }
    Row(
        Modifier.clip(RoundedCornerShape(50)).border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(50))
            .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(50))
            .clickable {
                val (msg, next) = WaitDone.jump(jumps, at) ?: return@clickable
                at = next
                onJump(msg)
            }
            .padding(horizontal = Spacing.md, vertical = Spacing.xs)
            .testTag("$TAG.review.chip"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        Icon(painterResource(R.drawable.ic_chat_check), null, Modifier.size(12.dp), tint = LocalContentColor.current)
        Text(title, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(
            stringResource(if (WaitDone.jumpHintNext(jumps, at)) R.string.composer_review_next else R.string.composer_review_see),
            style = MaterialTheme.typography.labelMedium, color = muted,
        )
    }
}

/** composer.wait-done (web Composer.svelte `data-done-undo`): "✓ Feito  Desfazer" over the composer for [WaitDone.UNDO_MS]. */
@Composable
fun DoneUndoRow(onUndo: () -> Unit) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        Modifier.testTag("$TAG.wait.undo"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        Icon(painterResource(R.drawable.ic_chat_check), null, Modifier.size(12.dp), tint = muted)
        Text(stringResource(R.string.composer_wait_done), style = MaterialTheme.typography.labelMedium, color = muted)
        Text(
            stringResource(R.string.composer_wait_undo),
            Modifier.clickable(onClick = onUndo).padding(Spacing.xxs).testTag("$TAG.wait.undoButton"),
            style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Medium,
        )
    }
}

private const val TAG = "composer.ask"
