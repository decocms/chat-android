package cx.deco.android.designsystem

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import cx.deco.android.R
import cx.deco.android.core.A11y

/**
 * system.offline-reconnect outside a room (ds-aviso): the device has no network. The screens keep their last copy
 * and the sockets reconnect (taking only what changed) as soon as it is back. Said with the status chip ("Sem
 * conexão", `cloud-off`), over the screen under the status bar, without pushing it down: the dark banner across the
 * top is gone. When [roomTracksConnection] is true, the room shows its own chip above the composer.
 */
@Composable
fun OfflineFrame(online: Boolean, roomTracksConnection: Boolean, content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize()) {
        content()
        val reduced = rememberReducedMotion()
        val ms = if (reduced) Motion.REDUCED else Aviso.CHIP_MS
        AnimatedVisibility(
            visible = !online && !roomTracksConnection,
            modifier = Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = Aviso.CHIP_LIFT),
            enter = fadeIn(tween(ms)),
            exit = fadeOut(tween(ms)),
        ) {
            StatusChip(
                StatusChipLook(stringResource(R.string.chip_offline), offline = true),
                modifier = Modifier.testTag(A11y.System.OFFLINE),
                reducedMotion = reduced,
            )
        }
    }
}
