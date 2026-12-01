package cx.deco.android.designsystem

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/**
 * The web's tokens (decocms/chat `web/styles/tailwind.css`), light and dark.
 * Same values as chat-ios `App/DesignSystem/Theme.swift`.
 */
object DecoColors {
    object Light {
        val background = Color(0xFFFEFDFB)
        val card = Color(0xFFFFFFFD)
        val muted = Color(0xFFF5F4F2)
        val mutedForeground = Color(0xFF676664)
        val border = Color(0xFFEDECEA)
        val foreground = Color(0xFF0A0A09)
        val primary = Color(0xFF0A0A09)
        val primaryForeground = Color(0xFFFFFFFF)
        val brandGreenText = Color(0xFF07401A)
        val highlight = Color(0xFFE6EDFC)
    }

    object Dark {
        val background = Color(0xFF121212)
        val card = Color(0xFF191919)
        val muted = Color(0xFF1E1E1E)
        val mutedForeground = Color(0xFF878787)
        val border = Color(0xFF252525)
        val foreground = Color(0xFFF2F2F2)
        val primary = Color(0xFFC4C4C4)
        val primaryForeground = Color(0xFF090909)
        val brandGreenText = Color(0xFFD0EC1A)
        val highlight = Color(0xFF1B2A4A)
    }

    val destructive = Color(0xFFDF2225)
    val brandLime = Color(0xFFD0EC1A)
    val brandGreen = Color(0xFF07401A)

    /** Avatar fallback colours, picked by a hash of the email (iOS `Avatar.palette`). */
    val avatarPalette = listOf(
        Color(0xFF216BF2), Color(0xFF6F5FE0), Color(0xFF009A41), Color(0xFFC56E00),
        Color(0xFFDF2225), Color(0xFF0B8A8A), Color(0xFFB0398C),
    )
}

private val LightScheme = lightColorScheme(
    primary = DecoColors.Light.primary,
    onPrimary = DecoColors.Light.primaryForeground,
    background = DecoColors.Light.background,
    onBackground = DecoColors.Light.foreground,
    surface = DecoColors.Light.card,
    onSurface = DecoColors.Light.foreground,
    surfaceVariant = DecoColors.Light.muted,
    onSurfaceVariant = DecoColors.Light.mutedForeground,
    outline = DecoColors.Light.border,
    error = DecoColors.destructive,
)

private val DarkScheme = darkColorScheme(
    primary = DecoColors.Dark.primary,
    onPrimary = DecoColors.Dark.primaryForeground,
    background = DecoColors.Dark.background,
    onBackground = DecoColors.Dark.foreground,
    surface = DecoColors.Dark.card,
    onSurface = DecoColors.Dark.foreground,
    surfaceVariant = DecoColors.Dark.muted,
    onSurfaceVariant = DecoColors.Dark.mutedForeground,
    outline = DecoColors.Dark.border,
    error = DecoColors.destructive,
)

/**
 * The type scale of the web on a phone (decocms/chat `tailwind.css` `--text-*`, `Message.svelte` `max-md:`), in
 * Material's roles, so every `MaterialTheme.typography.*` already has the web's size and its near-zero tracking
 * (Material's own labels are tracked wide). A message's text and its author's name are the same size (17), as on
 * the web phone and iOS's body; only the weight differs.
 */
private fun style(size: Int, line: Int, weight: FontWeight = FontWeight.Normal) =
    TextStyle(fontSize = size.sp, lineHeight = line.sp, fontWeight = weight, letterSpacing = 0.sp)

val DecoTypography = Typography(
    displaySmall = style(31, 38, FontWeight.SemiBold),     // text-3xl
    headlineMedium = style(28, 34, FontWeight.SemiBold),
    headlineSmall = style(24, 31, FontWeight.SemiBold),    // text-2xl
    titleLarge = style(20, 28, FontWeight.SemiBold),       // text-xl: a screen's title
    titleMedium = style(17, 24, FontWeight.SemiBold),      // text-lg, phone: a pane's title, a message's author
    titleSmall = style(15, 22, FontWeight.SemiBold),       // text-base: a row's title, a section
    bodyLarge = style(17, 24),                             // a message on a phone
    bodyMedium = style(15, 22),                            // text-base: body text in panes and sheets
    bodySmall = style(13, 18),                             // a preview, secondary lines
    labelLarge = style(14, 20, FontWeight.Medium),         // text-sm: buttons, chips
    labelMedium = style(12, 16, FontWeight.Medium),        // text-xs: meta, badges
    labelSmall = style(11, 16, FontWeight.Medium),         // text-2xs: time, footers
)

@Composable
fun DecoTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (dark) DarkScheme else LightScheme, typography = DecoTypography, content = content)
}
