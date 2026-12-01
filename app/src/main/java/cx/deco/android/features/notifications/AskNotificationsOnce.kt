package cx.deco.android.features.notifications

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalContext
import cx.deco.android.deco

/**
 * The first time the app opens signed in, Android 13+ asks once for notifications, as
 * the web asks once for the browser's. Yes turns Notificações on, which registers the
 * FCM token right away ([DeviceAlerts]); no leaves it off. Remembered in [AlertPrefs.prompted],
 * so it never asks again: after that only the switch in Configurações › Este aparelho asks.
 */
@Composable
fun AskNotificationsOnce() {
    val context = LocalContext.current
    val alerts = context.deco.alerts
    val prefs = alerts.prefs
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        prefs.asked = true
        if (granted) alerts.enabled()
    }
    LaunchedEffect(Unit) {
        if (!shouldAskOnce(Build.VERSION.SDK_INT, prefs.prompted, prefs.notifications.value, SystemNotifications.permission(context, prefs.asked))) return@LaunchedEffect
        prefs.prompted = true
        ask.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
}

/**
 * Pure, for the tests: only on Android 13+ (older versions never ask), only once, only when
 * Notificações is off and the system can still show its dialog (not granted, not blocked).
 */
fun shouldAskOnce(sdk: Int, prompted: Boolean, on: Boolean, permission: Permission): Boolean =
    sdk >= Build.VERSION_CODES.TIRAMISU && !prompted && !on && permission == Permission.Ask
