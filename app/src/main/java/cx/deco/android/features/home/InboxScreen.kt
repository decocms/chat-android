package cx.deco.android.features.home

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
 * "Esperando você" (inbox.global): asks, reviews and mentions across rooms,
 * from `GET /api/inbox`. iOS: `App/Features/Home/InboxList.swift` (there it
 * is the Home's third chip; here also a route of its own).
 */
@Composable
fun InboxScreen(onBack: () -> Unit, onOpenRoom: (roomId: String, threadId: String?) -> Unit) {
    Scaffold(
        modifier = Modifier.testTag(A11y.Inbox.LIST),
        topBar = { DecoTopBar(stringResource(R.string.inbox_title), onBack = onBack) },
    ) { padding ->
        Placeholder(stringResource(R.string.inbox_title), Modifier.padding(padding))
    }
}
