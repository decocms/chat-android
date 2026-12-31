package cx.deco.android.features.agents

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cx.deco.android.R
import cx.deco.android.core.A11y
import cx.deco.android.core.ui.Radius
import cx.deco.android.core.ui.Spacing
import cx.deco.android.designsystem.AgentColors
import cx.deco.android.designsystem.AgentKind
import cx.deco.android.designsystem.DecoColors
import cx.deco.android.designsystem.DecoFonts
import cx.deco.android.designsystem.rememberReducedMotion
import kotlinx.coroutines.delay

/**
 * How to use the prompt, as a looping film (web AgentTutorial.svelte): a terminal opens Claude Code, the prompt is typed,
 * then it connects. Dark in both themes, as a terminal is, and always one size. With animations off it is the last
 * picture, still.
 */
@Composable
internal fun AgentTutorial(prompt: String) {
    val still = rememberReducedMotion()
    var ms by remember(prompt) { mutableLongStateOf(0L) }
    LaunchedEffect(prompt, still) {
        if (still) return@LaunchedEffect
        val start = System.nanoTime()
        while (true) {
            delay(TICK_MS)
            ms = (System.nanoTime() - start) / 1_000_000 % Tutorial.length(prompt)
        }
    }
    val frame = Tutorial.frame(if (still) Tutorial.length(prompt) - 1 else ms, prompt)
    val says = stringResource(R.string.agents_add_tutorial)
    val claude = AgentColors.name(AgentKind.CLAUDE, dark = true)
    Column(
        Modifier.fillMaxWidth().height(208.dp).clip(Radius.cardShape).background(DecoColors.Dark.background)
            .testTag(A11y.Agents.TUTORIAL).clearAndSetSemantics { contentDescription = says; role = Role.Image },
    ) {
        Row(
            Modifier.fillMaxWidth().height(24.dp).background(DecoColors.Dark.muted).padding(horizontal = Spacing.md),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
        ) {
            repeat(3) { Box(Modifier.size(8.dp).background(DecoColors.Dark.mutedForeground.copy(alpha = 0.4f), CircleShape)) }
            Line(if (frame.opened) "Claude Code" else "Terminal", DecoColors.Dark.mutedForeground)
        }
        Column(Modifier.fillMaxWidth().weight(1f).padding(horizontal = Spacing.lg, vertical = Spacing.md)) {
            if (!frame.opened) {
                Typed("~ $", frame.command, caret = true)
            } else {
                Line("✻ Claude Code", claude)
                val box = RoundedCornerShape(Radius.sm)
                Box(
                    Modifier.fillMaxWidth().padding(vertical = Spacing.sm).clip(box)
                        .then(if (frame.sent) Modifier.background(DecoColors.Dark.muted) else Modifier.border(1.dp, DecoColors.Dark.border, box))
                        .padding(horizontal = Spacing.md, vertical = Spacing.xs),
                ) { Typed(">", frame.typed, caret = !frame.sent) }
                if (frame.lines > 0) Line("✻ " + stringResource(R.string.agents_tut_connecting), claude)
                if (frame.lines > 1) Line("✻ " + stringResource(R.string.agents_tut_allow), claude)
                if (frame.lines > 2) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                        Icon(painterResource(R.drawable.ic_check), contentDescription = null, tint = DecoColors.brandLime, modifier = Modifier.size(14.dp))
                        Line(stringResource(R.string.agents_tut_done), DecoColors.brandLime)
                    }
                }
            }
        }
    }
}

private val MONO = TextStyle(fontFamily = DecoFonts.mono, fontSize = 12.sp, lineHeight = 18.sp)

@Composable
private fun Line(text: String, color: Color) = Text(text, style = MONO, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)

@Composable
private fun Typed(mark: String, text: String, caret: Boolean) = Text(
    buildAnnotatedString {
        withStyle(SpanStyle(color = DecoColors.Dark.mutedForeground)) { append("$mark ") }
        append(text)
        if (caret) append("▍")
    },
    style = MONO,
    color = DecoColors.Dark.foreground,
    maxLines = 4,
    overflow = TextOverflow.Ellipsis,
)

private const val TICK_MS = 50L
