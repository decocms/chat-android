package cx.deco.android.designsystem

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** ds.button, ds.icon-button: decocms/chat web/lib/studio/button.ts. */
class DecoButtonTest {
    @Test fun sizesAreTheWebs() {
        // h-6 px-2.5, h-7 px-3, h-8 px-3.5, h-10 px-4.5, h-12 px-6; icon size-8.
        assertEquals(
            listOf(24.dp to 10.dp, 28.dp to 12.dp, 32.dp to 14.dp, 40.dp to 18.dp, 48.dp to 24.dp),
            DecoButton.Size.entries.map { it.height to it.padding },
        )
        assertEquals(32.dp, DecoButton.ICON)
        assertEquals(0.4f, DecoButton.DISABLED_ALPHA)
    }

    @Test fun defaultIsPrimaryAndAStepDarkerPressed() {
        val light = DecoButton.paint(DecoButton.Variant.Default, dark = false)
        assertEquals(DecoColors.Light.primary, light.fill)
        assertEquals(DecoColors.Light.primaryHover, light.pressed)
        assertEquals(DecoColors.Light.primaryForeground, light.content)
        assertEquals(DecoColors.Dark.primaryHover, DecoButton.paint(DecoButton.Variant.Default, dark = true).pressed)
    }

    @Test fun outlineIsTheCardWithTheEdge() {
        val light = DecoButton.paint(DecoButton.Variant.Outline, dark = false)
        assertEquals(DecoColors.Light.card, light.fill)
        assertEquals(DecoColors.Light.accent, light.pressed)
        assertTrue(light.edge)
        // --vb-studio-outline-hover-background is the input in dark.
        assertEquals(DecoColors.Dark.input, DecoButton.paint(DecoButton.Variant.Outline, dark = true).pressed)
    }

    @Test fun ghostAndSecondary() {
        assertEquals(Color.Transparent, DecoButton.paint(DecoButton.Variant.Ghost, false).fill)
        assertEquals(DecoColors.Light.accent, DecoButton.paint(DecoButton.Variant.Ghost, false).pressed)
        assertEquals(DecoColors.Light.secondaryHover, DecoButton.paint(DecoButton.Variant.Secondary, false).pressed)
        assertEquals(DecoColors.Dark.destructive.copy(alpha = 0.7f), DecoButton.paint(DecoButton.Variant.Destructive, true).fill)
    }
}
