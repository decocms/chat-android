package cx.deco.android.designsystem

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.TextFieldColors
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * ds.input, ds.textarea, ds.label (decocms/chat `web/lib/studio/input.ts`, `Textarea.svelte`, `Label.svelte`): the
 * web's field. `OutlinedTextField` here takes Material's parameters and draws the web's:
 * - the card (`--vb-studio-input-background`: card in light, input in dark) with `shadow-edge`, `--vb-studio-control-radius` 10;
 * - one line 36 tall (`--vb-studio-control-height`), `px-3`; several lines `min-h-16`, `px-3 py-2`;
 * - 16 sp text on a touch screen (`pointer-coarse:text-[16px]`), the placeholder in `subtle-foreground`;
 * - the focus ring (`outline-2 outline-ring`), an error as `bg-destructive/10` with a 1 px destructive inset;
 * - disabled: the text in `subtle-foreground`;
 * - its label above it, not floating (web `<Label>`: text-sm medium, `gap-2` to the field).
 */
object DecoInput {
    val HEIGHT = 36.dp
    val AREA_MIN = 64.dp
    val PADDING_X = 12.dp
    val AREA_PADDING_Y = 8.dp
    val RADIUS = 10.dp
    val TEXT = 16.sp
    val LABEL_GAP = 8.dp
}

@Composable
private fun FieldBox(
    value: String,
    focused: Boolean,
    enabled: Boolean,
    isError: Boolean,
    singleLine: Boolean,
    shape: Shape,
    placeholder: (@Composable () -> Unit)?,
    leadingIcon: (@Composable () -> Unit)?,
    trailingIcon: (@Composable () -> Unit)?,
    prefix: (@Composable () -> Unit)?,
    suffix: (@Composable () -> Unit)?,
    inner: @Composable () -> Unit,
) {
    val dark = decoDark()
    val fill = when {
        isError -> (if (dark) DecoColors.Dark.destructive else DecoColors.Light.destructive).copy(alpha = 0.1f)
        else -> if (dark) DecoColors.Dark.input else DecoColors.Light.card
    }
    val ring = if (dark) DecoColors.Dark.ring else DecoColors.Light.ring
    val red = if (dark) DecoColors.Dark.destructive else DecoColors.Light.destructive
    val subtle = if (dark) DecoColors.Dark.subtleForeground else DecoColors.Light.subtleForeground
    Box(
        Modifier
            .then(if (isError) Modifier.border(1.dp, red, shape) else Modifier.decoShadow(Elevation.Level.Edge, shape))
            .then(if (focused) Modifier.border(2.dp, ring, shape) else Modifier)
            .clip(shape)
            .background(fill)
            .defaultMinSize(minHeight = if (singleLine) DecoInput.HEIGHT else DecoInput.AREA_MIN)
            .padding(PaddingValues(horizontal = DecoInput.PADDING_X, vertical = if (singleLine) 0.dp else DecoInput.AREA_PADDING_Y)),
        contentAlignment = if (singleLine) Alignment.CenterStart else Alignment.TopStart,
    ) {
        Row(verticalAlignment = if (singleLine) Alignment.CenterVertically else Alignment.Top, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurfaceVariant) { leadingIcon?.invoke() }
            prefix?.invoke()
            Box(Modifier.weight(1f), contentAlignment = if (singleLine) Alignment.CenterStart else Alignment.TopStart) {
                if (value.isEmpty() && placeholder != null) {
                    CompositionLocalProvider(LocalContentColor provides subtle) {
                        ProvideTextStyle(TextStyle(fontFamily = DecoFonts.sans, fontSize = DecoInput.TEXT, color = subtle)) { placeholder() }
                    }
                }
                inner()
            }
            suffix?.invoke()
            CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurfaceVariant) { trailingIcon?.invoke() }
        }
    }
}

@Composable
private fun Labelled(
    modifier: Modifier,
    label: (@Composable () -> Unit)?,
    supportingText: (@Composable () -> Unit)?,
    isError: Boolean,
    field: @Composable (Modifier) -> Unit,
) {
    if (label == null && supportingText == null) {
        field(modifier)
        return
    }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(DecoInput.LABEL_GAP)) {
        if (label != null) {
            ProvideTextStyle(MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.onSurface)) { label() }
        }
        field(Modifier)
        if (supportingText != null) {
            val color = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
            CompositionLocalProvider(LocalContentColor provides color) {
                ProvideTextStyle(MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Normal, color = color)) { supportingText() }
            }
        }
    }
}

@Composable
private fun textStyleOf(textStyle: TextStyle, enabled: Boolean, readOnly: Boolean): TextStyle {
    val dark = decoDark()
    val color = when {
        !enabled -> if (dark) DecoColors.Dark.subtleForeground else DecoColors.Light.subtleForeground
        readOnly -> MaterialTheme.colorScheme.onSurfaceVariant
        else -> MaterialTheme.colorScheme.onSurface
    }
    return TextStyle(fontFamily = DecoFonts.sans, fontSize = DecoInput.TEXT, lineHeight = 24.sp, color = color).merge(textStyle.copy(color = if (textStyle.color == Color.Unspecified) color else textStyle.color))
}

/** The web's input/textarea with Material's parameters (String). */
@Composable
fun OutlinedTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    readOnly: Boolean = false,
    textStyle: TextStyle = TextStyle.Default,
    label: (@Composable () -> Unit)? = null,
    placeholder: (@Composable () -> Unit)? = null,
    leadingIcon: (@Composable () -> Unit)? = null,
    trailingIcon: (@Composable () -> Unit)? = null,
    prefix: (@Composable () -> Unit)? = null,
    suffix: (@Composable () -> Unit)? = null,
    supportingText: (@Composable () -> Unit)? = null,
    isError: Boolean = false,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    singleLine: Boolean = false,
    maxLines: Int = if (singleLine) 1 else Int.MAX_VALUE,
    minLines: Int = 1,
    interactionSource: MutableInteractionSource? = null,
    shape: Shape = RoundedCornerShape(DecoInput.RADIUS),
    @Suppress("UNUSED_PARAMETER") colors: TextFieldColors? = null,
) {
    val source = interactionSource ?: remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val oneLine = singleLine || maxLines == 1
    Labelled(modifier, label, supportingText, isError) { m ->
        BasicTextField(
            value = value, onValueChange = onValueChange, modifier = m, enabled = enabled, readOnly = readOnly,
            textStyle = textStyleOf(textStyle, enabled, readOnly), keyboardOptions = keyboardOptions, keyboardActions = keyboardActions,
            singleLine = singleLine, maxLines = maxLines, minLines = minLines, visualTransformation = visualTransformation,
            interactionSource = source, cursorBrush = SolidColor(if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface),
            decorationBox = { inner -> FieldBox(value, focused, enabled, isError, oneLine, shape, placeholder, leadingIcon, trailingIcon, prefix, suffix, inner) },
        )
    }
}

/** The web's input/textarea with Material's parameters (TextFieldValue). */
@Composable
fun OutlinedTextField(
    value: TextFieldValue,
    onValueChange: (TextFieldValue) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    readOnly: Boolean = false,
    textStyle: TextStyle = TextStyle.Default,
    label: (@Composable () -> Unit)? = null,
    placeholder: (@Composable () -> Unit)? = null,
    leadingIcon: (@Composable () -> Unit)? = null,
    trailingIcon: (@Composable () -> Unit)? = null,
    prefix: (@Composable () -> Unit)? = null,
    suffix: (@Composable () -> Unit)? = null,
    supportingText: (@Composable () -> Unit)? = null,
    isError: Boolean = false,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    singleLine: Boolean = false,
    maxLines: Int = if (singleLine) 1 else Int.MAX_VALUE,
    minLines: Int = 1,
    interactionSource: MutableInteractionSource? = null,
    shape: Shape = RoundedCornerShape(DecoInput.RADIUS),
    @Suppress("UNUSED_PARAMETER") colors: TextFieldColors? = null,
) {
    val source = interactionSource ?: remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val oneLine = singleLine || maxLines == 1
    Labelled(modifier, label, supportingText, isError) { m ->
        BasicTextField(
            value = value, onValueChange = onValueChange, modifier = m, enabled = enabled, readOnly = readOnly,
            textStyle = textStyleOf(textStyle, enabled, readOnly), keyboardOptions = keyboardOptions, keyboardActions = keyboardActions,
            singleLine = singleLine, maxLines = maxLines, minLines = minLines, visualTransformation = visualTransformation,
            interactionSource = source, cursorBrush = SolidColor(if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface),
            decorationBox = { inner -> FieldBox(value.text, focused, enabled, isError, oneLine, shape, placeholder, leadingIcon, trailingIcon, prefix, suffix, inner) },
        )
    }
}
