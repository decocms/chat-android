package cx.deco.android

import android.content.ActivityNotFoundException
import android.content.Intent
import androidx.core.net.toUri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.lifecycle.lifecycleScope
import cx.deco.android.core.LocalAppContainer
import cx.deco.android.core.ui.LocalChatOrigin
import cx.deco.android.core.auth.AuthModel
import cx.deco.android.designsystem.DecoTheme
import cx.deco.android.navigation.DecoNavHost
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private var cancelCheck: Job? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            CompositionLocalProvider(LocalAppContainer provides deco, LocalChatOrigin provides deco.origin) {
                DecoTheme {
                    DecoNavHost(container = deco, onSignIn = { deco.auth.signIn(browser) })
                }
            }
        }
    }

    /**
     * Back from the browser while the listener still waits: the person closed the
     * tab. The callback reaches the listener before the app is brought forward,
     * so a short grace is enough to tell the two apart.
     */
    override fun onResume() {
        super.onResume()
        val auth = deco.auth
        if (!auth.awaitingBrowser) return
        cancelCheck?.cancel()
        cancelCheck = lifecycleScope.launch {
            delay(1_500)
            if (auth.awaitingBrowser) auth.cancelSignIn()
        }
    }

    private val browser = object : AuthModel.Browser {
        override fun open(url: String) {
            val uri = url.toUri()
            try {
                CustomTabsIntent.Builder().setShowTitle(true).build().launchUrl(this@MainActivity, uri)
            } catch (_: ActivityNotFoundException) {
                startActivity(Intent(Intent.ACTION_VIEW, uri))
            }
        }

        /**
         * The loopback page also links back here (`cx.deco.android://signed-in`),
         * for when Android does not let a background app come forward.
         */
        override fun bringAppToFront() {
            runCatching {
                startActivity(
                    Intent(this@MainActivity, MainActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
                )
            }
        }
    }
}
