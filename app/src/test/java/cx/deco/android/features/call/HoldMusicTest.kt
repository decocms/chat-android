package cx.deco.android.features.call

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** call.hold-music: decocms/chat web/features/call/holdMusic.ts, on fake timers and a fake player. */
class HoldMusicTest {
    private class FakeTimers : HoldMusic.Timers {
        var now = 0L
        val queue = mutableListOf<Triple<Long, Int, () -> Unit>>()
        private var next = 0
        override fun set(ms: Long, fn: () -> Unit): Any = (next++).also { queue += Triple(now + ms, it, fn) }
        override fun clear(id: Any) { queue.removeAll { it.second == id } }
        fun advance(ms: Long) {
            val until = now + ms
            while (true) {
                val due = queue.filter { it.first <= until }.minByOrNull { it.first } ?: break
                queue.remove(due)
                now = due.first
                due.third()
            }
            now = until
        }
    }

    private class FakePlayer : HoldMusic.Player {
        override var volume = 0f
        override var ended = false
        override var onEnded: () -> Unit = {}
        var src: String? = null
        var playing = false
        override fun load(url: String) { src = url; ended = false }
        override fun play(): Boolean { playing = true; return true }
        override fun pause() { playing = false }
        override fun clear() { src = null }
    }

    private val songs = listOf(RecordSong("a", "A", "Ana"), RecordSong("b", "B", "Bia"))
    private val timers = FakeTimers()
    private val player = FakePlayer()
    private var stored = false
    private val storage = object : HoldMusic.Storage { override var off: Boolean get() = stored; set(v) { stored = v } }
    private fun music() = HoldMusic(CoroutineScope(Dispatchers.Unconfined), { songs }, { player }, timers, storage, random = { 0.0 })

    private val alone = CallView(phase = CallView.Phase.In, others = 0)
    private val company = CallView(phase = CallView.Phase.In, others = 1)

    @Test fun aloneForTenSecondsASongFadesIn() {
        val m = music()
        m.view(alone)
        assertTrue(m.state.value.waiting)
        timers.advance(9_999)
        assertNull(player.src)
        timers.advance(1)
        assertEquals("https://www.decocms.com/music/a.mp3", player.src)
        assertTrue(m.state.value.playing)
        timers.advance(HoldMusic.FADE_IN_MS)
        assertEquals(HoldMusic.HOLD_VOLUME, player.volume, 0.001f)
    }

    @Test fun someoneComesItFadesOutAndResumesTheSameSong() {
        val m = music()
        m.view(alone)
        timers.advance(10_000 + HoldMusic.FADE_IN_MS)
        m.view(company)
        assertFalse(m.state.value.playing)
        timers.advance(HoldMusic.FADE_OUT_MS)
        assertFalse(player.playing)
        m.view(alone)
        timers.advance(10_000)
        assertEquals("a", m.state.value.song?.slug)
        assertTrue(player.playing)
    }

    @Test fun offStaysOffOnTheDeviceAndNextNeverRepeats() {
        val m = music()
        m.view(alone)
        timers.advance(10_000)
        m.skip()
        assertEquals("b", m.state.value.song?.slug)
        m.toggle()
        assertTrue(stored)
        assertTrue(m.state.value.off)
        assertTrue(music().state.value.off)
        m.toggle()
        assertTrue(m.state.value.playing)
        assertEquals("b", HoldMusic.nextSong(songs, "a", { 0.9 })?.slug)
    }

    @Test fun leavingTheCallStopsAndForgetsTheSong() {
        val m = music()
        m.live("call-1")
        m.view(alone)
        timers.advance(10_000)
        m.live(null)
        assertNull(m.state.value.song)
        assertNull(player.src)
        assertEquals("https://www.decocms.com/records?s=a%20b", HoldMusic.songLink(RecordSong("a b")))
    }
}
