package cx.deco.android.features.notifications

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * notifications.sound: a chime and a short buzz when something in another room
 * is for you (/ws-me `alert`), unless that room is on screen. iOS: `Chime`
 * (App/Core/Prefs.swift); the sound is the web's (web/features/notifications/audio.ts):
 * two sine notes, A5 then E6 120 ms later, each rising in 20 ms and fading out by 500 ms.
 */
object ChimeTone {
    const val SAMPLE_RATE = 22_050
    /** (frequency Hz, start s). */
    val NOTES = listOf(880.0 to 0.0, 1318.5 to 0.12)
    private const val RISE = 0.02
    private const val FADE = 0.5
    private const val STOP = 0.55
    /** The web's gain is 0.18 through a laptop's speakers; a phone's are quieter. */
    private const val PEAK = 0.35

    val seconds: Double get() = NOTES.maxOf { it.second } + STOP

    /** The chime as 16-bit mono PCM; other [notes] make the voice mode's earcons (features/voice) with the same shape. */
    fun pcm(rate: Int = SAMPLE_RATE, notes: List<Pair<Double, Double>> = NOTES): ShortArray {
        val out = ShortArray(((notes.maxOf { it.second } + STOP) * rate).roundToInt())
        for (i in out.indices) {
            val t = i.toDouble() / rate
            var v = 0.0
            for ((frequency, start) in notes) v += envelope(t - start) * sin(2 * PI * frequency * (t - start))
            out[i] = (v * PEAK * Short.MAX_VALUE).roundToInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        }
        return out
    }

    /** The web's gain curve: 0 → 1 linearly in 20 ms, then exponentially to 1/180 at 500 ms, silent after 550 ms. */
    fun envelope(t: Double): Double = when {
        t < 0 || t >= STOP -> 0.0
        t < RISE -> t / RISE
        else -> exp(ln(0.001 / 0.18) * (t - RISE) / (FADE - RISE))
    }
}

/**
 * Whether an alert rings: sound on, the app on screen, the room not the one open, and you not talking to the voice
 * mode ([talking]: your turn, features/voice VoiceHub.talking). Pure, for the tests.
 */
object AlertPolicy {
    fun rings(book: String, openRoom: String?, soundOn: Boolean, visible: Boolean, talking: Boolean = false): Boolean =
        soundOn && visible && book != openRoom && !talking
}

/** Plays [ChimeTone] (respecting silent and vibrate modes) and buzzes once. */
class ChimePlayer(private val context: Context) {
    private val pcm by lazy { ChimeTone.pcm() }

    fun play() {
        val audio = context.getSystemService(AudioManager::class.java)
        val mode = audio?.ringerMode ?: AudioManager.RINGER_MODE_NORMAL
        if (mode == AudioManager.RINGER_MODE_NORMAL) runCatching { sound() }
        if (mode != AudioManager.RINGER_MODE_SILENT) runCatching { buzz() }
    }

    private fun sound() {
        val bytes = pcm.size * 2
        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_NOTIFICATION_EVENT)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build(),
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(ChimeTone.SAMPLE_RATE)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build(),
            )
            .setBufferSizeInBytes(bytes)
            .setTransferMode(AudioTrack.MODE_STATIC)
            .build()
        track.write(pcm, 0, pcm.size)
        track.setNotificationMarkerPosition(pcm.size)
        track.setPlaybackPositionUpdateListener(object : AudioTrack.OnPlaybackPositionUpdateListener {
            override fun onMarkerReached(t: AudioTrack) = t.release()
            override fun onPeriodicNotification(t: AudioTrack) = Unit
        })
        track.play()
    }

    private fun buzz() {
        val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            context.getSystemService(VibratorManager::class.java)?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Vibrator::class.java)
        } ?: return
        if (!vibrator.hasVibrator()) return
        vibrator.vibrate(VibrationEffect.createOneShot(40, VibrationEffect.DEFAULT_AMPLITUDE))
    }
}
