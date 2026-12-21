package cx.deco.android.designsystem

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cx.deco.android.core.ui.Radius
import cx.deco.android.core.ui.Spacing
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * ds.color, ds.radius, ds.spacing, ds.typography, ds.fonts, ds.elevation: the app's tokens are the web's
 * (decocms/chat web/styles/tailwind.css). The dark values are the web's oklch converted to sRGB
 * (the same conversion as the browser's, rounded to 8 bits).
 */
class DesignTokensTest {
    private fun hex(c: Color) = "%08X".format(c.value.toLong().ushr(32).toInt())

    @Test fun lightColorsAreTheWebs() {
        val web = mapOf(
            DecoColors.Light.background to "FFFEFDFB", DecoColors.Light.card to "FFFFFFFD", DecoColors.Light.popover to "FFFFFFFD",
            DecoColors.Light.muted to "FFF5F4F2", DecoColors.Light.mutedForeground to "FF676664", DecoColors.Light.accent to "FFF5F4F2",
            DecoColors.Light.border to "FFEDECEA", DecoColors.Light.input to "FFE4E3E1", DecoColors.Light.foreground to "FF0A0A09",
            DecoColors.Light.primary to "FF0A0A09", DecoColors.Light.secondaryHover to "FFEDECEA", DecoColors.Light.highlight to "FFE6EDFC",
            DecoColors.Light.subtleForeground to "FFA4A3A1", DecoColors.Light.sidebar to "FFFAF9F7", DecoColors.Light.primaryHover to "FF2A2A28",
            DecoColors.Light.destructive to "FFDF2225", DecoColors.Light.success to "FF009A41", DecoColors.Light.warning to "FFC56E00",
            DecoColors.Light.special to "FF6F5FE0", DecoColors.link to "FF216BF2", DecoColors.Light.scrim to "2E000000",
        )
        web.forEach { (color, value) -> assertEquals(value, hex(color)) }
    }

    @Test fun darkColorsAreTheWebsOklch() {
        val web = mapOf(
            DecoColors.Dark.background to "FF101010", DecoColors.Dark.card to "FF181818", DecoColors.Dark.popover to "FF1B1B1B",
            DecoColors.Dark.muted to "FF1D1D1D", DecoColors.Dark.mutedForeground to "FF868686", DecoColors.Dark.accent to "FF242424",
            DecoColors.Dark.border to "FF242424", DecoColors.Dark.input to "FF292929", DecoColors.Dark.foreground to "FFF2F2F2",
            DecoColors.Dark.primary to "FFC4C4C4", DecoColors.Dark.primaryForeground to "FF090909", DecoColors.Dark.secondaryHover to "FF2E2E2E",
            DecoColors.Dark.highlight to "FF263866", DecoColors.Dark.subtleForeground to "FF636363", DecoColors.Dark.sidebar to "FF0C0C0C",
            DecoColors.Dark.destructive to "FFEE3533", DecoColors.Dark.success to "FF006A1E", DecoColors.Dark.warning to "FFC87B00",
            DecoColors.Dark.special to "FF816BD8", DecoColors.linkDark to "FF739EFF", DecoColors.Dark.scrim to "66000000",
        )
        web.forEach { (color, value) -> assertEquals(value, hex(color)) }
    }

    @Test fun theSchemesUseThem() {
        assertEquals(DecoColors.Dark.destructive, decoColorScheme(true).error)
        assertEquals(DecoColors.Light.destructive, decoColorScheme(false).error)
        assertEquals(DecoColors.Dark.background, decoColorScheme(true).background)
        assertEquals(DecoColors.Light.scrim, decoColorScheme(false).scrim)
    }

    @Test fun radiiAndSpacingAreTheWebs() {
        // --radius-sm .375rem, --radius-md .5rem, --radius-lg/--vb-studio-control-radius .625rem, --radius-xl .875rem,
        // --vb-studio-surface-radius 1rem.
        assertEquals(listOf(6.dp, 8.dp, 10.dp, 14.dp, 16.dp), listOf(Radius.sm, Radius.md, Radius.control, Radius.card, Radius.surface))
        // --spacing .25rem: every step a multiple of 2 px (0.5 step) on the 4 px grid.
        listOf(Spacing.xxs, Spacing.xs, Spacing.sm, Spacing.md, Spacing.lg, Spacing.xl, Spacing.xxl, Spacing.xxxl, Spacing.huge)
            .zip(listOf(0.5, 1.0, 1.5, 2.0, 3.0, 4.0, 5.0, 6.0, 8.0)).forEach { (dp, step) -> assertEquals((step * 4).dp, dp) }
    }

    @Test fun typeIsInterWithTheWebsWeights() {
        assertEquals(DecoFonts.sans, DecoTypography.bodyLarge.fontFamily)
        assertEquals(DecoFonts.sans, DecoTypography.labelSmall.fontFamily)
        // --font-weight-semibold is 500 on the web, bold 600.
        assertEquals(mapOf(FontWeight.Normal to 400, FontWeight.Medium to 500, FontWeight.SemiBold to 500, FontWeight.Bold to 600), DecoFonts.WEIGHTS)
        // text-xs 12, text-sm 14, text-base 15 (phone), text-lg 17 (phone), text-xl 20; tracking 0.
        assertEquals(listOf(12f, 14f, 15f, 17f, 20f), listOf(DecoTypography.labelMedium, DecoTypography.labelLarge, DecoTypography.bodyMedium, DecoTypography.bodyLarge, DecoTypography.titleLarge).map { it.fontSize.value })
        assertEquals(0.sp, DecoTypography.labelLarge.letterSpacing)
    }

    @Test fun shadowsAreTheWebsLayers() {
        assertEquals(listOf(Elevation.Layer(0, 0, 1, Color(0x1C000000)), Elevation.Layer(1, 2, 0, Color(0x0D000000))), Elevation.light[Elevation.Level.Edge])
        assertEquals(Elevation.Layer(0, 0, 1, DecoColors.Dark.border), Elevation.dark.getValue(Elevation.Level.Lift).first())
        assertEquals(Elevation.Level.entries.toSet(), Elevation.dark.keys)
    }
}
