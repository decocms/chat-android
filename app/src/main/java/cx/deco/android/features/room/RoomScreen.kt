package cx.deco.android.features.room

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import cx.deco.android.R
import cx.deco.android.core.A11y
import cx.deco.android.core.chat.MAIN_THREAD
import cx.deco.android.designsystem.DecoTopBar
import cx.deco.android.features.chat.ChatPane

/**
 * A room. iOS: `App/Features/Room/` — RoomGate (access), RoomView (top bar,
 * status bar), ThreadsSheet, RoomPanes (Doc, Tasks, People, Files, Pins,
 * Decisions, Reminders, Search), AgentsPane, AppsPane/AppHost, ForwardSheet.
 * The conversation itself (timeline + composer) is [ChatPane] in `features/chat`.
 * Data: `GET /auth/room/<id>` for the gate, then a
 * [cx.deco.android.core.chat.RoomSession] from `LocalAppContainer.current.roomSession(...)`.
 */
@Composable
fun RoomScreen(
    roomId: String,
    threadId: String?,
    messageId: Long?,
    onBack: () -> Unit,
    onOpenProfile: (who: String) -> Unit,
) {
    Scaffold(
        modifier = Modifier.testTag(A11y.Room.ROOT),
        topBar = { DecoTopBar(stringResource(R.string.room_title), onBack = onBack, backTag = A11y.Room.BACK) },
    ) { padding ->
        ChatPane(roomId = roomId, threadId = threadId ?: MAIN_THREAD, modifier = Modifier.padding(padding))
    }
}
