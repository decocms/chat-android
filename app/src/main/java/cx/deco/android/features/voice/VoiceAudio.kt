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
 * over the room's noise, and ends after [silenceMs] of quiet (Settings: 0.7, 0.9 or 1.5 s). A very short utterance
 * (under [SHORT_SPEECH_MS] of speech: "abre o…") waits at least [SHORT_SILENCE_MS], so a pause to think in the middle
 * of the first words does not send them. Nothing said in [waitMs] also ends it, with [heardSpeech] false.
 * [speaking] = the turn starts mid-speech (a barge-in: you were already talking over the voice). Pure, so it is
 * tested with made-up frames.
 */
class Endpointer(
    private val silenceMs: Int = 1_200,
    private val waitMs: Int = 10_000,
    private val maxMs: Int = VoiceAudio.MAX_SECONDS * 1_000,
    speaking: Boolean = false,
) {
    var heardSpeech = speaking
        private set
    var ended = false
        private set
    /** The last frame fed was speech (loud over the room's noise). */
    var lastSpeech = false
        private set
    private var elapsed = 0
    private var quiet = 0
    private var loud = 0
    private var floor = -1.0
    /** When speech started (ms into the turn) and the end of its last loud frame. */
    private var speechStart = if (speaking) 0 else -1
    private var speechEnd = 0

    /** How long you have been talking, from the first word to the last loud frame. */
    val spokenMs: Int get() = if (speechStart < 0) 0 else speechEnd - speechStart

    /** The quiet that ends this turn now: longer while what was said is still very short. */
    val neededSilenceMs: Int get() = if (spokenMs < SHORT_SPEECH_MS) maxOf(silenceMs, SHORT_SILENCE_MS) else silenceMs

    /** One frame of [ms] at loudness [rms]; true once the turn is over. */
    fun feed(rms: Double, ms: Int): Boolean {
        if (ended) return true
        elapsed += ms
        if (floor < 0) floor = minOf(rms, FIRST_FLOOR)
        val speech = rms > MIN_SPEECH && rms > floor * 2.5
        // The room's noise: it drops to a quieter frame at once and rises slowly (~4 s), so a steady noise stops
        // counting as speech within a fraction of a second, and the dips between words keep it low while you talk.
        floor = if (rms < floor) rms else floor + (rms - floor) * FLOOR_RISE
        lastSpeech = speech
        if (speech) {
            loud++
            quiet = 0
            if (loud >= START_FRAMES && !heardSpeech) {
                heardSpeech = true
                speechStart = elapsed - loud * ms
            }
            if (heardSpeech) speechEnd = elapsed
        } else {
            loud = 0
            quiet += ms
        }
        ended = (heardSpeech && quiet >= neededSilenceMs) || (!heardSpeech && elapsed >= waitMs) || elapsed >= maxMs
        return ended
    }

    companion object {
        /** Less speech than this is "very short": it waits [SHORT_SILENCE_MS] of quiet. */
        const val SHORT_SPEECH_MS = 1_000
        const val SHORT_SILENCE_MS = 1_500

        /** Below this a frame is silence whatever the floor (a quiet room's hiss). */
        private const val MIN_SPEECH = 400.0
        private const val START_FRAMES = 3
        /** The floor before any quiet frame was heard (speaking right away still counts). */
        private const val FIRST_FLOOR = 300.0
        private const val FLOOR_RISE = 0.005
    }
}

/**
 * voice.transcript: how much of a turn is your voice, for [VoiceCheck]. A frame counts when the [Endpointer] calls
 * it speech and, for the first [tailMs] of the turn (the voice just spoke: the echo canceller's residue and the
 * room's reverb), when it is also louder than the voice's [echo] as the guard learned it ([BargeIn.echo]). Pure.
 */
class SpeechMeter(private val echo: Double = 0.0, private val tailMs: Int = ECHO_TAIL_MS) {
    /** Milliseconds of your voice so far. */
    var voicedMs = 0
        private set
    private var elapsed = 0

    /** One frame of [ms] at loudness [rms]; [speech] = the endpointer called it speech. */
    fun feed(rms: Double, speech: Boolean, ms: Int) {
        elapsed += ms
        if (!speech) return
        if (elapsed <= tailMs && rms < echo) return
        voicedMs += ms
    }

    companion object {
        const val ECHO_TAIL_MS = 1_500
    }
}

/**
 * voice.barge-in on the phone's speaker or earpiece: while the voice speaks the microphone stays open (the
 * communication source, with the echo canceller), and this decides from each ~20 ms frame's loudness whether you
 * are talking over it, robust to the voice's own echo:
 *
 * - When a line starts playing ([playing]) it listens for [learnMs] without deciding and keeps the loudest frame as
 *   the echo's level (what the microphone hears of the voice, after the echo canceller). The first [learnMs] after
 *   the microphone opens are learned the same way (an earcon plays then).
 * - After that a frame is you only when it is [ratio] times louder than that echo (about +10 dB) and over [minRms];
 *   quieter frames keep teaching the echo's level (it rises slowly towards them and decays slowly).
 * - You cut in after [sustainMs] of such frames, a dip shorter than [gapMs] between syllables included. A loud
 *   syllable of the voice itself, a click or a cough is shorter than that.
 *
 * Fails safe: a voice as loud as you (no echo canceller, the speaker at full volume) never cuts itself; you still
 * have the ✻ and the headset's button. Pure, so it is tested with made-up frames.
 */
class BargeIn(
    private val sustainMs: Int = SUSTAIN_MS,
    private val gapMs: Int = GAP_MS,
    private val learnMs: Int = LEARN_MS,
    private val ratio: Double = RATIO,
    private val minRms: Double = MIN_RMS,
) {
    /** The loudest the voice's echo was heard (0 = not heard yet). */
    var echo = 0.0
        private set
    var fired = false
        private set
    private var learning = learnMs
    private var run = 0
    private var gap = 0

    /** The level a frame must reach to count as you. */
    val threshold: Double get() = maxOf(minRms, echo * ratio)

    /** A line of the voice started playing: learn its echo again. */
    fun playing() {
        if (!fired) learning = maxOf(learning, learnMs)
    }

    /** One frame of [ms] at loudness [rms]; true once you cut in. */
    fun feed(rms: Double, ms: Int): Boolean {
        if (fired) return true
        if (learning > 0) {
            learning -= ms
            echo = maxOf(echo, rms)
            return false
        }
        if (rms >= threshold) {
            run += ms
            gap = 0
        } else {
            gap += ms
            if (gap > gapMs) run = 0
            echo = if (rms > echo) echo + (rms - echo) * ECHO_RISE else echo * ECHO_DECAY
        }
        if (run >= sustainMs) fired = true
        return fired
    }

    companion object {
        const val SUSTAIN_MS = 320
        const val GAP_MS = 100
        const val LEARN_MS = 500
        const val RATIO = 3.2
        const val MIN_RMS = 900.0
        private const val ECHO_RISE = 0.02
        private const val ECHO_DECAY = 0.998
    }
}

/** The last [capacity] bytes written (a guarding ear's pre-roll). Not thread-safe: the microphone's thread owns it. */
class PcmRing(private val capacity: Int) {
    private val buffer = ByteArray(capacity)
    private var start = 0
    private var size = 0

    fun write(bytes: ByteArray, length: Int = bytes.size) {
        for (i in 0 until length) {
            buffer[(start + size) % capacity] = bytes[i]
            if (size < capacity) size++ else start = (start + 1) % capacity
        }
    }

    /** What it holds, oldest first. */
    fun toByteArray(): ByteArray = ByteArray(size) { buffer[(start + it) % capacity] }
}
