package cx.deco.android.features.home

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import cx.deco.android.R
import cx.deco.android.core.A11y
import cx.deco.android.designsystem.Placeholder

/**
 * Home: the inbox of rooms. iOS: `App/Features/Home/` (HomeView, HomeModel,
 * InboxList, HomeRows, HomeSheets for new room / new message / edit, HomeScreens
 * for archived and company rooms). Data: `GET /api/inbox`, `/api/me`, `/ws-me`.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(onOpenRoom: (String) -> Unit, onOpenSettings: () -> Unit) {
    Scaffold(
        modifier = Modifier.testTag(A11y.Home.ROOT),
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.home_title)) },
                actions = {
                    TextButton(onClick = onOpenSettings, modifier = Modifier.testTag(A11y.Home.SETTINGS)) {
                        Text(stringResource(R.string.settings_title))
                    }
                },
            )
        },
    ) { padding ->
        Placeholder(stringResource(R.string.home_empty), Modifier.padding(padding))
    }
}
