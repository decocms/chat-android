package cx.deco.android.designsystem

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ButtonColors
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * ds.button (decocms/chat `web/lib/studio/button.ts`, ported from @decocms/ui): the web's button, its variants and
 * sizes. Material's `Button`, `OutlinedButton`, `FilledTonalButton` and `TextButton` are these, with the same
 * parameters, so a screen imports them from here and gets the web's look:
 * - default (`Button`): primary fill, a step darker pressed (`hover:bg-primary-hover`);
 * - outline (`OutlinedButton`): the card with `shadow-edge`, accent pressed;
 * - secondary (`FilledTonalButton`): the grey fill, `secondary-hover` pressed;
 * - ghost (`TextButton`): no fill, accent pressed.
 * All: a pill (`--vb-studio-button-radius`), 32 tall (`h-8`, `px-3.5`), text-sm medium, a 1 px press
 * (`active:translate-y-px`), 40 % when disabled, and the focus ring (`outline-2 outline-ring outline-offset-2`).
 */
object DecoButton {
    enum class Variant { Default, Destructive, Secondary, Outline, Ghost, Link }
    enum class Size(val height: Dp, val padding: Dp) {
        Xs(24.dp, 10.dp), Sm(28.dp, 12.dp), Default(32.dp, 14.dp), Lg(40.dp, 18.dp), Xl(48.dp, 24.dp),
    }

    /** What a variant paints: its fill (idle, pressed), its text, and whether it has the edge shadow. */
    data class Paint(val fill: Color, val pressed: Color, val content: Color, val edge: Boolean)

    const val DISABLED_ALPHA = 0.4f
    /** `size-8`: an icon button. */
    val ICON = 32.dp

    fun paint(variant: Variant, dark: Boolean): Paint {
        val l = !dark
        val fg = if (l) DecoColors.Light.foreground else DecoColors.Dark.foreground
        val accent = if (l) DecoColors.Light.accent else DecoColors.Dark.accent
        return when (variant) {
            Variant.Default -> Paint(
                if (l) DecoColors.Light.primary else DecoColors.Dark.primary,
                if (l) DecoColors.Light.primaryHover else DecoColors.Dark.primaryHover,
                if (l) DecoColors.Light.primaryForeground else DecoColors.Dark.primaryForeground,
                edge = false,
            )
            Variant.Destructive -> {
                val red = if (l) DecoColors.Light.destructive else DecoColors.Dark.destructive.copy(alpha = 0.7f)
                Paint(red, red.copy(alpha = red.alpha * 0.85f), Color.White, edge = false)
            }
            Variant.Secondary -> Paint(
                if (l) DecoColors.Light.accent else DecoColors.Dark.accent,
                if (l) DecoColors.Light.secondaryHover else DecoColors.Dark.secondaryHover,
                fg,
                edge = false,
            )
            Variant.Outline -> Paint(
                if (l) DecoColors.Light.card else DecoColors.Dark.card,
                // --vb-studio-outline-hover-background: accent in light, input in dark.
                if (l) accent else DecoColors.Dark.input,
                fg,
                edge = true,
            )
            Variant.Ghost -> Paint(Color.Transparent, accent, fg, edge = false)
            Variant.Link -> Paint(Color.Transparent, Color.Transparent, fg.copy(alpha = 0.8f), edge = false)
        }
    }

    @Composable
    fun Base(
        onClick: () -> Unit,
        variant: Variant,
        modifier: Modifier = Modifier,
        enabled: Boolean = true,
        size: Size = Size.Default,
        shape: Shape = CircleShape,
        colors: ButtonColors? = null,
        border: BorderStroke? = null,
        contentPadding: PaddingValues? = null,
        interactionSource: MutableInteractionSource? = null,
        content: @Composable RowScope.() -> Unit,
    ) {
        val source = interactionSource ?: remember { MutableInteractionSource() }
        val pressed by source.collectIsPressedAsState()
        val focused by source.collectIsFocusedAsState()
        val paint = paint(variant, decoDark())
        val fill = colors?.containerColor ?: if (pressed) paint.pressed else paint.fill
        val text = colors?.contentColor ?: paint.content
        val ring = if (decoDark()) DecoColors.Dark.ring else DecoColors.Light.ring
        Surface(
            onClick = onClick,
            modifier = modifier
                .then(if (paint.edge && colors == null) Modifier.decoShadow(Elevation.Level.Edge, shape) else Modifier)
                .then(if (focused) Modifier.border(2.dp, ring, shape).padding(2.dp) else Modifier)
                .graphicsLayer { translationY = if (pressed) 1.dp.toPx() else 0f }
                .alpha(if (enabled) 1f else DISABLED_ALPHA),
            enabled = enabled,
            shape = shape,
            color = if (colors != null && pressed) fill.copy(alpha = fill.alpha * 0.85f) else fill,
            contentColor = text,
            border = border,
            interactionSource = source,
        ) {
            CompositionLocalProvider(LocalContentColor provides text) {
                ProvideTextStyle(MaterialTheme.typography.labelLarge) {
                    Row(
                        Modifier.defaultMinSize(minHeight = size.height)
                            .padding(contentPadding ?: PaddingValues(horizontal = size.padding)),
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                        verticalAlignment = Alignment.CenterVertically,
                        content = content,
                    )
                }
            }
        }
    }
}

/** web `<Button>` (variant default). Same parameters as Material's. */
@Composable
fun Button(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shape: Shape = CircleShape,
    colors: ButtonColors? = null,
    border: BorderStroke? = null,
    contentPadding: PaddingValues? = null,
    interactionSource: MutableInteractionSource? = null,
    content: @Composable RowScope.() -> Unit,
) = DecoButton.Base(onClick, DecoButton.Variant.Default, modifier, enabled, DecoButton.Size.Default, shape, colors, border, contentPadding, interactionSource, content)

/** web `<Button variant="outline">`. */
@Composable
fun OutlinedButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shape: Shape = CircleShape,
    colors: ButtonColors? = null,
    border: BorderStroke? = null,
    contentPadding: PaddingValues? = null,
    interactionSource: MutableInteractionSource? = null,
    content: @Composable RowScope.() -> Unit,
) = DecoButton.Base(onClick, DecoButton.Variant.Outline, modifier, enabled, DecoButton.Size.Default, shape, colors, border, contentPadding, interactionSource, content)

/** web `<Button variant="secondary">`. */
@Composable
fun FilledTonalButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shape: Shape = CircleShape,
    colors: ButtonColors? = null,
    border: BorderStroke? = null,
    contentPadding: PaddingValues? = null,
    interactionSource: MutableInteractionSource? = null,
    content: @Composable RowScope.() -> Unit,
) = DecoButton.Base(onClick, DecoButton.Variant.Secondary, modifier, enabled, DecoButton.Size.Default, shape, colors, border, contentPadding, interactionSource, content)

/** web `<Button variant="ghost">`. */
@Composable
fun TextButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shape: Shape = CircleShape,
    colors: ButtonColors? = null,
    border: BorderStroke? = null,
    contentPadding: PaddingValues? = null,
    interactionSource: MutableInteractionSource? = null,
    content: @Composable RowScope.() -> Unit,
) = DecoButton.Base(onClick, DecoButton.Variant.Ghost, modifier, enabled, DecoButton.Size.Default, shape, colors, border, contentPadding, interactionSource, content)

/**
 * ds.icon-button (web `<Button variant="ghost" size="icon">`): a 32 round ghost button (`size-8`), accent pressed,
 * the focus ring, 40 % when disabled. Its touch target stays 48 (Material's minimum interactive size).
 */
@Composable
fun IconButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    interactionSource: MutableInteractionSource? = null,
    content: @Composable () -> Unit,
) {
    val source = interactionSource ?: remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val focused by source.collectIsFocusedAsState()
    val paint = DecoButton.paint(DecoButton.Variant.Ghost, decoDark())
    val ring = if (decoDark()) DecoColors.Dark.ring else DecoColors.Light.ring
    Surface(
        onClick = onClick,
        modifier = modifier
            .then(if (focused) Modifier.border(2.dp, ring, CircleShape) else Modifier)
            .alpha(if (enabled) 1f else DecoButton.DISABLED_ALPHA),
        enabled = enabled,
        shape = CircleShape,
        color = if (pressed) paint.pressed else paint.fill,
        contentColor = LocalContentColor.current,
        interactionSource = source,
    ) {
        androidx.compose.foundation.layout.Box(
            Modifier.defaultMinSize(DecoButton.ICON, DecoButton.ICON),
            contentAlignment = Alignment.Center,
        ) { content() }
    }
}
