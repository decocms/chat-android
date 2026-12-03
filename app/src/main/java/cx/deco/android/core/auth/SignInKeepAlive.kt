package cx.deco.android.core.auth

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import cx.deco.android.R

/**
 * Keeps the app awake while the sign-in page is open in the browser.
 *
 * The code comes back through the 127.0.0.1 listener ([cx.deco.android.core.chat.LoopbackListener]),
 * so this process has to answer the browser's request. With the browser in front, Android
 * treats the app as the previous app for about a minute, then as cached, and about ten seconds
 * later freezes its process (the cached apps freezer, Android 13+; Android 15+ also cuts its
 * network). A frozen listener never answers: the page after "Permitir" loads until the
 * browser says "127.0.0.1 took too long to respond". Anyone slower than a minute on the
 * sign-in page (Google, 2FA) got stuck.
 *
 * A short foreground service (`shortService`, no Play declaration) holds the process out of
 * the cached state, so it is neither frozen nor cut off, until the sign-in ends: the callback,
 * then the code exchange. Android 14+ ends a short service after about 3 minutes ([onTimeout]),
 * and a sign-in that takes longer is back to the old behaviour; below 14 the service has no
 * type and no cap. It is started from
 * [AuthModel.Browser.open], while the app is still in front, as Android requires.
 */
class SignInKeepAlive : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) ServiceInfo.FOREGROUND_SERVICE_TYPE_SHORT_SERVICE else 0
        runCatching { ServiceCompat.startForeground(this, NOTIFICATION, notification(), type) }
            .onFailure { stopSelf() }
        return START_NOT_STICKY
    }

    /** API 34: the short service's time is up. Stopping now is what Android asks (else an ANR). */
    override fun onTimeout(startId: Int) {
        stopSelf()
    }

    /** API 35+: the same, with the type that timed out. */
    override fun onTimeout(startId: Int, fgsType: Int) {
        stopSelf()
    }

    private fun notification(): Notification {
        channel(this)
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(getString(R.string.login_signing_in))
            .setSilent(true)
            .setOngoing(true)
            .build()
    }

    companion object {
        private const val CHANNEL = "sign-in"
        private const val NOTIFICATION = 7302

        /** Call while the app is in front (Android refuses to start it from the background). */
        fun start(context: Context) {
            runCatching { ContextCompat.startForegroundService(context, Intent(context, SignInKeepAlive::class.java)) }
        }

        fun stop(context: Context) {
            runCatching { context.stopService(Intent(context, SignInKeepAlive::class.java)) }
        }

        private fun channel(context: Context) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
            val manager = context.getSystemService(NotificationManager::class.java) ?: return
            if (manager.getNotificationChannel(CHANNEL) != null) return
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL, context.getString(R.string.login_channel), NotificationManager.IMPORTANCE_LOW),
            )
        }
    }
}
