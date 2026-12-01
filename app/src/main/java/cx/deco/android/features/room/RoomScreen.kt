package cx.deco.android.features.room

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import cx.deco.android.R
import cx.deco.android.core.A11y
import cx.deco.android.designsystem.DecoTopBar
import cx.deco.android.designsystem.Placeholder

/**
 * A room. iOS: `App/Features/Room/` — RoomGate (access), RoomView + MessageRow,
 * ThreadsSheet, composer (ComposerExtras), Interactive (cards, choices, polls),
 * ForwardSheet, RoomPanes (Doc, Tasks, People, Files, Pins, Decisions,
 * Reminders, Search), AgentsPane, AppsPane/AppHost.
 * Data: `GET /auth/room/<id>`, then the socket `/ws/<id>?t=<thread>`
 * (JSON-RPC 2.0, see chat-desktop `docs/socket.md`).
 */
@Composable
fun RoomScreen(roomId: String, onBack: () -> Unit) {
    Scaffold(
        modifier = Modifier.testTag(A11y.Room.ROOT),
        topBar = { DecoTopBar(stringResource(R.string.room_title), onBack = onBack, backTag = A11y.Room.BACK) },
    ) { padding ->
        Placeholder(stringResource(R.string.room_empty), Modifier.padding(padding))
    }
}
