package cx.deco.android.features.voice

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.content.res.Resources
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.os.IBinder
import android.view.KeyEvent
import androidx.core.app.NotificationCompat
import androidx.core.app.Person
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.IconCompat
import cx.deco.android.MainActivity
import cx.deco.android.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * voice.background: the voice session as a call. A foreground service of type microphone, started from the voice
 * screen (in the foreground, as Android requires), keeps the microphone and the voice going with the app minimized
 * or the screen locked. Its notification is a call's (CallStyle, ongoing): the destination, what the voice is doing,
 * Desligar and Silenciar; a tap opens the voice screen.
 *
 * voice.headset: a media session takes the headset's button (play/pause, a wired headset's hook): it cuts the voice,
 * else it mutes or unmutes.
 */
class VoiceService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var watching: Job? = null
    private var media: MediaSession? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        channel(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val hub = VoiceHub.current
        when (intent?.action) {
            ACTION_HANG_UP -> hub?.hangUp()
            ACTION_MUTE -> hub?.mute()
        }
        val model = hub?.model?.value
        if (model == null) {
            // Nothing to keep alive (hung up already); Android still wants the promised startForeground first.
            promote(null)
            stopSelf()
            return START_NOT_STICKY
        }
        promote(model)
        mediaSession(hub)
        if (watching == null) {
            watching = scope.launch {
                hub.model.collectLatest { current ->
                    if (current == null) return@collectLatest
                    current.state.map { Shown.of(it) }.distinctUntilChanged().collect { promote(current) }
                }
            }
        }
        return START_NOT_STICKY
    }

    /** What the notification shows; it is posted again only when this changes. */
    private data class Shown(val status: VoiceStatus, val muted: Boolean, val dest: String?) {
        companion object {
            fun of(state: VoiceState) = Shown(VoiceStatus.of(state), state.muted, state.dest?.title)
        }
    }

    private fun promote(model: VoiceModel?) {
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE else 0
        runCatching { ServiceCompat.startForeground(this, NOTIFICATION, notification(model), type) }
            .onFailure { stopSelf() }
    }

    private fun notification(model: VoiceModel?): Notification {
        val res = resources
        val state = model?.state?.value
        val who = Person.Builder()
            .setName(state?.dest?.title ?: res.getString(R.string.voice_title))
            .setIcon(IconCompat.createWithResource(this, R.drawable.ic_voice_wave))
            .setImportant(true)
            .build()
        val hangUp = action(this, ACTION_HANG_UP, 2)
        val builder = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_voice_wave)
            .setContentTitle(state?.dest?.title ?: res.getString(R.string.voice_title))
            .setContentText(state?.let { statusLine(res, VoiceStatus.of(it)) }.orEmpty())
            .setStyle(NotificationCompat.CallStyle.forOngoingCall(who, hangUp))
            .setOngoing(true)
            .setSilent(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setContentIntent(openVoice(this))
        if (state != null) {
            builder.addAction(
                if (state.muted) R.drawable.ic_call_mic else R.drawable.ic_call_mic_off,
                res.getString(if (state.muted) R.string.voice_unmute else R.string.voice_mute),
                action(this, ACTION_MUTE, 1),
            )
        }
        return builder.build()
    }

    private fun mediaSession(hub: VoiceHub) {
        if (media != null) return
        val session = MediaSession(this, "deco.chat voice")
        session.setCallback(object : MediaSession.Callback() {
            override fun onMediaButtonEvent(mediaButtonIntent: Intent): Boolean {
                val key = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    mediaButtonIntent.getParcelableExtra(Intent.EXTRA_KEY_EVENT, KeyEvent::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    mediaButtonIntent.getParcelableExtra(Intent.EXTRA_KEY_EVENT)
                }
                if (key != null && VoiceKeys.talks(key.keyCode)) {
                    if (key.action == KeyEvent.ACTION_DOWN && key.repeatCount == 0) hub.button()
                    return true
                }
                return super.onMediaButtonEvent(mediaButtonIntent)
            }

            override fun onPlay() = hub.button()
            override fun onPause() = hub.button()
            override fun onStop() = hub.hangUp()
        })
        session.setPlaybackState(
            PlaybackState.Builder()
                .setActions(PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE or PlaybackState.ACTION_STOP)
                .setState(PlaybackState.STATE_PLAYING, 0, 1f)
                .build(),
        )
        session.isActive = true
        media = session
    }

    override fun onDestroy() {
        scope.cancel()
        media?.run {
            isActive = false
            release()
        }
        media = null
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL = "voice"
        private const val NOTIFICATION = 7401
        private const val ACTION_HANG_UP = "cx.deco.android.voice.HANG_UP"
        private const val ACTION_MUTE = "cx.deco.android.voice.MUTE"

        /** MainActivity opens the voice screen for this action (the notification, the tile, the shortcut). */
        const val ACTION_OPEN = "cx.deco.android.action.VOICE"

        fun start(context: Context) {
            runCatching { ContextCompat.startForegroundService(context, Intent(context, VoiceService::class.java)) }
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, VoiceService::class.java))
        }

        fun openVoice(context: Context): PendingIntent = PendingIntent.getActivity(
            context, 0,
            Intent(context, MainActivity::class.java).setAction(ACTION_OPEN).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        private fun action(context: Context, action: String, code: Int): PendingIntent = PendingIntent.getService(
            context, code, Intent(context, VoiceService::class.java).setAction(action), PendingIntent.FLAG_IMMUTABLE,
        )

        /** The status line (the notification's and the screen's). */
        fun statusLine(res: Resources, status: VoiceStatus): String = when (status) {
            VoiceStatus.Muted -> res.getString(R.string.voice_status_muted)
            VoiceStatus.Listening -> res.getString(R.string.voice_status_listening)
            VoiceStatus.Routing -> res.getString(R.string.voice_status_routing)
            is VoiceStatus.Confirming -> res.getString(R.string.voice_status_confirming, status.title)
            is VoiceStatus.Sending -> res.getString(R.string.voice_status_sending, status.title)
            VoiceStatus.Ending -> res.getString(R.string.voice_status_ending)
            VoiceStatus.Waiting -> res.getString(R.string.voice_status_waiting)
            VoiceStatus.Working -> res.getString(R.string.voice_status_working)
            VoiceStatus.Speaking -> res.getString(R.string.voice_status_speaking)
        }

        private fun channel(context: Context) {
            val manager = context.getSystemService(NotificationManager::class.java)
            if (manager.getNotificationChannel(CHANNEL) != null) return
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL, context.getString(R.string.voice_channel), NotificationManager.IMPORTANCE_LOW),
            )
        }
    }
}

/** voice.headset: which keys of a headset or a car are its button. Pure. */
object VoiceKeys {
    fun talks(keyCode: Int): Boolean = keyCode == KeyEvent.KEYCODE_HEADSETHOOK || keyCode == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE ||
        keyCode == KeyEvent.KEYCODE_MEDIA_PLAY || keyCode == KeyEvent.KEYCODE_MEDIA_PAUSE
}
