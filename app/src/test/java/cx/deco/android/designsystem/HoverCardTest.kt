package cx.deco.android.designsystem

import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Test

/** ds.hover-card: the values of web lib/components/HoverCard.svelte and studio/TooltipContent.svelte. */
class HoverCardTest {
    @Test fun mirrorsWebClasses() {
        assertEquals(100L, HoverCards.DELAY_MS) // delay = 100
        assertEquals(8.dp, HoverCards.SIDE_OFFSET) // sideOffset={8}
        assertEquals(8.dp, HoverCards.COLLISION) // collisionPadding={8}
        assertEquals(256.dp, HoverCards.WIDTH) // w-64
        assertEquals(16.dp, HoverCards.RADIUS) // rounded-surface
        assertEquals(12.dp, HoverCards.PADDING_X) // px-3
        assertEquals(10.dp, HoverCards.PADDING_Y) // py-2.5
        assertEquals(10.dp, HoverCards.GAP) // space-y-2.5
        assertEquals(10.dp, HoverCards.TIP_RADIUS) // rounded-lg
        assertEquals(8.dp, HoverCards.TIP_PADDING_X) // px-2
        assertEquals(4.dp, HoverCards.TIP_PADDING_Y) // py-1
    }

    private val window = IntSize(400, 800)
    private val popup = IntSize(200, 100)

    @Test fun topSitsAboveCentredAndFlipsWhenNoRoom() {
        val anchor = IntRect(100, 300, 200, 340)
        assertEquals(IntOffset(50, 192), HoverCards.place(anchor, window, popup, HoverCards.Side.Top, 8, 8))
        val high = IntRect(100, 20, 200, 60)
        assertEquals(IntOffset(50, 68), HoverCards.place(high, window, popup, HoverCards.Side.Top, 8, 8))
    }

    @Test fun staysInsideTheWindow() {
        val edge = IntRect(360, 300, 400, 340)
        assertEquals(192, HoverCards.place(edge, window, popup, HoverCards.Side.Top, 8, 8).x)
        val low = IntRect(0, 750, 40, 790)
        assertEquals(642, HoverCards.place(low, window, popup, HoverCards.Side.Bottom, 8, 8).y)
    }
}
