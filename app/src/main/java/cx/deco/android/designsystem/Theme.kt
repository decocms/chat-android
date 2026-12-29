package cx.deco.android.designsystem

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.Shapes
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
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
        /** `--vb-brand-lime-text`: lime as text (a thread card's "N novas"), a dark green on light (6.19:1 on white). */
        val brandLimeText = Color(0xFF4A6B00)
        val highlight = Color(0xFFE6EDFC)
        /** `--vb-popover`: menus. */
        val popover = Color(0xFFFFFFFD)
        /** `--vb-accent` / `--vb-secondary`: a chosen segment, a pressed row. */
        val accent = Color(0xFFF5F4F2)
        /** `--vb-input`: a field's outline. */
        val input = Color(0xFFE4E3E1)
        /** `--vb-secondary-hover`: a chosen segment, a tonal button (visible on a white sheet). */
        val secondaryHover = Color(0xFFEDECEA)
        /** `--vb-subtle-foreground`: a third level of text (placeholders, a hint). */
        val subtleForeground = Color(0xFFA4A3A1)
        /** `--vb-sidebar`: the rail and the threads sidebar. */
        val sidebar = Color(0xFFFAF9F7)
        /** `--vb-ring`: the focus ring. */
        val ring = Color(0xFF0A0A09)
        /** `--vb-primary-hover`: a pressed primary button. */
        val primaryHover = Color(0xFF2A2A28)
        val destructive = Color(0xFFDF2225)
        val success = Color(0xFF009A41)
        val warning = Color(0xFFC56E00)
        /** `--vb-special`: an agent's or a special mark. */
        val special = Color(0xFF6F5FE0)
        /** `--vb-notice`. */
        val notice = Color(0xFF216BF2)
        /** `--vb-hairline`: a 1 px line over any surface. */
        val hairline = Color(0x0F000000)
        /** `--vb-scrim`: under a sheet or a dialog. */
        val scrim = Color(0x2E000000)
        /** `--vb-glass` / `--vb-glass-raised` / `--vb-glass-rim`: a floating bar over content. */
        val glass = Color(0xDBFFFFFF)
        val glassRaised = Color(0xB3FFFFFF)
        val glassRim = Color(0xE6FFFFFF)
    }

    /** The web's dark tokens (`:root[data-theme="dark"]`), its oklch converted to sRGB. */
    object Dark {
        /** oklch(17.5% 0 0). */
        val background = Color(0xFF101010)
        /** oklch(21% 0 0). */
        val card = Color(0xFF181818)
        /** oklch(23% 0 0). */
        val muted = Color(0xFF1D1D1D)
        /** oklch(62% 0 0). */
        val mutedForeground = Color(0xFF868686)
        /** oklch(26% 0 0). */
        val border = Color(0xFF242424)
        val foreground = Color(0xFFF2F2F2)
        val primary = Color(0xFFC4C4C4)
        val primaryForeground = Color(0xFF090909)
        val brandGreenText = Color(0xFFD0EC1A)
        /** `--vb-brand-lime-text`: the brand lime itself on dark (11:1+ on `card`). */
        val brandLimeText = Color(0xFFD0EC1A)
        val highlight = Color(0xFF263866)
        /** `--vb-popover` (oklch 22%): menus. */
        val popover = Color(0xFF1B1B1B)
        /** `--vb-accent` / `--vb-secondary` (oklch 26%): a chosen segment, a pressed row. */
        val accent = Color(0xFF242424)
        /** `--vb-input` (oklch 28%): a field's outline. */
        val input = Color(0xFF292929)
        /** `--vb-secondary-hover` (oklch 30%): a chosen segment, a tonal button. */
        val secondaryHover = Color(0xFF2E2E2E)
        /** oklch(50% 0 0). */
        val subtleForeground = Color(0xFF636363)
        /** oklch(15.5% 0 0). */
        val sidebar = Color(0xFF0C0C0C)
        /** oklch(82% 0 0). */
        val ring = Color(0xFFC4C4C4)
        /** oklch(74% 0 0). */
        val primaryHover = Color(0xFFABABAB)
        /** oklch(62% 0.22 27). */
        val destructive = Color(0xFFEE3533)
        /** oklch(45% 0.15 149). */
        val success = Color(0xFF006A1E)
        /** oklch(65% 0.15 70). */
        val warning = Color(0xFFC87B00)
        /** oklch(60% 0.16 290). */
        val special = Color(0xFF816BD8)
        /** oklch(72% 0.11 245). */
        val notice = Color(0xFF66ABE5)
        val hairline = Color(0x1AFFFFFF)
        val scrim = Color(0x66000000)
        val glass = Color(0xB81C1C1C)
        val glassRaised = Color(0x992A2A2A)
        val glassRim = Color(0x14FFFFFF)
    }

    /** ds.color: the status tones of the current theme (web `--vb-destructive`, `--vb-success`, `--vb-warning`,
     *  `--vb-special`), light or dark as [DecoTheme] was given it. */
    val destructive: Color @Composable @ReadOnlyComposable get() = if (LocalDecoDark.current) Dark.destructive else Light.destructive
    /** ds-aviso: `destructive` as small text ("Não enviada", "Não deu para <ação>." inline). In dark, #ee3533 on a
     *  card's footer is 4.30:1, under AA; the text tone #f2524f is 5.00:1. Light keeps `destructive`. */
    val destructiveText: Color @Composable @ReadOnlyComposable get() = if (LocalDecoDark.current) Color(0xFFF2524F) else Light.destructive
    /** Done, verified, online, a call: the web's green. */
    val success: Color @Composable @ReadOnlyComposable get() = if (LocalDecoDark.current) Dark.success else Light.success
    /** Needs a look (in review, unconfirmed, a warning line): the web's amber. */
    val warning: Color @Composable @ReadOnlyComposable get() = if (LocalDecoDark.current) Dark.warning else Light.warning
    val special: Color @Composable @ReadOnlyComposable get() = if (LocalDecoDark.current) Dark.special else Light.special
    /** A third level of text. */
    val subtleForeground: Color @Composable @ReadOnlyComposable get() = if (LocalDecoDark.current) Dark.subtleForeground else Light.subtleForeground
    val hairline: Color @Composable @ReadOnlyComposable get() = if (LocalDecoDark.current) Dark.hairline else Light.hairline
    /** `brand-lime-text` (ds.color): lime as text, as `brand-purple-text` is purple as text. */
    val brandLimeText: Color @Composable @ReadOnlyComposable get() = if (LocalDecoDark.current) Dark.brandLimeText else Light.brandLimeText
    /** A link, "in progress", mark as read. Dark text uses [linkDark] (web dark link). */
    val link = Color(0xFF216BF2)
    val linkDark = Color(0xFF739EFF)
    val brandLime = Color(0xFFD0EC1A)
    val brandGreen = Color(0xFF07401A)
    /**
     * The text on a room color (web `--vb-room-tint-foreground` / `--vb-room-tint-ink`, decocms/chat#1769), the same in
     * light and dark: white only on purple, dark on the others, where white does not reach AA ([Tint.ink]).
     */
    val roomTintForeground = Color(0xFFFCFCFC)
    val roomTintInk = Color(0xFF0D0D0D)

    /** Avatar fallback colours, picked by a hash of the email (iOS `Avatar.palette`). */
    val avatarPalette = listOf(
        link, Light.special, Light.success, Light.warning,
        Light.destructive, Color(0xFF0B8A8A), Color(0xFFB0398C),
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
    error = DecoColors.Light.destructive,
    scrim = DecoColors.Light.scrim,
    // The roles Material 3 would otherwise fill with its baseline purple (sheets, menus, dialogs, a chosen
    // segment, dividers, a switch's track): the web's neutral surfaces instead.
    surfaceTint = DecoColors.Light.foreground,
    secondary = DecoColors.Light.foreground,
    onSecondary = DecoColors.Light.primaryForeground,
    secondaryContainer = DecoColors.Light.secondaryHover,
    onSecondaryContainer = DecoColors.Light.foreground,
    tertiary = DecoColors.Light.foreground,
    onTertiary = DecoColors.Light.primaryForeground,
    tertiaryContainer = DecoColors.Light.accent,
    onTertiaryContainer = DecoColors.Light.foreground,
    primaryContainer = DecoColors.Light.accent,
    onPrimaryContainer = DecoColors.Light.foreground,
    surfaceDim = DecoColors.Light.muted,
    surfaceBright = DecoColors.Light.card,
    surfaceContainerLowest = DecoColors.Light.card,
    surfaceContainerLow = DecoColors.Light.card,
    surfaceContainer = DecoColors.Light.popover,
    surfaceContainerHigh = DecoColors.Light.card,
    surfaceContainerHighest = DecoColors.Light.input,
    outlineVariant = DecoColors.Light.border,
    inverseSurface = DecoColors.Light.foreground,
    inverseOnSurface = DecoColors.Light.background,
    inversePrimary = DecoColors.Dark.primary,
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
    error = DecoColors.Dark.destructive,
    scrim = DecoColors.Dark.scrim,
    surfaceTint = DecoColors.Dark.foreground,
    secondary = DecoColors.Dark.primary,
    onSecondary = DecoColors.Dark.primaryForeground,
    secondaryContainer = DecoColors.Dark.secondaryHover,
    onSecondaryContainer = DecoColors.Dark.foreground,
    tertiary = DecoColors.Dark.primary,
    onTertiary = DecoColors.Dark.primaryForeground,
    tertiaryContainer = DecoColors.Dark.accent,
    onTertiaryContainer = DecoColors.Dark.foreground,
    primaryContainer = DecoColors.Dark.accent,
    onPrimaryContainer = DecoColors.Dark.foreground,
    surfaceDim = DecoColors.Dark.background,
    surfaceBright = DecoColors.Dark.input,
    surfaceContainerLowest = DecoColors.Dark.background,
    surfaceContainerLow = DecoColors.Dark.card,
    surfaceContainer = DecoColors.Dark.popover,
    surfaceContainerHigh = DecoColors.Dark.popover,
    surfaceContainerHighest = DecoColors.Dark.input,
    outlineVariant = DecoColors.Dark.border,
    inverseSurface = DecoColors.Dark.foreground,
    inverseOnSurface = DecoColors.Dark.background,
    inversePrimary = DecoColors.Light.primary,
)

/**
 * The type scale of the web on a phone (decocms/chat `tailwind.css` `--text-*`, `Message.svelte` `max-md:`), in
 * Material's roles, so every `MaterialTheme.typography.*` already has the web's size and its near-zero tracking
 * (Material's own labels are tracked wide). A message's text and its author's name are the same size (17), as on
 * the web phone and iOS's body; only the weight differs.
 */
private fun style(size: Int, line: Int, weight: FontWeight = FontWeight.Normal) =
    TextStyle(fontFamily = DecoFonts.sans, fontSize = size.sp, lineHeight = line.sp, fontWeight = weight, letterSpacing = 0.sp)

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

/**
 * ds.radius: Material's shape roles on the web's radii (`@theme` `--radius-*`, `--vb-studio-*-radius`), so a menu,
 * a card, a dialog and a sheet get the web's corners without a shape of their own. Buttons stay pills
 * (`--radius-button` 9999px, Material's default).
 */
val DecoShapes = Shapes(
    extraSmall = RoundedCornerShape(4.dp),   // rounded-xs: a tooltip, a tag
    small = RoundedCornerShape(6.dp),        // --radius-sm: a chip
    medium = RoundedCornerShape(10.dp),      // --radius-control / --radius-lg: a field, a menu, a card
    large = RoundedCornerShape(14.dp),       // --radius-xl: a card in a message, a dialog
    extraLarge = RoundedCornerShape(16.dp),  // --radius-surface: a sheet, a panel
)

/** The scheme [DecoTheme] uses (visible for tests). */
internal fun decoColorScheme(dark: Boolean): ColorScheme = if (dark) DarkScheme else LightScheme

/**
 * Whether the app is drawn dark: the person's choice in Configurações (system.theme), not only the system's. Read
 * it with [decoDark] instead of `isSystemInDarkTheme()`, which is wrong when the two differ.
 */
val LocalDecoDark = staticCompositionLocalOf { false }

/** The app's light/dark, as [DecoTheme] was given it. */
@Composable
@ReadOnlyComposable
fun decoDark(): Boolean = LocalDecoDark.current

@Composable
fun DecoTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalDecoDark provides dark) {
        MaterialTheme(colorScheme = decoColorScheme(dark), typography = DecoTypography, shapes = DecoShapes) {
            val indication = androidx.compose.runtime.remember(dark) {
                DecoIndication(
                    ring = if (dark) DecoColors.Dark.ring else DecoColors.Light.ring,
                    pressed = if (dark) DecoColors.Dark.accent else DecoColors.Light.accent,
                )
            }
            CompositionLocalProvider(androidx.compose.foundation.LocalIndication provides indication, content = content)
        }
    }
}
