package cx.deco.android.features.account

import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.CancellationSignal
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import cx.deco.android.designsystem.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import cx.deco.android.R
import cx.deco.android.core.A11y
import cx.deco.android.core.AppLock

/**
 * The device's own unlock (biometrics, or the PIN/pattern/password), for the
 * local lock (account.device-lock). The framework's BiometricPrompt: no extra
 * library. Android 10+ (the device PIN as a fallback needs it); older devices
 * say it is not available.
 */
object DeviceAuth {
    fun available(context: Context): Boolean = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.R ->
            context.getSystemService(BiometricManager::class.java)
                ?.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL) ==
                BiometricManager.BIOMETRIC_SUCCESS
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q ->
            context.getSystemService(KeyguardManager::class.java)?.isDeviceSecure == true
        else -> false
    }

    /** Asks the person to unlock; [done] gets whether they did. */
    fun prompt(activity: Activity, title: String, done: (Boolean) -> Unit) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return done(false)
        val builder = BiometricPrompt.Builder(activity).setTitle(title)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            builder.setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL)
        } else {
            @Suppress("DEPRECATION")
            builder.setDeviceCredentialAllowed(true)
        }
        runCatching {
            builder.build().authenticate(
                CancellationSignal(),
                activity.mainExecutor,
                object : BiometricPrompt.AuthenticationCallback() {
                    override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = done(true)
                    override fun onAuthenticationError(errorCode: Int, errString: CharSequence) = done(false)
                },
            )
        }.onFailure { done(false) }
    }
}

/**
 * Covers the app while [lock] is locked: "deco.chat está travado" and
 * "Desbloquear", which asks for the device's unlock (asked once on show).
 * Back leaves the app instead of revealing it. iOS: `LockView`.
 */
@Composable
fun LockScreen(lock: AppLock) {
    val context = LocalContext.current
    val activity = context as? Activity
    val title = stringResource(R.string.lock_prompt)
    val unlock = remember(activity) {
        { activity?.let { DeviceAuth.prompt(it, title) { ok -> if (ok) lock.unlock() } } ?: Unit }
    }
    BackHandler { activity?.moveTaskToBack(true) }
    LaunchedEffect(Unit) { unlock() }
    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            // Swallow touches: nothing underneath is reachable.
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
            .padding(32.dp)
            .testTag(A11y.Account.LOCK),
        verticalArrangement = Arrangement.spacedBy(18.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Image(painterResource(R.drawable.ic_launcher_foreground), contentDescription = null, modifier = Modifier.size(96.dp))
        Text(stringResource(R.string.lock_title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        Button(onClick = unlock, modifier = Modifier.height(48.dp).testTag(A11y.Account.UNLOCK)) {
            Text(stringResource(R.string.lock_unlock))
        }
    }
}
