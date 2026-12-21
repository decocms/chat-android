package cx.deco.android.features.notifications

import cx.deco.android.core.ui.TouchSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.wrapContentHeight
import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import cx.deco.android.designsystem.OutlinedButton
import cx.deco.android.designsystem.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cx.deco.android.R
import cx.deco.android.core.A11y
import cx.deco.android.core.ui.Spacing
import cx.deco.android.deco

/**
 * The two alert rows of Configurações › Este aparelho, as the web's DeviceAlerts:
 * **Notificações** (asks the system on Android 13+; when blocked, says so and
 * shows how to allow, notifications.blocked-help) and **Som** (notifications.sound).
 */
@Composable
fun DeviceAlertRows(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val alerts = context.deco.alerts
    val prefs = alerts.prefs
    val wanted by prefs.notifications.collectAsStateWithLifecycle()
    val sound by prefs.sound.collectAsStateWithLifecycle()
    val push by alerts.pushActive.collectAsStateWithLifecycle()
    var permission by remember { mutableStateOf(SystemNotifications.permission(context, prefs.asked)) }
    // Back from the system's settings: the person may have allowed (or blocked) it there.
    LifecycleResumeEffect(Unit) {
        permission = SystemNotifications.permission(context, prefs.asked)
        onPauseOrDispose { }
    }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        prefs.asked = true
        permission = SystemNotifications.permission(context, prefs.asked)
        if (granted) alerts.enabled()
    }
    val on = wanted && permission == Permission.Granted

    Column(modifier.padding(top = Spacing.md)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.alerts_notifications), style = MaterialTheme.typography.bodyLarge)
                Text(
                    stringResource(
                        when {
                            permission == Permission.Blocked -> R.string.alerts_denied
                            on && !push -> R.string.alerts_notifications_hint_poll
                            else -> R.string.alerts_notifications_hint
                        },
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (permission == Permission.Blocked) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag(A11y.Account.NOTIFICATIONS_HINT),
                )
            }
            Spacer(Modifier.width(Spacing.lg))
            Switch(
                checked = on,
                enabled = permission != Permission.Blocked || on,
                onCheckedChange = { want ->
                    when {
                        !want -> prefs.setNotifications(false)
                        permission == Permission.Granted -> alerts.enabled()
                        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> ask.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                },
                modifier = Modifier.testTag(A11y.Account.NOTIFICATIONS),
            )
        }
        if (permission == Permission.Blocked) BlockedHelp()

        Row(Modifier.fillMaxWidth().padding(top = Spacing.lg), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.alerts_sound), style = MaterialTheme.typography.bodyLarge)
                Text(stringResource(R.string.alerts_sound_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.width(Spacing.lg))
            Switch(checked = sound, onCheckedChange = prefs::setSound, modifier = Modifier.testTag(A11y.Account.SOUND))
        }
    }
}

/** notifications.blocked-help: "Como permitir" opens the steps and a button to the system's page. */
@Composable
private fun BlockedHelp() {
    val context = LocalContext.current
    var open by remember { mutableStateOf(false) }
    Column(Modifier.padding(top = Spacing.xs)) {
        Text(
            stringResource(R.string.alerts_how_allow),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.primary,
            // A link line is still a 48 dp touch target.
            modifier = Modifier.heightIn(min = TouchSize.min).clickable { open = !open }.wrapContentHeight(Alignment.CenterVertically)
                .testTag(A11y.Account.NOTIFICATIONS_HELP),
        )
        if (open) {
            Text(stringResource(R.string.alerts_allow_steps), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            OutlinedButton(
                onClick = { runCatching { context.startActivity(SystemNotifications.settingsIntent(context)) } },
                modifier = Modifier.padding(top = Spacing.xs).testTag(A11y.Account.NOTIFICATIONS_SETTINGS),
            ) { Text(stringResource(R.string.alerts_open_settings)) }
        }
    }
}
