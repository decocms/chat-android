package cx.deco.android.core.ui

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.input.VisualTransformation

/**
 * A one-line field of the app's size: [ControlSize.field] tall, [Radius.control] corners, the body's 15 sp text
 * (web `lib/studio/input.ts`). Material's `OutlinedTextField` is 56 dp with 4 dp corners, so beside a 40 dp button it
 * looks like another kind of control (the e-mail field and "Convidar" in Pessoas). Put a button beside it at the same
 * height: `Modifier.height(ControlSize.field)`, `shape = Radius.controlShape`.
 *
 * No floating label (it would not fit 44): say what goes in with [placeholder].
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DecoTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String? = null,
    enabled: Boolean = true,
    isError: Boolean = false,
    prefix: String? = null,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
) {
    val interaction = remember { MutableInteractionSource() }
    val colors = OutlinedTextFieldDefaults.colors()
    val style = MaterialTheme.typography.bodyMedium
    val textColor = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier.height(ControlSize.field),
        enabled = enabled,
        singleLine = true,
        textStyle = style.copy(color = textColor),
        cursorBrush = SolidColor(if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface),
        keyboardOptions = keyboardOptions,
        keyboardActions = keyboardActions,
        interactionSource = interaction,
        decorationBox = { inner ->
            OutlinedTextFieldDefaults.DecorationBox(
                value = value,
                innerTextField = inner,
                enabled = enabled,
                singleLine = true,
                visualTransformation = VisualTransformation.None,
                interactionSource = interaction,
                isError = isError,
                placeholder = placeholder?.let { { Text(it, style = style) } },
                prefix = prefix?.let { { Text(it, style = style, color = MaterialTheme.colorScheme.onSurfaceVariant) } },
                colors = colors,
                contentPadding = PaddingValues(horizontal = Spacing.lg),
                container = {
                    OutlinedTextFieldDefaults.Container(
                        enabled = enabled,
                        isError = isError,
                        interactionSource = interaction,
                        colors = colors,
                        shape = Radius.controlShape,
                    )
                },
            )
        },
    )
}
