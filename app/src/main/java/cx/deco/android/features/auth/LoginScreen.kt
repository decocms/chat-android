package cx.deco.android.features.auth

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import cx.deco.android.BuildConfig
import cx.deco.android.R
import cx.deco.android.core.A11y

/**
 * Sign-in. iOS: `App/Features/Auth/LoginView.swift` + `Core/Auth/AuthModel.swift`.
 *
 * Not wired yet: the button will run the loopback OAuth flow described in
 * `core/chat/ChatOAuth.kt`. Until then only debug builds can step past it, so
 * the other screens are reachable while they are being built.
 */
@Composable
fun LoginScreen(onSignedIn: () -> Unit) {
    Scaffold { padding ->
        Column(
            modifier = Modifier.fillMaxSize().padding(padding).padding(24.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Image(painterResource(R.drawable.ic_launcher_foreground), contentDescription = null, modifier = Modifier.size(120.dp))
            Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineMedium)
            Spacer(Modifier.height(8.dp))
            Text(
                stringResource(R.string.login_title),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(32.dp))
            Button(
                onClick = onSignedIn,
                enabled = BuildConfig.DEBUG,
                modifier = Modifier.testTag(A11y.Login.SIGN_IN),
            ) {
                Text(stringResource(R.string.login_button))
            }
            if (!BuildConfig.DEBUG) {
                Spacer(Modifier.height(12.dp))
                Text(stringResource(R.string.login_not_ready), style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}
