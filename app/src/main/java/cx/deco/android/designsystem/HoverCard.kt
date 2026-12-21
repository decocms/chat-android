package cx.deco.android.designsystem

import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import kotlinx.coroutines.delay

/**
 * ds.hover-card (decocms/chat `web/lib/components/HoverCard.svelte`, `TapTooltip.svelte`): details on a surface that
 * opens when a mouse rests on the trigger ([HoverCards.DELAY_MS], or the caller's), on keyboard focus, and that a tap
 * toggles on a touch screen (where a tooltip alone never opens). It closes when the mouse leaves, on a tap outside or
 * Back. The trigger still does what it does: [HoverCard] hands it the [Modifier] that wires this.
 */
object HoverCards {
    /** HoverCard `delay = 100`. */
    const val DELAY_MS = 100L
    /** `sideOffset={8}`, `collisionPadding={8}`. */
    val SIDE_OFFSET = 8.dp
    val COLLISION = 8.dp
    /** The card: `w-64 rounded-surface px-3 py-2.5 text-xs leading-4 space-y-2.5`, popover with `shadow-edge-raised`. */
    val WIDTH = 256.dp
    val RADIUS = 16.dp
    val PADDING_X = 12.dp
    val PADDING_Y = 10.dp
    val GAP = 10.dp
    /** The tooltip (TooltipContent): `rounded-lg px-2 py-1 text-xs font-medium`, foreground on background. */
    val TIP_RADIUS = 10.dp
    val TIP_PADDING_X = 8.dp
    val TIP_PADDING_Y = 4.dp

    enum class Side { Top, Bottom }

    /** Where the card goes: on [side] of the anchor, [gap] away, inside the window with [margin]; flips when it does not fit. */
    fun place(anchor: IntRect, window: IntSize, popup: IntSize, side: Side, gap: Int, margin: Int): IntOffset {
        val above = anchor.top - gap - popup.height
        val below = anchor.bottom + gap
        val y = when (side) {
            Side.Top -> if (above >= margin) above else below
            Side.Bottom -> if (below + popup.height <= window.height - margin) below else above
        }
        val x = (anchor.left + anchor.width / 2 - popup.width / 2).coerceIn(margin, (window.width - margin - popup.width).coerceAtLeast(margin))
        return IntOffset(x, y.coerceAtLeast(margin))
    }
}

@Composable
private fun Floating(
    side: HoverCards.Side,
    onDismiss: () -> Unit,
    content: @Composable () -> Unit,
) {
    val density = LocalDensity.current
    val gap = with(density) { HoverCards.SIDE_OFFSET.roundToPx() }
    val margin = with(density) { HoverCards.COLLISION.roundToPx() }
    val provider = remember(side, gap, margin) {
        object : PopupPositionProvider {
            override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize) =
                HoverCards.place(anchorBounds, windowSize, popupContentSize, side, gap, margin)
        }
    }
    Popup(popupPositionProvider = provider, onDismissRequest = onDismiss, properties = PopupProperties(focusable = false)) { content() }
}

/** The open/close wiring shared by [HoverCard] and [TapTooltip]. */
@Composable
private fun rememberHover(delayMs: Long): Pair<Boolean, Pair<Modifier, () -> Unit>> {
    var hovered by remember { mutableStateOf(false) }
    var pinned by remember { mutableStateOf(false) }
    var open by remember { mutableStateOf(false) }
    // A tap on the trigger while it is open first dismisses it (a tap outside the popup): that tap must not reopen it.
    var closedAt by remember { mutableStateOf(0L) }
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    LaunchedEffect(hovered, focused, pinned) {
        if (pinned || focused) { open = true; return@LaunchedEffect }
        if (hovered) { delay(delayMs); open = true } else open = false
    }
    val modifier = Modifier
        .pointerInput(Unit) {
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent()
                    val change = event.changes.firstOrNull() ?: continue
                    when {
                        change.type == PointerType.Mouse && event.type == PointerEventType.Enter -> hovered = true
                        change.type == PointerType.Mouse && event.type == PointerEventType.Exit -> hovered = false
                        // A tap toggles it on a touch screen; the trigger's own tap still runs (the event is not consumed).
                        change.type == PointerType.Touch && event.type == PointerEventType.Release ->
                            if (System.currentTimeMillis() - closedAt > 300) pinned = !pinned
                    }
                }
            }
        }
        .focusable(interactionSource = source)
    return open to (modifier to { pinned = false; hovered = false; open = false; closedAt = System.currentTimeMillis() })
}

/** web `<HoverCard>`: [trigger] gets the modifier to put on its element; [content] is the card. */
@Composable
fun HoverCard(
    trigger: @Composable (Modifier) -> Unit,
    modifier: Modifier = Modifier,
    side: HoverCards.Side = HoverCards.Side.Top,
    delayMs: Long = HoverCards.DELAY_MS,
    width: Dp = HoverCards.WIDTH,
    content: @Composable () -> Unit,
) {
    val (open, wiring) = rememberHover(delayMs)
    val (wire, close) = wiring
    Box(modifier) {
        trigger(wire)
        if (open) {
            Floating(side, close) {
                val shape = RoundedCornerShape(HoverCards.RADIUS)
                Column(
                    Modifier.widthIn(max = width).decoShadow(Elevation.Level.EdgeRaised, shape).clip(shape)
                        .background(MaterialTheme.colorScheme.surfaceContainer)
                        .padding(horizontal = HoverCards.PADDING_X, vertical = HoverCards.PADDING_Y),
                    verticalArrangement = Arrangement.spacedBy(HoverCards.GAP),
                ) {
                    CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
                        ProvideTextStyle(MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Normal, lineHeight = 16.sp)) { content() }
                    }
                }
            }
        }
    }
}

/** web `<TapTooltip>`: a label in the tooltip's ink, on hover, focus or a tap. */
@Composable
fun TapTooltip(
    label: String,
    trigger: @Composable (Modifier) -> Unit,
    modifier: Modifier = Modifier,
    side: HoverCards.Side = HoverCards.Side.Top,
) {
    val (open, wiring) = rememberHover(HoverCards.DELAY_MS)
    val (wire, close) = wiring
    Box(modifier) {
        trigger(wire)
        if (open) {
            Floating(side, close) {
                Text(
                    label,
                    Modifier.clip(RoundedCornerShape(HoverCards.TIP_RADIUS)).background(MaterialTheme.colorScheme.onSurface)
                        .padding(horizontal = HoverCards.TIP_PADDING_X, vertical = HoverCards.TIP_PADDING_Y),
                    color = MaterialTheme.colorScheme.background,
                    style = MaterialTheme.typography.labelMedium,
                )
            }
        }
    }
}
