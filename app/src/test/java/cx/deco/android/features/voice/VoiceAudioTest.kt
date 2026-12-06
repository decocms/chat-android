package cx.deco.android.features.voice

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** The recording sent to Whisper, and when a turn of speech ends. */
class VoiceAudioTest {
    @Test fun wavHeaderDescribes16kMonoPcm() {
        val pcm = ByteArray(320) { it.toByte() }
        val wav = VoiceAudio.wav(pcm)
        assertEquals(44 + 320, wav.size)
        val b = ByteBuffer.wrap(wav).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals("RIFF", String(wav, 0, 4))
        assertEquals(36 + 320, b.getInt(4))
        assertEquals("WAVE", String(wav, 8, 4))
        assertEquals(1, b.getShort(20).toInt()) // PCM
        assertEquals(1, b.getShort(22).toInt()) // mono
        assertEquals(16_000, b.getInt(24))
        assertEquals(32_000, b.getInt(28))
        assertEquals(16, b.getShort(34).toInt())
        assertEquals("data", String(wav, 36, 4))
        assertEquals(320, b.getInt(40))
        assertArrayEquals(pcm, wav.copyOfRange(44, wav.size))
    }

    @Test fun rmsOfAKnownSignal() {
        val samples = shortArrayOf(1000, -1000, 1000, -1000)
        val bytes = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).apply { samples.forEach { putShort(it) } }.array()
        assertEquals(1000.0, VoiceAudio.rms(bytes), 0.001)
        assertEquals(0.0, VoiceAudio.rms(ByteArray(0)), 0.0)
    }

    @Test fun speechThenASecondOfQuietEndsTheTurn() {
        val e = Endpointer()
        repeat(25) { assertFalse(e.feed(100.0, 20)) } // the room
        repeat(50) { assertFalse(e.feed(3_000.0 + (it % 3) * 500, 20)) } // a second of speech
        assertTrue(e.heardSpeech)
        repeat(50) { assertFalse(e.feed(120.0, 20)) } // a pause of 1 s: still the same turn
        repeat(10) { e.feed(3_000.0, 20) } // more speech
        var frames = 0
        while (!e.feed(110.0, 20)) frames++
        assertEquals(1_200 / 20 - 1, frames)
    }

    @Test fun nothingSaidEndsAfterTheWait() {
        val e = Endpointer(waitMs = 2_000)
        var frames = 0
        while (!e.feed(150.0, 20)) frames++
        assertFalse(e.heardSpeech)
        assertEquals(2_000 / 20 - 1, frames)
    }

    @Test fun aClickIsNotSpeech() {
        val e = Endpointer()
        repeat(10) { e.feed(100.0, 20) }
        e.feed(8_000.0, 20)
        e.feed(8_000.0, 20)
        repeat(10) { e.feed(100.0, 20) }
        assertFalse(e.heardSpeech)
    }

    // voice.session: faster end of speech, but not on a short first phrase

    @Test fun afterRealSpeechTheNormalPauseEndsTheTurn() {
        val e = Endpointer(silenceMs = VoiceSettings.SILENCE_MS)
        repeat(10) { e.feed(100.0, 20) }
        repeat(100) { e.feed(if (it % 5 == 0) 300.0 else 3_000.0, 20) } // two seconds of speech
        var frames = 0
        while (!e.feed(110.0, 20)) frames++
        assertEquals("0.9 s of quiet", VoiceSettings.SILENCE_MS / 20 - 1, frames)
    }

    @Test fun aVeryShortPhraseWaitsLongerSoAPauseToThinkDoesNotSendIt() {
        val e = Endpointer(silenceMs = 700)
        repeat(10) { e.feed(100.0, 20) }
        repeat(20) { e.feed(3_000.0, 20) } // "abre o…" (0.4 s)
        repeat(1_000 / 20) { assertFalse("a 1 s pause after two words goes on", e.feed(110.0, 20)) }
        repeat(25) { e.feed(3_000.0, 20) } // "…PR do Android" (now over 1 s of speech)
        var frames = 0
        while (!e.feed(110.0, 20)) frames++
        assertTrue(e.spokenMs >= Endpointer.SHORT_SPEECH_MS)
        assertEquals("then the short pause ends it", 700 / 20 - 1, frames)
        // On its own the short phrase ends after the longer quiet.
        val short = Endpointer(silenceMs = 700)
        repeat(20) { short.feed(3_000.0, 20) }
        var quiet = 0
        while (!short.feed(110.0, 20)) quiet++
        assertEquals(Endpointer.SHORT_SILENCE_MS / 20 - 1, quiet)
    }

    @Test fun aTurnThatStartsMidSpeechCountsAsSpeech() {
        val e = Endpointer(silenceMs = 900, speaking = true)
        assertTrue(e.heardSpeech)
        var quiet = 0
        while (!e.feed(110.0, 20)) quiet++
        assertEquals(Endpointer.SHORT_SILENCE_MS / 20 - 1, quiet)
    }

    // voice.barge-in: you over the voice's echo

    /** The voice's echo in the microphone: syllables up to [peak] with quiet between them. */
    private fun echo(i: Int, peak: Double) = when (i % 10) {
        0, 1, 2 -> peak
        3, 4, 5 -> peak * 0.6
        else -> peak * 0.15
    }

    @Test fun theVoicesOwnEchoNeverCutsIt() {
        val b = BargeIn()
        b.playing()
        repeat(500) { assertFalse("echo frame $it", b.feed(echo(it, 1_500.0), 20)) } // 10 s of the voice
        // A louder burst of the voice (a stressed word), shorter than the sustain, doesn't either.
        repeat(10) { assertFalse(b.feed(5_200.0, 20)) }
        repeat(50) { assertFalse(b.feed(echo(it, 1_500.0), 20)) }
    }

    @Test fun youTalkingOverItCutsItAfterAboutAThirdOfASecond() {
        val b = BargeIn()
        b.playing()
        repeat(100) { b.feed(echo(it, 1_500.0), 20) }
        assertTrue("threshold well over the echo", b.threshold > 1_500.0 * 2.5)
        var frames = 0
        // Your voice: loud, with a short dip between syllables.
        while (!b.feed(if (frames == 8) 1_000.0 else 7_000.0, 20)) frames++
        assertTrue(b.fired)
        assertEquals((BargeIn.SUSTAIN_MS / 20) + 1 - 1, frames) // 16 loud frames, the dip within the gap
    }

    @Test fun aCoughOrAClickIsNotABargeIn() {
        val b = BargeIn()
        b.playing()
        repeat(50) { b.feed(echo(it, 800.0), 20) }
        repeat(10) { assertFalse(b.feed(9_000.0, 20)) } // 200 ms
        repeat(10) { b.feed(200.0, 20) }
        repeat(10) { assertFalse(b.feed(9_000.0, 20)) } // the gap was too long: starts over
    }

    @Test fun whileItLearnsTheEchoNothingCuts() {
        val b = BargeIn()
        b.playing()
        repeat(BargeIn.LEARN_MS / 20) { assertFalse(b.feed(6_000.0, 20)) }
        assertEquals("all of it was taken as the voice", 6_000.0, b.echo, 0.0)
        repeat(30) { assertFalse("as loud as the voice: not you", b.feed(6_000.0, 20)) }
    }

    @Test fun aVoiceAsLoudAsYouNeverCutsItself() {
        // No echo canceller, the speaker at full volume: the echo is as loud as you. It fails safe.
        val b = BargeIn()
        b.playing()
        repeat(200) { b.feed(echo(it, 8_000.0), 20) }
        repeat(100) { assertFalse(b.feed(9_000.0, 20)) }
    }

    @Test fun aLouderEchoLaterRaisesTheBar() {
        val b = BargeIn()
        b.playing()
        repeat(25) { b.feed(400.0, 20) }
        val before = b.threshold
        repeat(150) { assertFalse(b.feed(1_200.0, 20)) } // the voice got louder (under the bar)
        assertTrue(b.threshold > before * 2)
        repeat(50) { assertFalse(b.feed(2_000.0, 20)) }
        // A new line is learned again.
        b.playing()
        repeat(BargeIn.LEARN_MS / 20) { assertFalse(b.feed(9_000.0, 20)) }
    }

    @Test fun thePreRollKeepsTheLastBytes() {
        val ring = PcmRing(4)
        ring.write(byteArrayOf(1, 2, 3))
        assertArrayEquals(byteArrayOf(1, 2, 3), ring.toByteArray())
        ring.write(byteArrayOf(4, 5, 6, 7), 3)
        assertArrayEquals(byteArrayOf(3, 4, 5, 6), ring.toByteArray())
    }
}
