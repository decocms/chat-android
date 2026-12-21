package cx.deco.android.designsystem

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.unit.dp

/**
 * ds.checkbox, ds.radio-group, ds.slider and the switch (decocms/chat `web/lib/studio/Checkbox.svelte`,
 * `RadioGroupItem.svelte`, `Slider.svelte`, `Switch.svelte`), with Material's parameters:
 * - checkbox: 16, `rounded-[4px]`, a 1.5 px `input` line; checked fills `primary` and draws the tick; 50 % disabled;
 * - radio: 16 round, the same line; checked fills `primary` with a 6 px `primary-foreground` dot;
 * - switch: 32 × 18, `primary` on / `foreground/15` off, a 14 px thumb sliding 14;
 * - slider: a 4 px `muted` track, the `primary` range, a 16 white thumb with `shadow-edge`.
 * The touch target stays 48; the focus ring is the web's.
 */
object DecoControls {
    val BOX = 16.dp
    val CHECK_RADIUS = 4.dp
    const val LINE = 1.5f
    val DOT = 6.dp
    val SWITCH_W = 32.dp
    val SWITCH_H = 18.dp
    val THUMB = 14.dp
    val TRACK = 4.dp
    val SLIDER_THUMB = 16.dp
    const val DISABLED_ALPHA = 0.5f

    @Composable
    internal fun line(): Color = if (decoDark()) DecoColors.Dark.input else DecoColors.Light.input

    @Composable
    internal fun on(): Color = if (decoDark()) DecoColors.Dark.primary else DecoColors.Light.primary

    @Composable
    internal fun onText(): Color = if (decoDark()) DecoColors.Dark.primaryForeground else DecoColors.Light.primaryForeground

    @Composable
    internal fun ring(): Color = if (decoDark()) DecoColors.Dark.ring else DecoColors.Light.ring
}

@Composable
private fun Modifier.focusRing(source: MutableInteractionSource, shape: androidx.compose.ui.graphics.Shape): Modifier {
    val focused by source.collectIsFocusedAsState()
    return if (focused) this.border(2.dp, DecoControls.ring(), shape) else this
}

@Composable
fun Checkbox(
    checked: Boolean,
    onCheckedChange: ((Boolean) -> Unit)?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    interactionSource: MutableInteractionSource? = null,
) {
    val source = interactionSource ?: remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(DecoControls.CHECK_RADIUS)
    val on = DecoControls.on()
    val line = DecoControls.line()
    val tick = DecoControls.onText()
    val drawn by animateFloatAsState(if (checked) 1f else 0f, tween(if (rememberReducedMotion()) 0 else 300), label = "tick")
    Box(
        modifier
            .then(if (onCheckedChange != null) Modifier.minimumInteractiveComponentSize().toggleable(checked, source, null, enabled, Role.Checkbox, onCheckedChange) else Modifier)
            .alpha(if (enabled) 1f else DecoControls.DISABLED_ALPHA),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(DecoControls.BOX).focusRing(source, shape).clip(shape).background(if (checked) on else Color.Transparent)) {
            if (!checked) drawRoundRect(line, cornerRadius = androidx.compose.ui.geometry.CornerRadius(DecoControls.CHECK_RADIUS.toPx()), style = Stroke(DecoControls.LINE.dp.toPx()))
            if (drawn > 0f) {
                val w = size.width
                val path = Path().apply { moveTo(w * 0.25f, w * 0.52f); lineTo(w * 0.43f, w * 0.7f); lineTo(w * 0.76f, w * 0.32f) }
                val measure = androidx.compose.ui.graphics.PathMeasure().apply { setPath(path, false) }
                val part = Path()
                measure.getSegment(0f, measure.length * drawn, part, true)
                drawPath(part, tick, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
        }
    }
}

@Composable
fun RadioButton(
    selected: Boolean,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    interactionSource: MutableInteractionSource? = null,
) {
    val source = interactionSource ?: remember { MutableInteractionSource() }
    val on = DecoControls.on()
    val line = DecoControls.line()
    val dot by animateFloatAsState(if (selected) 1f else 0f, tween(if (rememberReducedMotion()) 0 else 200), label = "dot")
    Box(
        modifier
            .then(if (onClick != null) Modifier.minimumInteractiveComponentSize().selectable(selected, source, null, enabled, Role.RadioButton, onClick) else Modifier)
            .alpha(if (enabled) 1f else DecoControls.DISABLED_ALPHA),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.size(DecoControls.BOX).focusRing(source, CircleShape).clip(CircleShape)
                .background(if (selected) on else Color.Transparent)
                .then(if (selected) Modifier else Modifier.border(DecoControls.LINE.dp, line, CircleShape)),
            contentAlignment = Alignment.Center,
        ) {
            Box(Modifier.size(DecoControls.DOT).scale(dot).clip(CircleShape).background(DecoControls.onText()))
        }
    }
}

@Composable
fun Switch(
    checked: Boolean,
    onCheckedChange: ((Boolean) -> Unit)?,
    modifier: Modifier = Modifier,
    @Suppress("UNUSED_PARAMETER") thumbContent: (@Composable () -> Unit)? = null,
    enabled: Boolean = true,
    interactionSource: MutableInteractionSource? = null,
) {
    val source = interactionSource ?: remember { MutableInteractionSource() }
    val dark = decoDark()
    val fg = if (dark) DecoColors.Dark.foreground else DecoColors.Light.foreground
    val track = if (checked) DecoControls.on() else fg.copy(alpha = 0.15f)
    val thumb = when {
        !dark -> DecoColors.Light.background
        checked -> DecoColors.Dark.primaryForeground
        else -> DecoColors.Dark.foreground
    }
    val x by animateDpAsState(if (checked) DecoControls.THUMB else 0.dp, tween(if (rememberReducedMotion()) 0 else 150), label = "thumb")
    Box(
        modifier
            .then(if (onCheckedChange != null) Modifier.minimumInteractiveComponentSize().toggleable(checked, source, null, enabled, Role.Switch, onCheckedChange) else Modifier)
            .alpha(if (enabled) 1f else DecoControls.DISABLED_ALPHA),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.width(DecoControls.SWITCH_W).height(DecoControls.SWITCH_H).focusRing(source, CircleShape)
                .clip(CircleShape).background(track).padding(2.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            Box(Modifier.offset(x = x).size(DecoControls.THUMB).decoShadow(Elevation.Level.Xs, CircleShape).clip(CircleShape).background(thumb))
        }
    }
}

@Composable
fun Slider(
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
    onValueChangeFinished: (() -> Unit)? = null,
) {
    var width by remember { mutableFloatStateOf(1f) }
    val thumbPx = with(LocalDensity.current) { DecoControls.SLIDER_THUMB.toPx() }
    val span = valueRange.endInclusive - valueRange.start
    val fraction = if (span > 0f) ((value - valueRange.start) / span).coerceIn(0f, 1f) else 0f
    fun at(x: Float) = valueRange.start + span * ((x - thumbPx / 2) / (width - thumbPx).coerceAtLeast(1f)).coerceIn(0f, 1f)
    val muted = if (decoDark()) DecoColors.Dark.muted else DecoColors.Light.muted
    val on = DecoControls.on()
    Box(
        modifier
            .fillMaxWidth()
            .minimumInteractiveComponentSize()
            .onSizeChanged { width = it.width.toFloat() }
            .alpha(if (enabled) 1f else DecoControls.DISABLED_ALPHA)
            .semantics {
                progressBarRangeInfo = ProgressBarRangeInfo(value, valueRange)
                if (!enabled) disabled()
                setProgress { onValueChange(it.coerceIn(valueRange)); onValueChangeFinished?.invoke(); true }
            }
            .then(
                if (!enabled) Modifier else Modifier
                    .pointerInput(valueRange) { detectTapGestures { onValueChange(at(it.x)); onValueChangeFinished?.invoke() } }
                    .pointerInput(valueRange) {
                        detectHorizontalDragGestures(onDragEnd = { onValueChangeFinished?.invoke() }) { change, _ -> onValueChange(at(change.position.x)) }
                    },
            ),
        contentAlignment = Alignment.CenterStart,
    ) {
        Canvas(Modifier.fillMaxWidth().height(DecoControls.TRACK)) {
            val r = androidx.compose.ui.geometry.CornerRadius(size.height / 2)
            drawRoundRect(muted, cornerRadius = r)
            drawRoundRect(on, size = size.copy(width = thumbPx / 2 + (size.width - thumbPx) * fraction), cornerRadius = r)
        }
        val offset = with(LocalDensity.current) { ((width - thumbPx) * fraction).toDp() }
        Box(
            Modifier.offset(x = offset).size(DecoControls.SLIDER_THUMB)
                .decoShadow(Elevation.Level.Edge, CircleShape).clip(CircleShape).background(Color.White),
        )
    }
}
