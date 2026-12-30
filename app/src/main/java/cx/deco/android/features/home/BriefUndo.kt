package cx.deco.android.features.home

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import cx.deco.android.R
import cx.deco.android.core.chat.Brief
import cx.deco.android.core.ui.Spacing
import cx.deco.android.designsystem.Aviso
import cx.deco.android.designsystem.DecoSnackbar
import cx.deco.android.features.chat.LocalComposerTop
import kotlinx.coroutines.delay

/** The debug gallery keeps the bar on screen for its picture (no timer). */
val LocalBriefUndoHold = staticCompositionLocalOf { false }

/**
 * The 5 s "Desfazer" of the summary and its triage (decocms/chat#1763 `UndoBar`, mock v9; chat-ux `inbox.brief-undo`),
 * drawn as the DS's snackbar ([DecoSnackbar], ds-aviso): what was done to which thread ("Concluída · Plano do Q1") with
 * "Desfazer", and the ✕. A way back that did not go: "Não deu para desfazer." with "Tentar de novo", 10 s. Only the last
 * action; the model ([InboxBriefModel.undo]) keeps it, this draws it and runs its timer.
 */
@Composable
fun BriefUndoBar(undo: InboxBriefModel.Undo, model: InboxBriefModel, modifier: Modifier = Modifier) {
    // Its time ([InboxBriefModel.Undo.until]): 5 s, 10 s once failed; a way back on its way waits for its answer.
    val hold = LocalBriefUndoHold.current
    val timed = !hold && undo.phase != InboxBriefModel.UndoPhase.Sending
    LaunchedEffect(undo.id, undo.phase, hold) {
        if (!timed) return@LaunchedEffect
        delay(undo.until - System.currentTimeMillis())
        model.undoExpired(undo.id)
    }
    // Its time ran out while the summary was off screen: not even for a frame.
    if (timed && undo.until <= System.currentTimeMillis()) return
    val failed = undo.phase == InboxBriefModel.UndoPhase.Failed
    val what = stringResource(
        when (undo.did) {
            Brief.Did.Done -> R.string.brief_undo_done
            Brief.Did.Snoozed -> R.string.brief_undo_snoozed
            Brief.Did.Kept -> R.string.brief_undo_kept
            else -> R.string.brief_undo_dismissed
        },
    )
    DecoSnackbar(
        text = if (failed) stringResource(R.string.brief_undo_failed) else stringResource(R.string.brief_undo_what, what, undo.row.title),
        onClose = model::closeUndo,
        modifier = modifier.testTag(cx.deco.android.core.A11y.Brief.UNDO),
        action = stringResource(if (failed) R.string.chat_try_again else R.string.brief_undo),
        onAction = model::runUndo,
        icon = when {
            failed -> R.drawable.ic_room_alert_circle
            undo.did == Brief.Did.Done -> R.drawable.ic_chat_check
            undo.did == Brief.Did.Snoozed -> R.drawable.ic_brief_clock
            undo.did == Brief.Did.Kept -> R.drawable.ic_chat_close
            else -> R.drawable.ic_room_bell_off
        },
    )
}

/**
 * The bar over the summary, which is a message in the Inbox's timeline: a popup at the window's foot, centred, 16 above
 * the room's composer as the room's own snackbar ([LocalComposerTop]; the window's foot when there is none).
 */
@Composable
fun BriefUndoPopup(undo: InboxBriefModel.Undo, model: InboxBriefModel) {
    val composerTop = LocalComposerTop.current?.value
    val density = LocalDensity.current
    val lift = with(density) { Aviso.SNACKBAR_LIFT.roundToPx() }
    val foot = with(density) { (Aviso.SNACKBAR_LIFT + Spacing.xxl).roundToPx() }
    val position = object : PopupPositionProvider {
        override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset {
            val bottom = composerTop?.toInt()?.let { it - lift } ?: (windowSize.height - foot)
            return IntOffset((windowSize.width - popupContentSize.width) / 2, bottom - popupContentSize.height)
        }
    }
    Popup(popupPositionProvider = position, properties = PopupProperties(focusable = false, clippingEnabled = false)) {
        BriefUndoBar(undo, model, Modifier.padding(horizontal = Spacing.lg))
    }
}
