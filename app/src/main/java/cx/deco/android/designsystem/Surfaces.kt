package cx.deco.android.designsystem

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.BasicAlertDialog
import androidx.compose.material3.CardColors
import androidx.compose.material3.CardElevation
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Surface
import androidx.compose.material3.MenuItemColors
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.PopupProperties

/**
 * ds.card, ds.elevation (menus, dialogs): the web's surfaces (decocms/chat `web/lib/studio/card.ts`,
 * `DropdownMenuContent.svelte`, `DropdownMenuItem.svelte`, `AlertDialogContent.svelte` and its title, description
 * and footer), with Material's parameters, so every screen gets them by import.
 */
object DecoSurfaces {
    /** card.ts: `rounded-surface` 16, `p-5`, `gap-4`, `shadow-edge`. */
    val CARD_RADIUS = 16.dp
    /** DropdownMenuContent: `rounded-lg` 10, a 1 px border, `shadow-md`; an item `rounded-lg px-2 py-1.5 text-sm`. */
    val MENU_RADIUS = 10.dp
    val MENU_ITEM_PADDING = 8.dp
    /** AlertDialogContent: `rounded-2xl` 16, `p-6`, `gap-5`; title 22 medium tight -0.02em; description text-xs muted. */
    val DIALOG_RADIUS = 16.dp
    val DIALOG_PADDING = 24.dp
    val DIALOG_GAP = 20.dp
    val DIALOG_TITLE = 22.sp
}

/** web `<Card>`: the card with `shadow-edge`, corners of 16. Material's `Card` parameters. */
@Composable
fun Card(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(DecoSurfaces.CARD_RADIUS),
    colors: CardColors? = null,
    @Suppress("UNUSED_PARAMETER") elevation: CardElevation? = null,
    border: BorderStroke? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        modifier.decoShadow(Elevation.Level.Edge, shape),
        shape = shape,
        color = colors?.containerColor ?: MaterialTheme.colorScheme.surface,
        contentColor = colors?.contentColor ?: MaterialTheme.colorScheme.onSurface,
        border = border,
    ) { Column(content = content) }
}

/** web `<Card interactive>`: it opens something. */
@Composable
fun Card(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shape: Shape = RoundedCornerShape(DecoSurfaces.CARD_RADIUS),
    colors: CardColors? = null,
    @Suppress("UNUSED_PARAMETER") elevation: CardElevation? = null,
    border: BorderStroke? = null,
    interactionSource: MutableInteractionSource? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        onClick = onClick,
        modifier = modifier.decoShadow(Elevation.Level.Edge, shape),
        enabled = enabled,
        shape = shape,
        color = colors?.containerColor ?: MaterialTheme.colorScheme.surface,
        contentColor = colors?.contentColor ?: MaterialTheme.colorScheme.onSurface,
        border = border,
        interactionSource = interactionSource,
    ) { Column(content = content) }
}

/** The web has one card; an outlined one is it. */
@Composable
fun OutlinedCard(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(DecoSurfaces.CARD_RADIUS),
    colors: CardColors? = null,
    border: BorderStroke? = null,
    content: @Composable ColumnScope.() -> Unit,
) = Card(modifier, shape, colors, null, border, content)

/** web DropdownMenuContent: the popover with a 1 px border, corners of 10, `shadow-md`. */
@Composable
fun DropdownMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    offset: DpOffset = DpOffset(0.dp, 0.dp),
    properties: PopupProperties = PopupProperties(focusable = true),
    content: @Composable ColumnScope.() -> Unit,
) = androidx.compose.material3.DropdownMenu(
    expanded = expanded,
    onDismissRequest = onDismissRequest,
    modifier = modifier,
    offset = offset,
    properties = properties,
    shape = RoundedCornerShape(DecoSurfaces.MENU_RADIUS),
    containerColor = MaterialTheme.colorScheme.surfaceContainer,
    tonalElevation = 0.dp,
    // shadow-md: the popup's own shadow (a layered drop shadow would be clipped by the popup window).
    shadowElevation = 4.dp,
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
    content = content,
)

/** web DropdownMenuItem: text-sm, `px-2`, muted icons; the touch height stays (`max-md:min-h-touch`). */
@Composable
fun DropdownMenuItem(
    text: @Composable () -> Unit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    leadingIcon: (@Composable () -> Unit)? = null,
    trailingIcon: (@Composable () -> Unit)? = null,
    enabled: Boolean = true,
    colors: MenuItemColors? = null,
    contentPadding: PaddingValues = PaddingValues(horizontal = DecoSurfaces.MENU_ITEM_PADDING),
) = androidx.compose.material3.DropdownMenuItem(
    text = { ProvideTextStyle(MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Normal)) { text() } },
    onClick = onClick,
    modifier = modifier,
    leadingIcon = leadingIcon?.let { icon -> { CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurfaceVariant) { icon() } } },
    trailingIcon = trailingIcon,
    enabled = enabled,
    colors = colors ?: androidx.compose.material3.MenuDefaults.itemColors(leadingIconColor = MaterialTheme.colorScheme.onSurfaceVariant),
    contentPadding = contentPadding,
)

/**
 * web AlertDialog: corners of 16, `p-6`, `gap-5`, the glass panel's shadow; the title 22 medium, the description
 * text-xs muted, the footer's buttons stacked on a phone with the action on top (`flex-col-reverse gap-2`). The
 * panel is the popover color: Android draws no backdrop blur, and the web's glass needs it to be legible.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AlertDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    dismissButton: (@Composable () -> Unit)? = null,
    icon: (@Composable () -> Unit)? = null,
    title: (@Composable () -> Unit)? = null,
    text: (@Composable () -> Unit)? = null,
    shape: Shape = RoundedCornerShape(DecoSurfaces.DIALOG_RADIUS),
    properties: DialogProperties = DialogProperties(),
) {
    BasicAlertDialog(onDismissRequest = onDismissRequest, modifier = modifier, properties = properties) {
        Surface(
            Modifier.decoShadow(Elevation.Level.Glass, shape),
            shape = shape,
            color = MaterialTheme.colorScheme.surfaceContainer,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ) {
            Column(Modifier.padding(DecoSurfaces.DIALOG_PADDING), verticalArrangement = Arrangement.spacedBy(DecoSurfaces.DIALOG_GAP)) {
                if (icon != null || title != null || text != null) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        icon?.invoke()
                        title?.let {
                            ProvideTextStyle(
                                MaterialTheme.typography.headlineSmall.copy(
                                    fontSize = DecoSurfaces.DIALOG_TITLE, lineHeight = DecoSurfaces.DIALOG_TITLE * 1.25f,
                                    fontWeight = FontWeight.Medium, letterSpacing = (-0.02).em,
                                ),
                            ) { it() }
                        }
                        text?.let {
                            CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurfaceVariant) {
                                ProvideTextStyle(MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Normal, color = MaterialTheme.colorScheme.onSurfaceVariant)) { it() }
                            }
                        }
                    }
                }
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    confirmButton()
                    dismissButton?.invoke()
                }
            }
        }
    }
}
