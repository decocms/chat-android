package cx.deco.android.features.account

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ListItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import cx.deco.android.R
import cx.deco.android.core.A11y
import cx.deco.android.designsystem.DecoTopBar

/** Settings. iOS: `App/Features/Account/SettingsView.swift` (theme, lock, agents, cloud, sign out). */
@Composable
fun SettingsScreen(onBack: () -> Unit, onOpenProfile: () -> Unit) {
    Scaffold(
        modifier = Modifier.testTag(A11y.Settings.ROOT),
        topBar = { DecoTopBar(stringResource(R.string.settings_title), onBack = onBack) },
    ) { padding ->
        Column(Modifier.padding(padding)) {
            ListItem(
                headlineContent = { Text(stringResource(R.string.profile_title)) },
                modifier = Modifier.testTag(A11y.Settings.PROFILE).clickable(onClick = onOpenProfile),
            )
        }
    }
}
