package cx.deco.android.designsystem

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * The roles Material 3 fills with its baseline purple when a scheme leaves them out (sheets = surfaceContainerLow,
 * menus = surfaceContainer, dialogs = surfaceContainerHigh, a chosen segment = secondaryContainer, dividers =
 * outlineVariant). Dex saw lilac sheets and menus: every one of them must be one of the web's neutral greys.
 */
class ThemeTest {
    private fun neutral(c: Color) = abs(c.red - c.green) < 0.02f && abs(c.green - c.blue) < 0.02f

    @Test fun `surfaces menus and segments are neutral, light and dark`() {
        for (dark in listOf(false, true)) {
            val s = decoColorScheme(dark)
            val roles = mapOf(
                "surfaceContainerLowest" to s.surfaceContainerLowest,
                "surfaceContainerLow" to s.surfaceContainerLow,
                "surfaceContainer" to s.surfaceContainer,
                "surfaceContainerHigh" to s.surfaceContainerHigh,
                "surfaceContainerHighest" to s.surfaceContainerHighest,
                "surfaceDim" to s.surfaceDim,
                "surfaceBright" to s.surfaceBright,
                "secondaryContainer" to s.secondaryContainer,
                "onSecondaryContainer" to s.onSecondaryContainer,
                "secondary" to s.secondary,
                "tertiary" to s.tertiary,
                "primaryContainer" to s.primaryContainer,
                "outlineVariant" to s.outlineVariant,
                "inverseSurface" to s.inverseSurface,
                "surfaceTint" to s.surfaceTint,
            )
            roles.forEach { (name, color) -> assertTrue("${if (dark) "dark" else "light"} $name = $color", neutral(color)) }
        }
    }

    @Test fun `sheets and menus are the web's card and popover`() {
        assertTrue(decoColorScheme(false).surfaceContainerLow == DecoColors.Light.card)
        assertTrue(decoColorScheme(true).surfaceContainerLow == DecoColors.Dark.card)
        assertTrue(decoColorScheme(true).surfaceContainer == DecoColors.Dark.popover)
    }
}
