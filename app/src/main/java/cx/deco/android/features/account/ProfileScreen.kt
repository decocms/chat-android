package cx.deco.android.features.account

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
 * A person's card (profile.page, profile.person-card). iOS:
 * `App/Features/Account/ProfileView.swift` (`/auth/profile/<who>`). [who] is an
 * email or a handle; null = you (`LocalAppContainer.current.me`).
 */
@Composable
fun ProfileScreen(who: String?, onBack: () -> Unit) {
    Scaffold(
        modifier = Modifier.testTag(A11y.Profile.ROOT),
        topBar = { DecoTopBar(stringResource(R.string.profile_title), onBack = onBack) },
    ) { padding ->
        Placeholder(stringResource(R.string.profile_title), Modifier.padding(padding))
    }
}
