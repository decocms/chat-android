package cx.deco.android.features.chat

import cx.deco.android.features.chat.AudioPlayback.Phase
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class AudioPlaybackTest {
    private class FakePlayer : AudioPlayback.Player {
        val calls = mutableListOf<String>()
        var end: (() -> Unit)? = null
        override fun start() { calls += "start" }
        override fun pause() { calls += "pause" }
        override fun seekTo(ms: Int) { calls += "seek $ms" }
        override fun release() { calls += "release" }
        override val position = 12_000
        override val duration = 65_000
        override fun onEnd(block: () -> Unit) { end = block }
    }

    @Test
    fun `the first tap downloads and plays, the next pauses, the next resumes`() = runTest {
        val player = FakePlayer()
        var opened = 0
        val playback = AudioPlayback(this) { opened++; player }
        assertEquals(Phase.Idle, playback.phase)
        playback.toggle()
        assertEquals(Phase.Loading, playback.phase)
        advanceUntilIdle()
        assertEquals(Phase.Playing, playback.phase)
        playback.toggle()
        assertEquals(Phase.Paused, playback.phase)
        playback.toggle()
        assertEquals(Phase.Playing, playback.phase)
        advanceUntilIdle()
        assertEquals(1, opened)
        assertEquals(listOf("start", "pause", "start"), player.calls)
        assertEquals(12_000, playback.position)
        assertEquals(65_000, playback.duration)
    }

    @Test
    fun `a tap while it loads does nothing`() = runTest {
        val gate = CompletableDeferred<AudioPlayback.Player>()
        var opened = 0
        val playback = AudioPlayback(this) { opened++; gate.await() }
        playback.toggle()
        advanceUntilIdle()
        playback.toggle()
        playback.toggle()
        assertEquals(Phase.Loading, playback.phase)
        val player = FakePlayer()
        gate.complete(player)
        advanceUntilIdle()
        assertEquals(1, opened)
        assertEquals(Phase.Playing, playback.phase)
        assertEquals(listOf("start"), player.calls)
    }

    @Test
    fun `at the end it stops and plays again from the start`() = runTest {
        val player = FakePlayer()
        val playback = AudioPlayback(this) { player }
        playback.toggle()
        advanceUntilIdle()
        player.end!!.invoke()
        assertEquals(Phase.Paused, playback.phase)
        playback.toggle()
        assertEquals(Phase.Playing, playback.phase)
        assertEquals(listOf("start", "seek 0", "start"), player.calls)
    }

    @Test
    fun `a failed download fails, and the next tap tries again`() = runTest {
        var tries = 0
        val player = FakePlayer()
        val playback = AudioPlayback(this) { if (tries++ == 0) throw IOException("offline") else player }
        playback.toggle()
        advanceUntilIdle()
        assertEquals(Phase.Failed, playback.phase)
        playback.toggle()
        advanceUntilIdle()
        assertEquals(Phase.Playing, playback.phase)
        assertEquals(2, tries)
    }

    @Test
    fun `leaving the screen releases the player, even one still loading`() = runTest {
        val player = FakePlayer()
        val playback = AudioPlayback(this) { player }
        playback.toggle()
        advanceUntilIdle()
        playback.release()
        assertEquals(listOf("start", "release"), player.calls)
        playback.toggle()
        assertEquals(Phase.Idle, playback.phase)

        val gate = CompletableDeferred<AudioPlayback.Player>()
        val late = FakePlayer()
        val loading = AudioPlayback(this) { gate.await() }
        loading.toggle()
        advanceUntilIdle()
        loading.release()
        gate.complete(late)
        advanceUntilIdle()
        assertEquals(listOf("release"), late.calls)
        assertTrue(loading.phase == Phase.Idle)
    }

    @Test
    fun `the clock reads minutes and seconds`() {
        assertEquals("0:00", AudioPlayback.clock(0))
        assertEquals("0:12", AudioPlayback.clock(12_000))
        assertEquals("1:05", AudioPlayback.clock(65_000))
        assertEquals("0:00", AudioPlayback.clock(-5))
    }
}
