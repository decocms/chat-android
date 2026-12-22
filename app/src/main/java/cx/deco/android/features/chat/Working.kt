package cx.deco.android.features.chat

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cx.deco.android.R
import cx.deco.android.core.A11y
import cx.deco.android.core.chat.Ack
import cx.deco.android.core.ui.Radius
import cx.deco.android.core.ui.RoomLayout
import cx.deco.android.core.ui.Spacing
import cx.deco.android.core.ui.glyph
import cx.deco.android.designsystem.AgentColors
import cx.deco.android.designsystem.AgentKind
import cx.deco.android.designsystem.rememberReducedMotion
import cx.deco.android.features.docs.TaskDoing

/**
 * chat.thinking as the web's working card (Chat.svelte `data-chat-working`, room-shell.phone-layout): the last thing
 * in the chat, right above the composer; 12 at the sides, 16 above, corner 16, 16 × 12 inside, in the agent's
 * colour. A 32 square per kind of agent, "Claude de Ana está trabalhando nisso" (or, with a task in [doing], "está
 * fazendo: <tarefa> · k de n"), and ✻ turning at the end.
 */
@Composable
fun WorkingCard(working: List<Ack>, names: List<String>, doing: TaskDoing.Now? = null) {
    if (working.isEmpty()) return
    val dark = MaterialTheme.colorScheme.background.let { 0.2126f * it.red + 0.7152f * it.green + 0.0722f * it.blue } < 0.5f
    val kinds = working.map { AgentKind.of(it.who) }.distinct().take(3)
    val tile = AgentColors.tile(kinds.first(), dark)
    val on = AgentColors.onTile(kinds.first(), dark)
    val who = names.joinToString(", ")
    // The task in doing (thread 99c40a62): "… está fazendo: <tarefa> · 2 de 5", the title semibold, its place lighter.
    val text: AnnotatedString = if (doing != null) {
        val lead = stringResource(if (names.size == 1) R.string.chat_doing_one else R.string.chat_doing_many, who)
        val place = stringResource(R.string.chat_doing_place, doing.k, doing.n)
        buildAnnotatedString {
            append(lead)
            append(" ")
            withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(doing.task.title) }
            withStyle(SpanStyle(fontWeight = FontWeight.Normal, color = on.copy(alpha = 0.8f))) { append(" · $place") }
        }
    } else {
        AnnotatedString(if (names.size == 1) stringResource(R.string.chat_working_one, who) else stringResource(R.string.chat_working_many, who))
    }
    Row(
        Modifier.fillMaxWidth()
            .padding(start = RoomLayout.composerSide, end = RoomLayout.composerSide, top = Spacing.xl, bottom = Spacing.lg)
            .background(tile, Radius.surfaceShape)
            .padding(horizontal = Spacing.xl, vertical = Spacing.lg)
            .semantics(mergeDescendants = true) { contentDescription = text.text }
            .testTag(A11y.Interactive.WORKERS),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.lg),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            for (kind in kinds) {
                Box(
                    Modifier.size(32.dp).background(on.copy(alpha = 0.15f), RoundedCornerShape(Radius.control)),
                    contentAlignment = Alignment.Center,
                ) { Text("✻", color = on, style = glyph(15.sp), fontWeight = FontWeight.Bold) }
            }
        }
        Text(text, Modifier.weight(1f), color = on, style = MaterialTheme.typography.labelLarge)
        Spinner(on)
    }
}

/** The ✻ that turns while they work; still with reduced motion. */
@Composable
internal fun Spinner(color: androidx.compose.ui.graphics.Color, size: Int = 18) {
    val reduced = rememberReducedMotion()
    val angle = if (reduced) {
        0f
    } else {
        val turning = rememberInfiniteTransition(label = "working")
        val value by turning.animateFloat(0f, 360f, infiniteRepeatable(tween(2_400, easing = LinearEasing), RepeatMode.Restart), label = "turn")
        value
    }
    Text("✻", Modifier.rotate(angle), color = color, style = glyph(size.sp), fontWeight = FontWeight.Bold)
}
