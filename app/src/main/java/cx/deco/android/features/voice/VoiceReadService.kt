package cx.deco.android.features.voice

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import cx.deco.android.R
import cx.deco.android.core.Connectivity
import cx.deco.android.core.chat.MAIN_THREAD
import cx.deco.android.deco
import cx.deco.android.features.notifications.ConversationKey

/**
 * voice.readout: "Ouvir" on a conversation notification reads its messages aloud without opening the app. A short
 * foreground service (`shortService`: no microphone, no Play declaration; Android ends it after ~3 min), started by
 * the notification's button, as Android allows.
 */
class VoiceReadService : Service() {
    private var mouth: Mouth? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) ServiceInfo.FOREGROUND_SERVICE_TYPE_SHORT_SERVICE else 0
        channel(this)
        val shown = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_voice_wave)
            .setContentTitle(getString(R.string.voice_reading))
            .setSilent(true)
            .setOngoing(true)
            .build()
        if (runCatching { ServiceCompat.startForeground(this, NOTIFICATION, shown, type) }.isFailure) {
            stopSelf()
            return START_NOT_STICKY
        }
        val room = intent?.getStringExtra(EXTRA_ROOM)
        val thread = intent?.getStringExtra(EXTRA_THREAD) ?: MAIN_THREAD
        val conversation = room?.let { deco.conversations.get(ConversationKey(it, thread)) }
        val settings = VoiceHub.current?.settings ?: VoiceSettingsStore(this)
        val language = settings.value.value.language
        val text = conversation?.let { VoiceText.listen(it, voicePhrases(VoiceHub.localized(this, language)).words) }.orEmpty()
        if (text.isBlank()) {
            stopSelf()
            return START_NOT_STICKY
        }
        val voice = mouth ?: VoiceCloudMouth(
            AndroidMouth(
                this, language = { settings.value.value.language },
                rate = { settings.value.value.rate },
                usage = AudioAttributes.USAGE_ASSISTANT,
            ),
            VoiceCloudMouth.fetch(deco.api), AndroidCloudPlayer(AudioAttributes.USAGE_ASSISTANT),
            language = { settings.value.value.language }, rate = { settings.value.value.rate },
            enabled = { settings.value.value.cloud }, online = { Connectivity.online.value }, room = { room },
        ).also { mouth = it }
        voice.say(text) { stopSelf() }
        return START_NOT_STICKY
    }

    override fun onTimeout(startId: Int) {
        stopSelf()
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        stopSelf()
    }

    override fun onDestroy() {
        mouth?.release()
        mouth = null
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL = "voice-read"
        private const val NOTIFICATION = 7402
        private const val ACTION_READ = "cx.deco.android.voice.READ"
        private const val EXTRA_ROOM = "cx.deco.android.voice.ROOM"
        private const val EXTRA_THREAD = "cx.deco.android.voice.THREAD"

        /** The conversation notification's "Ouvir". */
        fun readIntent(context: Context, key: ConversationKey): PendingIntent = PendingIntent.getForegroundService(
            context, key.id.hashCode(),
            Intent(context, VoiceReadService::class.java).setAction(ACTION_READ).putExtra(EXTRA_ROOM, key.room).putExtra(EXTRA_THREAD, key.thread),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        private fun channel(context: Context) {
            val manager = context.getSystemService(NotificationManager::class.java) ?: return
            if (manager.getNotificationChannel(CHANNEL) != null) return
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL, context.getString(R.string.voice_channel), NotificationManager.IMPORTANCE_LOW),
            )
        }
    }
}
