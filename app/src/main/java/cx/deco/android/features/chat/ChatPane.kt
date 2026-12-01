package cx.deco.android.features.chat

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import cx.deco.android.R
import cx.deco.android.core.A11y
import cx.deco.android.designsystem.Placeholder

/**
 * The conversation inside a room: the message list (timeline) and the composer.
 * iOS: `RoomView.timeline` + `composer`, `MessageRow`, `MarkdownText`,
 * `ComposerExtras`, `Interactive`. The room screen hosts it and owns the
 * [cx.deco.android.core.chat.RoomSession]; this pane draws `session.state`
 * for `session.thread` and calls `session.send/react/loadOlder`.
 */
@Composable
fun ChatPane(roomId: String, threadId: String, modifier: Modifier = Modifier) {
    Placeholder(stringResource(R.string.room_empty), modifier.testTag(A11y.Room.TIMELINE))
}
