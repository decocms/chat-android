package cx.deco.android.designsystem

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import cx.deco.android.R

/**
 * ds.command (decocms/chat `web/lib/studio/command.ts` and `Command*.svelte`, from @decocms/ui `command.tsx`): the
 * search-and-pick list of the forward picker, the room search's people picker and the ⌘K palette's rows. The values
 * are the web's classes, one by one ([CommandTokens]); the lists themselves stay the callers' (a LazyColumn).
 */
object CommandTokens {
    enum class Size { Default, Lg }
    enum class InputSize { Default, Sm }
    enum class InputVariant { Underline, Boxed }

    /** commandItemVariants base: `min-h-8 gap-2 rounded-sm px-2 py-1.5 text-sm`, icons `size-4` muted. */
    val ITEM_MIN_HEIGHT = 32.dp
    val ITEM_GAP = 8.dp
    val ITEM_RADIUS = 6.dp
    val ITEM_PADDING_X = 8.dp
    val ITEM_PADDING_Y = 6.dp
    val ICON = 16.dp
    /** size lg (SearchPalette, ForwardPicker): `min-h-11 gap-3 rounded-lg px-2.5 py-2`. */
    val LG_MIN_HEIGHT = 44.dp
    val LG_GAP = 12.dp
    val LG_RADIUS = 10.dp
    val LG_PADDING_X = 10.dp
    val LG_PADDING_Y = 8.dp
    /** `data-[disabled]:opacity-50`. */
    const val DISABLED_ALPHA = 0.5f
    /** text-sm. */
    val TEXT = 14.sp
    val LINE = 20.sp

    /** CommandInput: `h-10` (sm `h-9`) `px-3 gap-2`; underline `border-b`, boxed `rounded-xl border border-input`. */
    val INPUT_HEIGHT = 40.dp
    val INPUT_SM_HEIGHT = 36.dp
    val INPUT_PADDING_X = 12.dp
    val INPUT_GAP = 8.dp
    val BOXED_RADIUS = 14.dp
    /** `pointer-coarse:text-[16px]`: a touch screen's field is 16 px. */
    val INPUT_TEXT = 16.sp

    /** CommandList `max-h-[300px] scroll-py-1`. */
    val LIST_MAX_HEIGHT = 300.dp
    /** CommandGroup `p-1`; its heading `px-2 py-1.5 text-xs font-medium` muted. */
    val GROUP_PADDING = 4.dp
    val HEADING_PADDING_X = 8.dp
    val HEADING_PADDING_Y = 6.dp
    val HEADING_TEXT = 12.sp
    /** CommandEmpty `px-4 py-4 text-center text-sm` muted. */
    val EMPTY_PADDING = 16.dp
    /** CommandSeparator `bg-border -mx-1 h-px`. */
    val SEPARATOR = 1.dp
    /** CommandShortcut `ml-auto text-xs tracking-widest` muted. */
    val SHORTCUT_TEXT = 12.sp
    const val SHORTCUT_TRACKING = 0.1f

    fun minHeight(size: Size) = if (size == Size.Lg) LG_MIN_HEIGHT else ITEM_MIN_HEIGHT
    fun gap(size: Size) = if (size == Size.Lg) LG_GAP else ITEM_GAP
    fun radius(size: Size) = if (size == Size.Lg) LG_RADIUS else ITEM_RADIUS
    fun padding(size: Size) = if (size == Size.Lg) PaddingValues(LG_PADDING_X, LG_PADDING_Y) else PaddingValues(ITEM_PADDING_X, ITEM_PADDING_Y)
    fun inputHeight(size: InputSize) = if (size == InputSize.Sm) INPUT_SM_HEIGHT else INPUT_HEIGHT
}

/** `bg-popover text-popover-foreground flex flex-col overflow-hidden rounded-md`: the frame a Command sits in. */
@Composable
fun Command(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.surfaceContainer)) {
        CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) { content() }
    }
}

/** CommandInput: the magnifier (not on [CommandTokens.InputVariant.Boxed]), the field and an optional [action]. */
@Composable
fun CommandInput(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    size: CommandTokens.InputSize = CommandTokens.InputSize.Default,
    variant: CommandTokens.InputVariant = CommandTokens.InputVariant.Underline,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    action: (@Composable () -> Unit)? = null,
) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val line = MaterialTheme.colorScheme.outline
    val boxed = variant == CommandTokens.InputVariant.Boxed
    val frame = if (boxed) {
        val shape = RoundedCornerShape(CommandTokens.BOXED_RADIUS)
        Modifier.clip(shape).border(1.dp, if (decoDark()) DecoColors.Dark.input else DecoColors.Light.input, shape)
    } else {
        Modifier.drawBehind {
            val y = this.size.height - 0.5.dp.toPx()
            drawLine(line, Offset(0f, y), Offset(this.size.width, y), 1.dp.toPx())
        }
    }
    Row(
        modifier.fillMaxWidth().height(CommandTokens.inputHeight(size)).then(frame).padding(horizontal = CommandTokens.INPUT_PADDING_X),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(CommandTokens.INPUT_GAP),
    ) {
        if (!boxed) Icon(painterResource(R.drawable.ic_room_search), null, Modifier.size(CommandTokens.ICON), tint = muted)
        val style = TextStyle(fontSize = CommandTokens.INPUT_TEXT, color = MaterialTheme.colorScheme.onSurface, fontFamily = DecoFonts.sans)
        BasicTextField(
            value,
            onValueChange,
            Modifier.weight(1f),
            singleLine = true,
            textStyle = style,
            cursorBrush = SolidColor(MaterialTheme.colorScheme.onSurface),
            keyboardOptions = keyboardOptions,
            keyboardActions = keyboardActions,
            decorationBox = { field ->
                Box(contentAlignment = Alignment.CenterStart) {
                    if (value.isEmpty()) Text(placeholder, style = style.copy(color = muted), maxLines = 1)
                    field()
                }
            },
        )
        action?.invoke()
    }
}

/** commandItemVariants: a row that [selected] (or a press) paints `bg-accent`; disabled at 50%. */
@Composable
fun CommandItem(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: CommandTokens.Size = CommandTokens.Size.Default,
    enabled: Boolean = true,
    selected: Boolean = false,
    content: @Composable RowScope.() -> Unit,
) {
    val shape = RoundedCornerShape(CommandTokens.radius(size))
    val accent = if (decoDark()) DecoColors.Dark.accent else DecoColors.Light.accent
    Row(
        modifier.fillMaxWidth().heightIn(min = CommandTokens.minHeight(size)).clip(shape)
            .then(if (selected) Modifier.background(accent) else Modifier)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .alpha(if (enabled) 1f else CommandTokens.DISABLED_ALPHA)
            .padding(CommandTokens.padding(size)),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(CommandTokens.gap(size)),
    ) {
        ProvideTextStyle(TextStyle(fontSize = CommandTokens.TEXT, lineHeight = CommandTokens.LINE, fontFamily = DecoFonts.sans)) { content() }
    }
}

/** CommandGroup: `p-1`, with its muted `text-xs font-medium` [heading]. */
@Composable
fun CommandGroup(heading: String?, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.fillMaxWidth().padding(CommandTokens.GROUP_PADDING)) {
        heading?.let { CommandHeading(it) }
        content()
    }
}

/** A group's heading alone, for a group laid out item by item in a LazyColumn. */
@Composable
fun CommandHeading(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        modifier.padding(horizontal = CommandTokens.HEADING_PADDING_X, vertical = CommandTokens.HEADING_PADDING_Y),
        fontSize = CommandTokens.HEADING_TEXT,
        fontWeight = FontWeight.Medium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/** CommandEmpty: "nothing matches", centred and muted. */
@Composable
fun CommandEmpty(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        modifier.fillMaxWidth().padding(CommandTokens.EMPTY_PADDING),
        fontSize = CommandTokens.TEXT,
        textAlign = TextAlign.Center,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/** CommandSeparator: a hairline in `border`. */
@Composable
fun CommandSeparator(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().height(CommandTokens.SEPARATOR).background(MaterialTheme.colorScheme.outline))
}

/** CommandShortcut: a key hint at the row's end (`ml-auto`: put it last in a [CommandItem], after a weighted title). */
@Composable
fun RowScope.CommandShortcut(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        modifier,
        fontSize = CommandTokens.SHORTCUT_TEXT,
        letterSpacing = CommandTokens.SHORTCUT_TRACKING.em,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}
