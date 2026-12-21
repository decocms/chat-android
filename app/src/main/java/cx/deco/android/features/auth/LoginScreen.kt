package cx.deco.android.features.auth

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import cx.deco.android.designsystem.Button
import cx.deco.android.designsystem.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import cx.deco.android.R
import cx.deco.android.core.A11y
import cx.deco.android.core.auth.AuthModel
import cx.deco.android.core.chat.AuthException
import cx.deco.android.designsystem.DecoColors

/** The iOS `AuthError` wording. */
@Composable
private fun failureText(error: Throwable): String = when (error) {
    is AuthException.StateMismatch -> stringResource(R.string.auth_state_mismatch)
    is AuthException.MissingCode -> stringResource(R.string.auth_missing_code)
    is AuthException.Server -> error.description ?: error.error
    is AuthException.Http -> stringResource(R.string.auth_http, error.step, error.status)
    is java.io.IOException -> stringResource(R.string.auth_offline)
    else -> error.message ?: error.toString()
}

/**
 * Sign-in. iOS: `App/Features/Auth/LoginView.swift`. The button runs the
 * loopback OAuth flow in [AuthModel]; the browser is a Custom Tab.
 */
@Composable
fun LoginScreen(
    state: AuthModel.State,
    onSignIn: () -> Unit,
    /** session.expiry (decocms/chat#1495): the server ended the session; say so instead of a bare sign-in. */
    sessionEnded: Boolean = false,
) {
    val signingIn = state == AuthModel.State.SigningIn
    val failed = state as? AuthModel.State.Failed
    Scaffold { padding ->
        Column(
            modifier = Modifier.fillMaxSize().padding(padding).padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.weight(1f))
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.testTag(A11y.Auth.TITLE)) {
                Image(painterResource(R.drawable.ic_launcher_foreground), contentDescription = null, modifier = Modifier.size(120.dp))
                Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(8.dp))
                Text(
                    stringResource(R.string.login_title),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
            Spacer(Modifier.weight(1f))
            if (failed == null && sessionEnded && !signingIn) {
                Text(
                    stringResource(R.string.login_session_ended),
                    color = DecoColors.destructive,
                    style = MaterialTheme.typography.bodySmall,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.testTag(A11y.Auth.ERROR).padding(bottom = 14.dp),
                )
            }
            if (failed != null) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.testTag(A11y.Auth.ERROR).padding(bottom = 14.dp),
                ) {
                    Text(stringResource(R.string.login_failed), color = DecoColors.destructive, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodySmall)
                    Text(failureText(failed.error), color = DecoColors.destructive, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
                }
            }
            Button(
                onClick = onSignIn,
                enabled = !signingIn,
                modifier = Modifier.fillMaxWidth().height(50.dp).testTag(A11y.Auth.SIGN_IN),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                    if (signingIn) {
                        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(8.dp))
                    }
                    Text(
                        stringResource(
                            when {
                                signingIn -> R.string.login_signing_in
                                failed?.pageFailed == true -> R.string.login_retry
                                else -> R.string.login_button
                            },
                        ),
                    )
                }
            }
            Spacer(Modifier.height(14.dp))
            Text(stringResource(R.string.login_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(16.dp))
        }
    }
}
