package cx.deco.android.designsystem

import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.interaction.FocusInteraction
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/**
 * ds.focus-ring (web `focus-visible:outline-2 outline-solid outline-ring outline-offset-2`, lib/studio and
 * lib/components/navRow.ts): every clickable of the app without an indication of its own (rows, tiles, links) shows
 * the web's ring when a keyboard or a switch focuses it, and the web's `hover:bg-accent` while pressed, instead of
 * Material's ripple. [DecoTheme] provides it as `LocalIndication`.
 */
class DecoIndication(private val ring: Color, private val pressed: Color) : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode = Node(interactionSource, ring, pressed)

    override fun equals(other: Any?) = other is DecoIndication && other.ring == ring && other.pressed == pressed
    override fun hashCode() = 31 * ring.hashCode() + pressed.hashCode()

    companion object {
        val WIDTH = 2.dp
        val RADIUS = 8.dp
    }

    private class Node(val source: InteractionSource, val ring: Color, val pressed: Color) : Modifier.Node(), DrawModifierNode {
        private var focused = 0
        private var presses = 0

        override fun onAttach() {
            coroutineScope.launch {
                source.interactions.collect { interaction ->
                    when (interaction) {
                        is FocusInteraction.Focus -> focused++
                        is FocusInteraction.Unfocus -> focused--
                        is PressInteraction.Press -> presses++
                        is PressInteraction.Release, is PressInteraction.Cancel -> presses--
                    }
                    invalidateDraw()
                }
            }
        }

        override fun ContentDrawScope.draw() {
            val r = CornerRadius(RADIUS.toPx())
            if (presses > 0) drawRoundRect(pressed, cornerRadius = r)
            drawContent()
            if (focused > 0) {
                val w = WIDTH.toPx()
                drawRoundRect(ring, topLeft = Offset(w / 2, w / 2), size = Size(size.width - w, size.height - w), cornerRadius = r, style = Stroke(w))
            }
        }
    }
}
