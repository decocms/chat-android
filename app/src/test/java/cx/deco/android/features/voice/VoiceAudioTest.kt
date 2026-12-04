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
}
