package cx.deco.android.designsystem

import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import kotlinx.coroutines.launch

/**
 * What a [DecoSheet]'s content can do: [close] slides it down first. Not a layout scope, so `close()` reaches
 * through the columns and rows inside (which are layout scopes).
 */
class SheetScope internal constructor(private val onClose: (then: () -> Unit) -> Unit) {
    /**
     * Slides the sheet away, then runs [then] (open the room, show the dialog) and tells the owner it is gone.
     * A sheet removed by its owner's flag would vanish in one frame; this is the way out of a picked option.
     */
    fun close(then: () -> Unit = {}) = onClose(then)
}

/**
 * The app's bottom sheet: Material's, but an option picked inside closes it with the same slide as a swipe
 * down or a tap outside (Dex: "fechar" felt abrupt). Use [SheetScope.close] inside instead of flipping the
 * flag that shows it. [onDismiss] runs once the sheet is gone, however it went.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DecoSheet(
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    skipPartiallyExpanded: Boolean = false,
    containerColor: Color = BottomSheetDefaults.ContainerColor,
    /** null: no handle row, so the content starts at the sheet's top edge (it may draw its own handle over itself). */
    dragHandle: (@Composable () -> Unit)? = { BottomSheetDefaults.DragHandle() },
    content: @Composable SheetScope.() -> Unit,
) {
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = skipPartiallyExpanded)
    val scope = rememberCoroutineScope()
    val dismiss by rememberUpdatedState(onDismiss)
    ModalBottomSheet(onDismissRequest = onDismiss, modifier = modifier, sheetState = state, containerColor = containerColor, dragHandle = dragHandle) {
        val sheet = SheetScope { then ->
            scope.launch { state.hide() }.invokeOnCompletion {
                if (!state.isVisible) {
                    dismiss()
                    then()
                }
            }
        }
        sheet.content()
    }
}
