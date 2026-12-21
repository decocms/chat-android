package cx.deco.android.features.account

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import cx.deco.android.designsystem.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import cx.deco.android.designsystem.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import cx.deco.android.R
import cx.deco.android.core.A11y
import cx.deco.android.designsystem.DecoColors
import cx.deco.android.designsystem.DecoSheet
import java.net.URLEncoder

/**
 * Account deletion is a request by email (Dex: "pode ser simplesmente um pedido que o usuário manda ao e-mail"):
 * the team confirms and deletes within 30 days. [PAGE] is the same flow on the site, and the URL Google Play
 * lists as the app's account-deletion link.
 */
object DeleteAccount {
    const val EMAIL = "contato@decocms.com"
    /** Fixed, not translated: the team filters requests on it. */
    const val SUBJECT = "Excluir conta deco.chat"
    const val PAGE = "https://www.decocms.com/delete-account"

    /** `mailto:` with subject and body, percent-encoded (RFC 6068: a space is %20, never `+`). */
    fun mailto(body: String): String = "mailto:$EMAIL?subject=${encode(SUBJECT)}&body=${encode(body)}"

    private fun encode(s: String): String = URLEncoder.encode(s, "UTF-8").replace("+", "%20")

    /** An email app with the request filled in; extras too, for apps that ignore the mailto query. */
    fun emailIntent(body: String): Intent =
        Intent(Intent.ACTION_SENDTO, mailto(body).toUri())
            .putExtra(Intent.EXTRA_EMAIL, arrayOf(EMAIL))
            .putExtra(Intent.EXTRA_SUBJECT, SUBJECT)
            .putExtra(Intent.EXTRA_TEXT, body)

    /** Opens the email app; with none installed, the page, which explains the same request. */
    fun sendRequest(context: Context, body: String) {
        try {
            context.startActivity(emailIntent(body))
        } catch (_: ActivityNotFoundException) {
            openPage(context)
        }
    }

    fun openPage(context: Context) {
        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, PAGE.toUri())) }
    }
}

/** account.delete: "Excluir conta" › a sheet that explains the request › email or the page. */
@Composable
internal fun DeleteAccountRow(email: String) {
    var open by remember { mutableStateOf(false) }
    Column(Modifier.padding(top = 8.dp)) {
        LabeledRow(stringResource(R.string.delete_account)) {
            OutlinedButton(onClick = { open = true }, modifier = Modifier.testTag(A11y.Account.DELETE_ACCOUNT)) {
                Text(stringResource(R.string.delete_account_action), color = DecoColors.destructive)
            }
        }
        Text(stringResource(R.string.delete_account_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    if (open) DeleteAccountSheet(email, onDismiss = { open = false })
}

@Composable
private fun DeleteAccountSheet(email: String, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val body = stringResource(R.string.delete_account_mail_body, email)
    DecoSheet(onDismiss = onDismiss, skipPartiallyExpanded = true, modifier = Modifier.testTag(A11y.Account.DELETE_ACCOUNT_SHEET)) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 24.dp).navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(stringResource(R.string.delete_account_title), style = MaterialTheme.typography.titleLarge)
            Text(stringResource(R.string.delete_account_text, DeleteAccount.EMAIL), style = MaterialTheme.typography.bodyMedium)
            Text(stringResource(R.string.delete_account_kept), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Button(
                onClick = { close { DeleteAccount.sendRequest(context, body) } },
                colors = ButtonDefaults.buttonColors(containerColor = DecoColors.destructive),
                modifier = Modifier.fillMaxWidth().testTag(A11y.Account.DELETE_ACCOUNT_EMAIL),
            ) { Text(stringResource(R.string.delete_account_send)) }
            OutlinedButton(
                onClick = { close { DeleteAccount.openPage(context) } },
                modifier = Modifier.fillMaxWidth().testTag(A11y.Account.DELETE_ACCOUNT_DETAILS),
            ) { Text(stringResource(R.string.delete_account_details)) }
        }
    }
}
