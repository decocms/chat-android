package cx.deco.android.designsystem

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import cx.deco.android.R
import cx.deco.android.core.A11y

/**
 * system.offline-reconnect: "Sem conexão" over the whole app while the device
 * has no network; the screens keep their last copy, and the sockets reconnect
 * (taking only what changed) as soon as it is back. The banner takes the
 * status bar's inset, so the screen below does not pad for it twice.
 */
@Composable
fun OfflineFrame(online: Boolean, content: @Composable () -> Unit) {
    Column {
        AnimatedVisibility(visible = !online, enter = expandVertically(), exit = shrinkVertically()) {
            Text(
                stringResource(R.string.offline_banner),
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xFF3A3A3A))
                    .statusBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 6.dp)
                    .testTag(A11y.System.OFFLINE),
                color = Color.White,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Medium,
                textAlign = TextAlign.Center,
            )
        }
        Box(if (online) Modifier else Modifier.consumeWindowInsets(WindowInsets.statusBars)) { content() }
    }
}
