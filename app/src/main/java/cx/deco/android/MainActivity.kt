package cx.deco.android

import android.content.ActivityNotFoundException
import android.content.Context
import android.graphics.Color
import android.content.Intent
import androidx.core.net.toUri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import cx.deco.android.core.AppLanguage
import cx.deco.android.core.Connectivity
import cx.deco.android.core.LocalAppContainer
import cx.deco.android.designsystem.OfflineFrame
import cx.deco.android.features.notifications.NotificationLinks
import cx.deco.android.features.account.LockScreen
import cx.deco.android.core.ui.LocalChatOrigin
import cx.deco.android.core.auth.AuthModel
import cx.deco.android.core.auth.SignInKeepAlive
import cx.deco.android.designsystem.DecoTheme
import cx.deco.android.navigation.DecoNavHost
import cx.deco.android.features.notifications.AskNotificationsOnce
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private var cancelCheck: Job? = null

    /** navigation.deep-links: the last link this activity was opened with, until the nav host takes it. */
    private val link = MutableStateFlow<String?>(null)

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        take(intent)
        openCall(intent)
        openVoice(intent)
    }

    /** voice.entry: the voice mode's notification, Quick Settings tile or launcher shortcut (features/voice). */
    private fun openVoice(intent: Intent?) {
        if (intent?.action != cx.deco.android.features.voice.VoiceService.ACTION_OPEN) return
        intent.action = null
        cx.deco.android.features.voice.VoiceHub.of(this).show(null)
    }

    private fun take(intent: Intent?) {
        // A notification's tap (features/notifications): DecoNavHost opens its room.
        if (NotificationLinks.handle(intent)) return
        if (intent?.action == Intent.ACTION_VIEW) intent.dataString?.takeIf { it.startsWith("http") }?.let { link.value = it }
    }

    /** Before Android 13, the language picked in Configurações (13+: the system's per-app locale). */
    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(AppLanguage.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) take(intent)
        openCall(intent)
        if (savedInstanceState == null) openVoice(intent)
        enableEdgeToEdge()
        setContent {
            // system.theme: Automático / Claro / Escuro, applied at once, system bars included.
            val theme by deco.prefs.theme.collectAsStateWithLifecycle()
            val dark = theme.dark(isSystemInDarkTheme())
            LaunchedEffect(dark) {
                val bars = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { dark }
                enableEdgeToEdge(statusBarStyle = bars, navigationBarStyle = bars)
            }
            val online by Connectivity.online.collectAsStateWithLifecycle()
            val locked by deco.lock.locked.collectAsStateWithLifecycle()
            val auth by deco.auth.state.collectAsStateWithLifecycle()
            CompositionLocalProvider(LocalAppContainer provides deco, LocalChatOrigin provides deco.origin) {
                DecoTheme(dark = dark) {
                    OfflineFrame(online) {
                        DecoNavHost(
                            container = deco,
                            onSignIn = { deco.auth.signIn(browser) },
                            link = link,
                            onLinkTaken = { link.value = null },
                        )
                    }
                    // notifications.push: Android 13+ asks once, the first time the app opens signed in.
                    if (auth == AuthModel.State.SignedIn && !locked) AskNotificationsOnce()
                    // account.device-lock: over everything, only while signed in.
                    if (locked && auth == AuthModel.State.SignedIn) LockScreen(deco.lock)
                }
            }
        }
    }

    /** The ongoing call's notification was tapped: back to its stage (features/call). */
    private fun openCall(intent: Intent?) {
        // Atender on a DM's call notification: the DM's stage, whose pane joins (features/call RingNotification).
        intent?.getStringExtra(cx.deco.android.features.call.RingNotification.EXTRA_ANSWER)?.let { room ->
            intent.removeExtra(cx.deco.android.features.call.RingNotification.EXTRA_ANSWER)
            cx.deco.android.features.call.RingNotification.cancel(this, room)
            cx.deco.android.features.call.CallHub.of(this).openStage(room)
            return
        }
        val room = intent?.getStringExtra(cx.deco.android.features.call.CallService.EXTRA_ROOM) ?: return
        intent.removeExtra(cx.deco.android.features.call.CallService.EXTRA_ROOM)
        cx.deco.android.features.call.CallHub.current?.openStage(room)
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
            // While the page is open the app sits behind the browser: unless it stays awake, Android
            // freezes it after ~1 min and the 127.0.0.1 callback never gets an answer (SignInKeepAlive).
            SignInKeepAlive.start(applicationContext)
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

        override fun finished() {
            SignInKeepAlive.stop(applicationContext)
        }
    }
}
