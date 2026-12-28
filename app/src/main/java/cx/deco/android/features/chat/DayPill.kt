package cx.deco.android.features.chat

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cx.deco.android.core.A11y
import cx.deco.android.core.ui.Radius
import cx.deco.android.core.ui.RelativeTime
import cx.deco.android.core.ui.Spacing
import cx.deco.android.designsystem.Atoms
import cx.deco.android.designsystem.Elevation
import cx.deco.android.designsystem.Motion
import cx.deco.android.designsystem.decoShadow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * chat.day-pill (web DayPill.svelte, desktop dayline.rs): while you scroll, a small pill at the top of the chat says the
 * day of the topmost message in view ([RelativeTime.pill]); it fades 5 s after the scroll stops. Not on a scroll you did
 * not make (the room opening at its end, a jump, a new line), not over a day divider that already says it, not in a
 * chat that does not scroll. It floats over the list: the rows do not move.
 */
object DayPill {
    /** The pill stays this long after your last scroll (dayline.rs HOLD). */
    const val HOLD_MS = 5_000L
    /** Fades: in as the web's `duration-150`, out as its `duration-400`. */
    const val FADE_IN_MS = Motion.FAST
    const val FADE_OUT_MS = 400
    /** The pill's line under the list's top edge (8 above it + half its 24), and its band (8 + 24 + 8). */
    val LINE = 20.dp
    val BAND = 40.dp

    /** One row in view: [offset] and [size] on the list's axis, from its bottom (the list is reversed). */
    data class Row(val offset: Int, val size: Int, val ts: Double?, val day: Boolean = false)

    /**
     * The time of the message the pill speaks for, or null when it hides. [top]: the list's top edge on the same axis
     * as [Row.offset] (`viewportEndOffset`). The message is the lowest one whose top is at or above the pill's line,
     * else the topmost; a day divider within the pill's band hides it (the divider already says the day).
     */
    fun at(rows: List<Row>, top: Int, line: Int, band: Int): Double? {
        if (rows.any { it.day && it.offset + it.size > top - band && it.offset < top }) return null
        val messages = rows.filter { it.ts != null && it.size > 0 }
        val reached = messages.filter { it.offset + it.size >= top - line }
        val row = reached.minByOrNull { it.offset } ?: messages.maxByOrNull { it.offset + it.size }
        return row?.ts
    }
}

/**
 * The pill over [listState]'s list (a reversed LazyColumn of [items]); put it in the Box that holds the list, which
 * already starts under the top bar and the status bar.
 */
@Composable
fun DayPillOverlay(listState: LazyListState, items: List<TimelineItem>, now: Long, modifier: Modifier = Modifier) {
    val rows by rememberUpdatedState(
        remember(items) {
            items.associate { item ->
                item.key to when (item) {
                    is TimelineItem.Day -> null
                    is TimelineItem.Line -> item.message.ts
                }
            }
        },
    )
    val density = LocalDensity.current
    val line = with(density) { DayPill.LINE.roundToPx() }
    val band = with(density) { DayPill.BAND.roundToPx() }
    val ts by remember(listState, line, band) {
        derivedStateOf {
            val info = listState.layoutInfo
            val shown = info.visibleItemsInfo.mapNotNull { item ->
                val key = item.key as? String ?: return@mapNotNull null
                if (!rows.containsKey(key)) return@mapNotNull null
                val at = rows[key]
                DayPill.Row(item.offset, item.size, at, day = at == null)
            }
            DayPill.at(shown, info.viewportEndOffset, line, band)
        }
    }
    var shown by remember { mutableStateOf(false) }
    // The last day it said stays on it while it fades over a divider.
    val said = remember { mutableStateOf("") }
    val current = ts?.let { RelativeTime.pill(it, now) }
    if (current != null) SideEffect { said.value = current }
    val label = current ?: said.value

    // Yours: a drag starts it; the scroll that follows (and its fling) keeps it; 5 s after it stops, it fades.
    LaunchedEffect(listState) {
        var yours = false
        launch {
            listState.interactionSource.interactions.collect {
                if (it is DragInteraction.Start) {
                    yours = true
                    if (listState.canScrollForward || listState.canScrollBackward) shown = true
                }
            }
        }
        snapshotFlow { listState.isScrollInProgress }.collectLatest { moving ->
            if (!yours) return@collectLatest
            if (moving) {
                if (listState.canScrollForward || listState.canScrollBackward) shown = true
            } else {
                delay(DayPill.HOLD_MS)
                shown = false
                yours = false
            }
        }
    }

    Box(modifier.fillMaxWidth().padding(top = Spacing.md, start = Spacing.xl, end = Spacing.xl), contentAlignment = Alignment.TopCenter) {
        AnimatedVisibility(
            visible = shown && ts != null && label.isNotEmpty(),
            enter = fadeIn(tween(DayPill.FADE_IN_MS)),
            exit = fadeOut(tween(DayPill.FADE_OUT_MS)),
        ) {
            // The day divider's text (labelMedium, muted) in the web's pill: the chat's background, a pill, the edge.
            Surface(
                Modifier.decoShadow(Elevation.Level.Edge, Radius.pill).testTag(A11y.Chat.DAY_PILL),
                shape = Radius.pill,
                color = MaterialTheme.colorScheme.background,
                contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            ) {
                Box(Modifier.defaultMinSize(minHeight = Atoms.CHIP_HEIGHT).padding(horizontal = Spacing.lg), contentAlignment = Alignment.Center) {
                    Text(
                        label,
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}
