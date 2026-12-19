package cx.deco.android.features.chat

import android.view.KeyEvent as AndroidKeyEvent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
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
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cx.deco.android.R
import cx.deco.android.core.chat.ComposerAsks
import cx.deco.android.core.chat.Message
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
 * you in this thread ([asks], oldest first), in the composer's place. The first one shows; its options are numbered:
 * a tap, or 1–9 on a hardware keyboard, sends it at once (one question, no confirmation, #718) as your reply to it.
 * A multi-select toggles its options and sends them joined with " · " (Enviar). "Outra coisa…" (the last option)
 * hands the turn to the composer, whose draft then answers the question ([ComposerAskPill]). × (or Esc) closes every
 * question on screen without an answer (`ask.dismiss`). While an answer goes out, options, × and Esc wait.
 * Not here yet: the web's slider for several questions (←/→, Revisar, Enviar tudo) and "Aprovar sempre para <host>".
 */
@Composable
fun ComposerAskCard(model: ChatModel, ui: ChatUi, asks: List<Message>) {
    val ask = asks.firstOrNull() ?: return
    val view = remember(ask.id, ask.text) { ComposerAsks.askView(ask) }
    val choices = remember(ask.id, ask.choices) { ComposerAsks.choicesOf(ask.choices) } ?: return
    var picked by remember(ask.id) { mutableStateOf(emptyList<Int>()) }
    val busy = ui.askBusy
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val label = stringResource(R.string.composer_ask_label)
    val focus = remember { FocusRequester() }
    LaunchedEffect(ask.id) { runCatching { focus.requestFocus() } }
    val other = choices.options.size

    fun choose(index: Int) {
        if (busy) return
        when {
            index == other -> model.typeAskAnswer(ask)
            index !in choices.options.indices -> Unit
            choices.multi -> picked = if (index in picked) picked - index else picked + index
            else -> model.answerAsk(ask, choices.options[index])
        }
    }
    fun confirmMulti() {
        if (!busy && picked.isNotEmpty()) model.answerAsk(ask, ComposerAsks.answerText(choices, picked, ""))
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
                when {
                    event.key == Key.Escape -> { model.dismissAsks(asks.map { it.id }); true }
                    code in AndroidKeyEvent.KEYCODE_1..AndroidKeyEvent.KEYCODE_9 && code - AndroidKeyEvent.KEYCODE_1 <= other -> {
                        choose(code - AndroidKeyEvent.KEYCODE_1); true
                    }
                    (event.key == Key.Enter || event.key == Key.NumPadEnter) && choices.multi -> { confirmMulti(); true }
                    else -> false
                }
            }
            .semantics { contentDescription = label }
            .testTag(TAG)
            .padding(Spacing.md),
        verticalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                askTitle(view), Modifier.weight(1f), style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            if (asks.size > 1) {
                // Several wait: how many (web Composer.svelte's pill count); the slider is not here yet.
                Text("${asks.size}", Modifier.padding(horizontal = Spacing.xs), style = MaterialTheme.typography.labelMedium, color = muted)
            }
            IconButton(onClick = { model.dismissAsks(asks.map { it.id }) }, enabled = !busy, modifier = Modifier.size(32.dp).testTag("$TAG.close")) {
                Icon(painterResource(R.drawable.ic_chat_close), stringResource(R.string.composer_ask_close), Modifier.size(IconSize.sm), tint = muted)
            }
        }
        if (view.body.isNotEmpty()) {
            Box(Modifier.heightIn(max = 220.dp).verticalScroll(rememberScrollState())) { MarkdownText(view.body) }
        }
        Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            for (index in 0..other) {
                val on = index in picked
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 44.dp).clip(Radius.controlShape)
                        .background(if (on) MaterialTheme.colorScheme.primary.copy(alpha = 0.1f) else MaterialTheme.colorScheme.background)
                        .border(1.dp, if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.background, Radius.controlShape)
                        .clickable(enabled = !busy) { choose(index) }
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
                    Text(
                        if (index == other) stringResource(R.string.composer_ask_other) else optionLabel(choices.options[index]),
                        Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.composer_ask_keys), Modifier.weight(1f), style = MaterialTheme.typography.labelSmall, color = muted)
            if (choices.multi) {
                Button(onClick = ::confirmMulti, enabled = !busy && picked.isNotEmpty(), modifier = Modifier.testTag("$TAG.send")) {
                    Text(stringResource(R.string.chat_send))
                }
            }
        }
        if (busy) Text(stringResource(R.string.composer_ask_sending), style = MaterialTheme.typography.labelSmall, color = muted)
        ui.askError?.let {
            Text(
                stringResource(if (it == ChatUi.AskError.Close) R.string.composer_ask_close_failed else R.string.composer_ask_send_failed),
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error,
            )
        }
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

private const val TAG = "composer.ask"
