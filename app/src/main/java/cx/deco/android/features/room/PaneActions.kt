package cx.deco.android.features.room

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon as M3Icon
import cx.deco.android.designsystem.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text as M3Text
import cx.deco.android.designsystem.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import cx.deco.android.core.ui.ControlSize
import cx.deco.android.core.ui.IconSize
import cx.deco.android.core.ui.Spacing

/**
 * The buttons a pane puts in its header ([RoomPane.Actions]): every one is [ControlSize.iconButton] tall, as the
 * room bar's round buttons, so the header is the same height whichever pane is open (Material's IconButton is 48
 * and its TextButton 40: Fixados, Arquivos and Apps had a taller header than Lembretes or Doc).
 */
object PaneAction {
    /** A round 40 button with a 20 icon (web `size-10`, the room bar's). */
    @Composable
    fun Icon(@DrawableRes icon: Int, description: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
        IconButton(onClick = onClick, enabled = enabled, modifier = modifier.size(ControlSize.iconButton)) {
            M3Icon(painterResource(icon), contentDescription = description, modifier = Modifier.size(IconSize.md))
        }
    }

    /** A text button, 40 tall ("Cancelar", "Concluído" while the doc is edited). */
    @Composable
    fun Text(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, strong: Boolean = false) {
        TextButton(
            onClick = onClick,
            enabled = enabled,
            modifier = modifier.height(ControlSize.button),
            contentPadding = PaddingValues(horizontal = Spacing.md),
        ) {
            M3Text(text, style = MaterialTheme.typography.labelLarge, fontWeight = if (strong) FontWeight.SemiBold else null)
        }
    }
}
