package cx.deco.android.features.voice

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.sqrt

/** The recording the voice keeps for Whisper: 16 kHz mono 16-bit PCM, ~32 KB a second. */
object VoiceAudio {
    const val RATE = 16_000

    /** 60 s of speech: about 1.9 MB of WAV, under the server's 4 MB. */
    const val MAX_SECONDS = 60
    const val MAX_BYTES = RATE * 2 * MAX_SECONDS

    /** Less than this is not worth sending (the web's 2000-byte floor, as WAV it is ~60 ms). */
    const val MIN_BYTES = RATE * 2 / 4

    /** PCM 16-bit little-endian mono → a WAV file. */
    fun wav(pcm: ByteArray, rate: Int = RATE): ByteArray {
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray()); putInt(36 + pcm.size); put("WAVE".toByteArray())
            put("fmt ".toByteArray()); putInt(16); putShort(1); putShort(1)
            putInt(rate); putInt(rate * 2); putShort(2); putShort(16)
            put("data".toByteArray()); putInt(pcm.size)
        }
        return header.array() + pcm
    }

    /** The loudness of a 16-bit little-endian PCM chunk (root mean square, 0…32767). */
    fun rms(pcm: ByteArray, length: Int = pcm.size): Double {
        val samples = length / 2
        if (samples == 0) return 0.0
        var sum = 0.0
        for (i in 0 until samples) {
            val v = ((pcm[2 * i + 1].toInt() shl 8) or (pcm[2 * i].toInt() and 0xff)).toShort().toDouble()
            sum += v * v
        }
        return sqrt(sum / samples)
    }

    /** 0…1 for the pulsing circle. */
    fun level(rms: Double): Float = (rms / LEVEL_FULL).coerceIn(0.0, 1.0).toFloat()

    private const val LEVEL_FULL = 6_000.0
}

/**
 * When a turn of speech is over, from the loudness of each ~20 ms frame: speech starts after a few loud frames
 * over the room's noise, and ends after [silenceMs] of quiet (the plan's ~1.2 s). Nothing said in [waitMs] also
 * ends it, with [heardSpeech] false. Pure, so it is tested with made-up frames.
 */
class Endpointer(
    private val silenceMs: Int = 1_200,
    private val waitMs: Int = 10_000,
    private val maxMs: Int = VoiceAudio.MAX_SECONDS * 1_000,
) {
    var heardSpeech = false
        private set
    var ended = false
        private set
    private var elapsed = 0
    private var quiet = 0
    private var loud = 0
    private var floor = -1.0

    /** One frame of [ms] at loudness [rms]; true once the turn is over. */
    fun feed(rms: Double, ms: Int): Boolean {
        if (ended) return true
        elapsed += ms
        if (floor < 0) floor = minOf(rms, FIRST_FLOOR)
        val speech = rms > MIN_SPEECH && rms > floor * 2.5
        // The room's noise: it drops to a quieter frame at once and rises slowly (~4 s), so a steady noise stops
        // counting as speech within a fraction of a second, and the dips between words keep it low while you talk.
        floor = if (rms < floor) rms else floor + (rms - floor) * FLOOR_RISE
        if (speech) {
            loud++
            quiet = 0
            if (loud >= START_FRAMES) heardSpeech = true
        } else {
            loud = 0
            quiet += ms
        }
        ended = (heardSpeech && quiet >= silenceMs) || (!heardSpeech && elapsed >= waitMs) || elapsed >= maxMs
        return ended
    }

    private companion object {
        /** Below this a frame is silence whatever the floor (a quiet room's hiss). */
        const val MIN_SPEECH = 400.0
        const val START_FRAMES = 3
        /** The floor before any quiet frame was heard (speaking right away still counts). */
        const val FIRST_FLOOR = 300.0
        const val FLOOR_RISE = 0.005
    }
}
