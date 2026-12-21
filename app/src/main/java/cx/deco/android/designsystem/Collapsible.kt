package cx.deco.android.designsystem

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.unit.IntSize

/**
 * ds.collapsible (decocms/chat `web/lib/studio/CollapsibleContent.svelte`, `tailwind.css` `--animate-collapsible-*`):
 * the content grows and shrinks in height over 200 ms `ease-out` and fades with it (`transition-opacity
 * duration-200`, web AgentFoot); with reduced motion it just appears. Its trigger's chevron turns over 300 ms on
 * `cubic-bezier(0.23, 1, 0.32, 1)` (web `duration-300`, the same curve as [Motion.EaseFlip]).
 */
object DecoCollapsible {
    const val DURATION = 200
    /** CSS `ease-out`. */
    val EaseOut = CubicBezierEasing(0f, 0f, 0.58f, 1f)
    const val CHEVRON = 300
}

@Composable
fun Collapsible(open: Boolean, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val reduced = rememberReducedMotion()
    val ms = if (reduced) 0 else DecoCollapsible.DURATION
    AnimatedVisibility(
        visible = open,
        modifier = modifier,
        enter = expandVertically(tween<IntSize>(ms, easing = DecoCollapsible.EaseOut)) + fadeIn(tween(ms)),
        exit = shrinkVertically(tween<IntSize>(ms, easing = DecoCollapsible.EaseOut)) + fadeOut(tween(ms)),
        label = "collapsible",
    ) { Column(content = content) }
}

/** The trigger's chevron: [closedDegrees] when closed, 0 when open, turning as the web's does. */
@Composable
fun Modifier.collapsibleChevron(open: Boolean, closedDegrees: Float = -90f): Modifier {
    val reduced = rememberReducedMotion()
    val angle by animateFloatAsState(
        if (open) 0f else closedDegrees,
        tween(if (reduced) 0 else DecoCollapsible.CHEVRON, easing = Motion.EaseFlip),
        label = "chevron",
    )
    return rotate(angle)
}
