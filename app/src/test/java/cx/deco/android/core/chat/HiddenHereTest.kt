package cx.deco.android.core.chat

import cx.deco.android.core.AppForeground.Mode
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Collections

/** A hidden app reads nothing (decocms/chat#1502; Gimenes, deco.chat df22340d msg 3748). */
class HiddenHereTest {
    @Test
    fun `seen is resumed, hidden is started but paused, away is stopped`() {
        assertEquals(Mode.Seen, Mode.of(started = true, resumed = true))
        assertEquals(Mode.Hidden, Mode.of(started = true, resumed = false))
        assertEquals(Mode.Away, Mode.of(started = false, resumed = false))
    }

    @Test
    fun `the room socket lives only while seen`() {
        assertTrue(HiddenHere.step(Mode.Hidden, Mode.Seen, active = true, hidden = true).socket)
        assertFalse(HiddenHere.step(Mode.Hidden, Mode.Seen, active = false, hidden = true).socket)
        assertFalse(HiddenHere.step(Mode.Seen, Mode.Hidden, active = true, hidden = false).socket)
        assertFalse(HiddenHere.step(Mode.Hidden, Mode.Away, active = true, hidden = true).socket)
    }

    @Test
    fun `a room on screen that hides says so and beats, the app coming up does not`() {
        assertEquals(HiddenHere.Step(socket = false, hide = true, beat = true), HiddenHere.step(Mode.Seen, Mode.Hidden, active = true, hidden = false))
        assertEquals(HiddenHere.Step(socket = false), HiddenHere.step(Mode.Away, Mode.Hidden, active = true, hidden = false))
        // The network comes and goes while hidden: the beat goes on, no second hide.
        assertEquals(HiddenHere.Step(socket = false, beat = true), HiddenHere.step(Mode.Hidden, Mode.Hidden, active = false, hidden = true))
    }

    @Test
    fun `the background leaves the room once a hidden here was sent`() {
        assertEquals(HiddenHere.Step(socket = false, leave = true), HiddenHere.step(Mode.Hidden, Mode.Away, active = false, hidden = true))
        assertEquals(HiddenHere.Step(socket = false), HiddenHere.step(Mode.Seen, Mode.Away, active = false, hidden = false))
    }

    @Test
    fun `hidden here goes before the socket closes, beats, and stops when seen again`() = runBlocking {
        val mode = MutableStateFlow(Mode.Seen)
        val log = Collections.synchronizedList(mutableListOf<String>())
        val here = HiddenHere(mode, { room, thread, h, visible -> log += "here $room $thread $h $visible" }, beatMs = 40)
        val job = launch {
            here.gate("r1", { "t1" }, MutableStateFlow(true)).collect { log += "socket $it" }
        }
        // The socket is up on screen first (the first run loads the classes: wait for it, not for a time).
        while ("socket true" !in log) delay(5)
        mode.value = Mode.Hidden
        delay(200)
        mode.value = Mode.Seen
        delay(100)
        job.cancel()
        val beats = log.count { it == "here r1 t1 true false" }
        assertEquals(listOf("socket true", "here r1 t1 true false", "socket false"), log.take(3))
        assertTrue("beats while hidden: $log", beats >= 2)
        assertEquals("socket true", log.last())
        assertEquals("no beat once seen: $log", log.size, log.indexOfLast { it == "socket true" } + 1)
    }

    @Test
    fun `going to the background after hiding leaves the room`() = runBlocking {
        val mode = MutableStateFlow(Mode.Seen)
        val log = Collections.synchronizedList(mutableListOf<String>())
        val here = HiddenHere(mode, { _, _, h, visible -> log += "here $h $visible" }, beatMs = 10_000)
        val job = launch { here.gate("r1", { "main" }, MutableStateFlow(true)).collect { log += "socket $it" } }
        // The socket is up on screen first (the first run loads the classes: wait for it, not for a time).
        while ("socket true" !in log) delay(5)
        mode.value = Mode.Hidden
        delay(20)
        mode.value = Mode.Away
        delay(20)
        job.cancel()
        assertEquals(listOf("here true false", "here false true"), log.filter { it.startsWith("here") })
        assertEquals(listOf("socket true", "here true false", "socket false"), log.take(3))
        assertEquals(listOf("socket true", "socket false", "socket false"), log.filter { it.startsWith("socket") })
    }
}
