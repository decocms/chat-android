package cx.deco.android.features.call

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import cx.deco.android.MainActivity
import cx.deco.android.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * The ongoing call (call.persist): a foreground service while I am in a call, so it goes on with
 * the app in the background or the screen off. Its notification says where the call is and has
 * Silenciar and Desligar; a tap brings the app back to the call. Its type follows what the call
 * uses: the microphone, the camera, the screen.
 */
class CallService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var projecting = false
    private var watching: kotlinx.coroutines.Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        channel(this)
        instance = this
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val hub = CallHub.current
        when (intent?.action) {
            ACTION_HANG_UP -> hub?.leave()
            ACTION_MUTE -> hub?.live?.value?.session?.toggleMute()
        }
        val live = hub?.live?.value
        if (hub == null || live == null) {
            // Nothing to keep alive; Android still wants the promised startForeground first.
            promote(null, CallView())
            stopSelf()
            return START_NOT_STICKY
        }
        promote(live, live.session.view.value)
        if (watching == null) {
            watching = scope.launch {
                hub.live.collectLatest { call ->
                    var shared = false
                    call?.session?.view?.collect { view ->
                        // The share ended, or the budget refused it: the projection type goes.
                        if ((shared && !view.sharing) || view.limit) projecting = false
                        shared = view.sharing
                        promote(call, view)
                    }
                }
            }
        }
        return START_NOT_STICKY
    }

    private fun promote(call: LiveCall?, view: CallView) {
        var type = 0
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            type = ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            if (view.camera) type = type or ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA
            if (projecting || view.sharing) type = type or ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
        }
        val shown = notification(call, view)
        // A type Android refuses now (the camera's permission was taken back): the microphone alone.
        runCatching { ServiceCompat.startForeground(this, NOTIFICATION, shown, type) }
            .recoverCatching {
                val mic = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE else 0
                ServiceCompat.startForeground(this, NOTIFICATION, shown, mic)
            }
            .onFailure { stopSelf() }
    }

    private fun notification(call: LiveCall?, view: CallView): Notification {
        val open = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP).putExtra(EXTRA_ROOM, call?.room),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        fun action(action: String, code: Int) = PendingIntent.getService(
            this, code, Intent(this, CallService::class.java).setAction(action), PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_call_phone)
            .setContentTitle(getString(R.string.call_notification_title))
            .setContentText(call?.title.orEmpty())
            .setOngoing(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setContentIntent(open)
            .addAction(
                if (view.muted) R.drawable.ic_call_mic else R.drawable.ic_call_mic_off,
                getString(if (view.muted) R.string.call_unmute else R.string.call_mute),
                action(ACTION_MUTE, 1),
            )
            .addAction(R.drawable.ic_call_end, getString(R.string.call_hang_up), action(ACTION_HANG_UP, 2))
            .build()
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL = "call"
        private const val NOTIFICATION = 7301
        private const val ACTION_HANG_UP = "cx.deco.android.call.HANG_UP"
        private const val ACTION_MUTE = "cx.deco.android.call.MUTE"
        /** The room of the call, on the notification's tap (MainActivity may open its stage). */
        const val EXTRA_ROOM = "cx.deco.android.call.ROOM"

        fun start(context: Context) {
            runCatching { ContextCompat.startForegroundService(context, Intent(context, CallService::class.java)) }
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, CallService::class.java))
        }

        @Volatile private var instance: CallService? = null

        /**
         * Before a screen capture starts, the service takes the media projection type, at once: Android
         * refuses the capture otherwise. false: no service is running (the capture would be refused).
         */
        fun projecting(on: Boolean): Boolean {
            val service = instance ?: return false
            service.projecting = on
            val live = CallHub.current?.live?.value ?: return false
            service.promote(live, live.session.view.value)
            return true
        }

        private fun channel(context: Context) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
            val manager = context.getSystemService(NotificationManager::class.java)
            if (manager.getNotificationChannel(CHANNEL) != null) return
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL, context.getString(R.string.call_channel), NotificationManager.IMPORTANCE_LOW),
            )
        }
    }
}
