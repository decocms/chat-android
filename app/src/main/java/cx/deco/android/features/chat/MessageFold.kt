package cx.deco.android.features.chat

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.HorizontalAlignmentLine
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.ParentDataModifier
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import cx.deco.android.R
import cx.deco.android.core.A11y
import cx.deco.android.core.ui.IconSize
import cx.deco.android.core.ui.RoomLayout
import cx.deco.android.core.ui.TouchSize
import cx.deco.android.designsystem.Motion
import cx.deco.android.designsystem.rememberReducedMotion
import kotlin.math.roundToInt

/** The fold uses the measured rich body. No character count or text-only estimate. */
internal object MessageFoldGeometry {
    const val LIMIT_DP = 420

    fun viewportHeight(body: Int, cap: Int, progress: Float): Int {
        val closed = minOf(body, cap)
        return closed + ((body - closed) * progress.coerceIn(0f, 1f)).roundToInt()
    }

    fun fullyVisible(top: Int, height: Int, viewport: Int) = top >= 0 && top < viewport && height <= viewport - top
}

internal class MessageFoldState(initiallyExpanded: Boolean = false, latestReveal: Int = 0) {
    companion object {
        val Saver = listSaver<MessageFoldState, Any>(
            save = { listOf(it.expanded, it.revealed) },
            restore = { MessageFoldState(it[0] as Boolean, it[1] as Int) },
        )
    }

    var overflows by mutableStateOf(false)
    var expanded by mutableStateOf(initiallyExpanded)
        private set
    var revealed by mutableStateOf(latestReveal)
        private set

    fun toggle() {
        if (overflows) expanded = !expanded
    }

    fun reveal(request: Int) {
        expanded = true
        revealed = request
    }
}

/** A file or inline app can be measured before it is placed. Its controls wait until it fits in the viewport. */
internal class FoldAttachmentVisibility : ParentDataModifier {
    var visible by mutableStateOf(false)
    var placed by mutableStateOf(false)
    override fun Density.modifyParentData(parentData: Any?) = this@FoldAttachmentVisibility
}

internal val LocalFoldViewport = staticCompositionLocalOf<FoldBounds?> { null }

internal class FoldBounds {
    var top by mutableIntStateOf(Int.MIN_VALUE)
        private set
    var height by mutableIntStateOf(0)
        private set

    val modifier = Modifier.onGloballyPositioned { coordinates ->
        top = coordinates.positionInRoot().y.roundToInt()
        height = coordinates.size.height
    }

    fun visibleHeight(child: FoldBounds): Int {
        if (top == Int.MIN_VALUE || child.top == Int.MIN_VALUE) return 0
        return (height - (child.top - top)).coerceIn(0, child.height)
    }
}

/** For controls inside a card, check the control itself against the fold, rather than the whole card. */
@Composable
internal fun FoldControl(content: @Composable (Modifier, Boolean) -> Unit) {
    val viewport = LocalFoldViewport.current
    if (viewport == null) {
        content(Modifier, true)
        return
    }
    val bounds = remember { FoldBounds() }
    val enabled by remember(viewport, bounds) {
        derivedStateOf { bounds.height > 0 && viewport.visibleHeight(bounds) == bounds.height }
    }
    val accessibility = if (enabled) Modifier else Modifier.semantics { hideFromAccessibility() }
    content(bounds.modifier.then(accessibility), enabled)
}

private val NaturalHeight = HorizontalAlignmentLine(::maxOf)
private enum class FoldSlot { Body, Toggle }

/**
 * The viewport caps the first layout, including a message's first appearance in the timeline.
 * Its children keep their composition and are measured once. Unplaced children below the
 * viewport keep their state without participating in drawing, hit testing or accessibility.
 */
@Composable
internal fun MessageFold(
    id: Long,
    state: MessageFoldState,
    selecting: Boolean,
    revealRequest: Int,
    label: String,
    background: Color,
    folds: Boolean = true,
    content: @Composable () -> Unit,
) {
    val reveal = revealRequest != 0 && revealRequest != state.revealed
    val reduced = rememberReducedMotion()
    val progress = remember(state) { Animatable(if (state.expanded || reveal) 1f else 0f) }
    LaunchedEffect(state.expanded, reveal, revealRequest, reduced) {
        if (reveal) {
            // Deep links set the reveal before the list scrolls, including for a row not yet composed.
            progress.snapTo(1f)
            state.reveal(revealRequest)
        } else {
            val target = if (state.expanded) 1f else 0f
            if (reduced) progress.snapTo(target) else progress.animateTo(target, Motion.messageFold())
        }
    }
    val expansion = { if (reveal || reduced && state.expanded) 1f else if (reduced) 0f else progress.value }

    SubcomposeLayout(Modifier.fillMaxWidth()) { constraints ->
        val bodyConstraints = constraints.copy(minHeight = 0)
        // chat.message-app-embed: a message with an app never folds (web #1687, desktop #494).
        val cap = if (folds) minOf(MessageFoldGeometry.LIMIT_DP.dp.roundToPx(), constraints.maxHeight) else Int.MAX_VALUE
        val body = subcompose(FoldSlot.Body) {
            FoldViewport(cap, expansion, background, content)
        }.single().measure(bodyConstraints)
        val long = body[NaturalHeight] > cap
        state.overflows = long
        val toggle = if (long && !selecting) {
            subcompose(FoldSlot.Toggle) {
                Row(
                    Modifier.fillMaxWidth().heightIn(min = TouchSize.min)
                        .testTag(A11y.Chat.messageFold(id))
                        .clickable(onClickLabel = label, role = Role.Button, onClick = state::toggle),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    HorizontalDivider(Modifier.weight(1f))
                    Icon(
                        painterResource(R.drawable.ic_room_chevron_down),
                        contentDescription = label,
                        modifier = Modifier.size(IconSize.sm).rotate(180f * expansion()),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    HorizontalDivider(Modifier.weight(1f))
                }
            }.single().measure(bodyConstraints)
        } else null

        layout(body.width, (body.height + (toggle?.height ?: 0)).coerceIn(constraints.minHeight, constraints.maxHeight)) {
            body.placeRelative(0, 0)
            toggle?.placeRelative(0, body.height)
        }
    }
}

@Composable
private fun FoldViewport(
    cap: Int,
    expansion: () -> Float,
    background: Color,
    content: @Composable () -> Unit,
) {
    var overflow by remember { mutableStateOf(false) }
    val bounds = remember { FoldBounds() }
    Layout(
        modifier = bounds.modifier.clipToBounds().drawWithContent {
            drawContent()
            if (overflow && expansion() < 1f && size.height > 0f) {
                val fade = 56.dp.toPx().coerceAtMost(size.height)
                drawRect(
                    brush = Brush.verticalGradient(
                        colors = listOf(Color.Transparent, background.copy(alpha = 1f - expansion())),
                        startY = size.height - fade,
                        endY = size.height,
                    ),
                )
            }
        },
        content = { CompositionLocalProvider(LocalFoldViewport provides bounds, content = content) },
    ) { measurables, constraints ->
        val gap = RoomLayout.parts.roundToPx()
        val partConstraints = constraints.copy(minWidth = 0, minHeight = 0, maxHeight = Constraints.Infinity)
        val parts = measurables.map { it.measure(partConstraints) }
        val natural = parts.sumOf { it.height } + gap * (parts.size - 1).coerceAtLeast(0)
        val width = (parts.maxOfOrNull { it.width } ?: 0).coerceIn(constraints.minWidth, constraints.maxWidth)
        val height = MessageFoldGeometry.viewportHeight(natural, cap, expansion())
            .coerceIn(constraints.minHeight, constraints.maxHeight)
        overflow = natural > cap
        layout(width, height, mapOf(NaturalHeight to natural)) {
            var top = 0
            parts.forEachIndexed { index, part ->
                val placed = top < height
                (measurables[index].parentData as? FoldAttachmentVisibility)?.let { visibility ->
                    visibility.placed = placed
                    visibility.visible = MessageFoldGeometry.fullyVisible(top, part.height, height)
                }
                if (placed) part.placeRelative(0, top)
                top += part.height + gap
            }
        }
    }
}
