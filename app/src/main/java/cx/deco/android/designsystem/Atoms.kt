package cx.deco.android.designsystem

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** The web's atoms that are not buttons (decocms/chat `web/lib/studio/`): spinner, skeleton, chip. */
object Atoms {
    /** spinner.ts `size-7` (default); a sized modifier wins. */
    val SPINNER = 28.dp
    /** Spinner.svelte: the ring is 9.08 of its 100 box; the arc runs from -100° to -20° (its second path), 20 % track. */
    const val SPINNER_STROKE = 0.0908f
    const val SPINNER_TRACK_ALPHA = 0.2f
    const val SPINNER_ARC_START = -100f
    const val SPINNER_ARC_SWEEP = 80f
    /** `animate-spin`: one turn a second; 1.5 s under reduced motion (it carries information, so it never stops). */
    const val SPIN_MS = 1000
    const val SPIN_REDUCED_MS = 1500
    /** `animate-pulse`: opacity 1 → .5 → 1 in 2 s, cubic-bezier(0.4, 0, 0.6, 1). */
    const val PULSE_MS = 2000
    val PULSE_EASING = CubicBezierEasing(0.4f, 0f, 0.6f, 1f)
    /** Skeleton.svelte `rounded-md`. */
    val SKELETON_RADIUS = 8.dp
    /** chip.ts `sm`: h-6 px-2 gap-1.5 text-xs, muted text, the card with its edge. */
    val CHIP_HEIGHT = 24.dp
    val CHIP_PADDING = 8.dp
}

/**
 * ds.spinner (web Spinner.svelte): the one spinner, a 20 % ring and its arc in the colour of the text around it. Same
 * parameters as Material's; [strokeWidth] is kept for callers, the ring's thickness follows its size as on the web.
 */
@Composable
fun CircularProgressIndicator(
    modifier: Modifier = Modifier,
    color: Color = LocalContentColor.current,
    @Suppress("UNUSED_PARAMETER") strokeWidth: Dp = 0.dp,
) {
    val reduced = rememberReducedMotion()
    val turn by rememberInfiniteTransition(label = "spin").animateFloat(
        0f, 360f,
        infiniteRepeatable(tween(if (reduced) Atoms.SPIN_REDUCED_MS else Atoms.SPIN_MS, easing = LinearEasing)),
        label = "turn",
    )
    Canvas(modifier.size(Atoms.SPINNER).semantics { progressBarRangeInfo = ProgressBarRangeInfo.Indeterminate }.rotate(turn)) {
        val stroke = size.minDimension * Atoms.SPINNER_STROKE
        val inset = stroke / 2
        val arc = Size(size.minDimension - stroke, size.minDimension - stroke)
        drawArc(color.copy(alpha = color.alpha * Atoms.SPINNER_TRACK_ALPHA), 0f, 360f, false, Offset(inset, inset), arc, style = Stroke(stroke))
        drawArc(color, Atoms.SPINNER_ARC_START, Atoms.SPINNER_ARC_SWEEP, false, Offset(inset, inset), arc, style = Stroke(stroke, cap = StrokeCap.Round))
    }
}

/** ds.skeleton (web Skeleton.svelte): `bg-secondary-hover animate-pulse`; still under reduced motion. */
@Composable
fun skeletonColor(): Color {
    val base = if (decoDark()) DecoColors.Dark.secondaryHover else DecoColors.Light.secondaryHover
    if (rememberReducedMotion()) return base
    val alpha by rememberInfiniteTransition(label = "pulse").animateFloat(
        1f, 0.5f,
        infiniteRepeatable(tween(Atoms.PULSE_MS / 2, easing = Atoms.PULSE_EASING), RepeatMode.Reverse),
        label = "alpha",
    )
    return base.copy(alpha = alpha)
}

/** One web chip (chip.ts `sm`): the card with `shadow-edge`, a pill, muted text-xs; chosen = accent, foreground. */
@Composable
private fun DecoChip(
    selected: Boolean,
    onClick: () -> Unit,
    label: @Composable () -> Unit,
    modifier: Modifier,
    enabled: Boolean,
    leadingIcon: (@Composable () -> Unit)?,
    trailingIcon: (@Composable () -> Unit)?,
) {
    val dark = decoDark()
    val fill = when {
        selected -> if (dark) DecoColors.Dark.accent else DecoColors.Light.accent
        else -> if (dark) DecoColors.Dark.card else DecoColors.Light.card
    }
    val text = if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
    Surface(
        onClick = onClick,
        modifier = modifier.decoShadow(Elevation.Level.Edge, CircleShape).alpha(if (enabled) 1f else DecoButton.DISABLED_ALPHA),
        enabled = enabled,
        shape = CircleShape,
        color = fill,
        contentColor = text,
    ) {
        CompositionLocalProvider(LocalContentColor provides text) {
            ProvideTextStyle(MaterialTheme.typography.labelMedium) {
                Row(
                    Modifier.defaultMinSize(minHeight = Atoms.CHIP_HEIGHT).padding(horizontal = Atoms.CHIP_PADDING),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    leadingIcon?.invoke()
                    label()
                    trailingIcon?.invoke()
                }
            }
        }
    }
}

/** ds.chip: Material's FilterChip parameters, the web's chip. */
@Composable
fun FilterChip(
    selected: Boolean,
    onClick: () -> Unit,
    label: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    leadingIcon: (@Composable () -> Unit)? = null,
    trailingIcon: (@Composable () -> Unit)? = null,
) = DecoChip(selected, onClick, label, modifier, enabled, leadingIcon, trailingIcon)

/** ds.chip: Material's InputChip parameters, the web's chip. */
@Composable
fun InputChip(
    selected: Boolean,
    onClick: () -> Unit,
    label: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    leadingIcon: (@Composable () -> Unit)? = null,
    avatar: (@Composable () -> Unit)? = null,
    trailingIcon: (@Composable () -> Unit)? = null,
) = DecoChip(selected, onClick, label, modifier, enabled, avatar ?: leadingIcon, trailingIcon)

/** ds.chip: Material's AssistChip parameters, the web's chip. */
@Composable
fun AssistChip(
    onClick: () -> Unit,
    label: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    leadingIcon: (@Composable () -> Unit)? = null,
    trailingIcon: (@Composable () -> Unit)? = null,
) = DecoChip(false, onClick, label, modifier, enabled, leadingIcon, trailingIcon)
