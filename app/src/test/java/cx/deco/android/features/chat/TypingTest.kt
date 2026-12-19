package cx.deco.android.features.chat

import cx.deco.android.core.chat.Message
import cx.deco.android.core.chat.RoomEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** chat.typing-indicator: the same cases as web root-room/typers.test.ts and composer/typing.test.ts. */
class TypingTest {
    private val ana = "ana@deco.cx"
    private val bruno = "bruno@deco.cx"
    private val me = "me@deco.cx"

    private fun start(by: String, thread: String = "main") = RoomEvent.Typer(by, thread, start = true)
    private fun end(by: String, thread: String = "main") = RoomEvent.Typer(by, thread, start = false)

    @Test fun parsesTypingStartAndEnd() {
        assertEquals(start(ana, "t1"), RoomEvent.parse("""{"jsonrpc":"2.0","method":"typingStart","params":{"by":"$ana","thread":"t1"}}"""))
        assertEquals(end(ana, "t1"), RoomEvent.parse("""{"jsonrpc":"2.0","method":"typingEnd","params":{"by":"$ana","thread":"t1"}}"""))
    }

    @Test fun showsOthersInTheThreadNeverYou() {
        var t = Typing.after(emptyMap(), start(ana), 0)
        t = Typing.after(t, start(me), 0)
        t = Typing.after(t, start(bruno, "other"), 0)
        assertEquals(listOf(ana), Typing.typingIn(t, "main", me, 1_000))
    }

    @Test fun expiresFiveSecondsAfterTheLastStart() {
        var t = Typing.after(emptyMap(), start(ana), 0)
        assertEquals(listOf(ana), Typing.typingIn(t, "main", me, 4_999))
        assertEquals(emptyList<String>(), Typing.typingIn(t, "main", me, 5_000))
        t = Typing.after(t, start(ana), 4_000)
        assertEquals(listOf(ana), Typing.typingIn(t, "main", me, 8_000))
        assertTrue(Typing.prune(t, 20_000).isEmpty())
    }

    @Test fun endAndOwnMessageStopIt_andALateStartIsDropped() {
        var t = Typing.after(emptyMap(), start(ana), 0)
        t = Typing.after(t, end(ana), 100)
        assertEquals(emptyList<String>(), Typing.typingIn(t, "main", me, 200))
        // A start that left before the end arrives after it: dropped for QUIET_MS.
        assertEquals(emptyList<String>(), Typing.typingIn(Typing.after(t, start(ana), 500), "main", me, 600))
        assertEquals(listOf(ana), Typing.typingIn(Typing.after(t, start(ana), 1_700), "main", me, 1_800))

        t = Typing.after(emptyMap(), start(ana), 0)
        t = Typing.after(t, RoomEvent.NewMessage(Message(id = 1, thread = "main", author = ana, text = "oi")), 100)
        assertEquals(emptyList<String>(), Typing.typingIn(t, "main", me, 200))
    }

    @Test fun anEndInAnotherThreadKeepsTheLine() {
        var t = Typing.after(emptyMap(), start(ana, "t1"), 0)
        t = Typing.after(t, end(ana, "t2"), 100)
        assertEquals(listOf(ana), Typing.typingIn(t, "t1", me, 200))
    }

    @Test fun line() {
        assertNull(Typing.line(emptyList()))
        assertEquals(Typing.Line.One("Ana"), Typing.line(listOf("Ana")))
        assertEquals(Typing.Line.Two("Ana", "Bruno"), Typing.line(listOf("Ana", "Bruno")))
        assertEquals(Typing.Line.Many, Typing.line(listOf("Ana", "Bruno", "Caio")))
    }

    private class Clock {
        var now = 1_000L
        val sent = mutableListOf<String>()
        val timers = mutableListOf<Pair<Long, () -> Unit>>()
        val sender = Typing.Sender(
            send = { method, thread -> sent += "$method $thread" },
            now = { now },
            schedule = { ms, fn -> (now + ms to fn).also { timers += it } },
            cancel = { timers.remove(it) },
        )
        fun advance(to: Long) {
            now = to
            timers.filter { it.first <= to }.forEach { timers.remove(it); it.second() }
        }
    }

    @Test fun startAtMostEveryThreeSeconds_endOnStop() {
        val c = Clock()
        c.sender.edit("main", "o")
        c.advance(2_000); c.sender.edit("main", "oi")
        c.advance(4_000); c.sender.edit("main", "oi!")
        c.advance(4_500); c.sender.stop()
        assertEquals(listOf("typing.start main", "typing.start main", "typing.end main"), c.sent)
    }

    @Test fun emptyIsAStop_andNoEndAfterTheOthersForgot() {
        val c = Clock()
        c.sender.edit("main", "o")
        c.advance(1_500); c.sender.edit("main", "  ")
        assertEquals(listOf("typing.start main", "typing.end main"), c.sent)
        c.sent.clear()
        c.advance(10_000); c.sender.edit("main", "x")
        c.advance(20_000); c.sender.stop()
        assertEquals(listOf("typing.start main"), c.sent)
    }

    @Test fun waitsTheQuietTimeAfterAnEnd() {
        val c = Clock()
        c.sender.edit("main", "a")
        c.advance(1_200); c.sender.stop()
        c.advance(1_500); c.sender.edit("main", "b")
        assertEquals(listOf("typing.start main", "typing.end main"), c.sent)
        c.advance(2_700)
        assertEquals("typing.start main", c.sent.last())
        assertEquals(3, c.sent.size)
    }

    @Test fun aThreadSwitchEndsTheOldThread() {
        val c = Clock()
        c.sender.edit("t1", "a")
        c.advance(1_100); c.sender.edit("t2", "b")
        assertEquals(listOf("typing.start t1", "typing.end t1", "typing.start t2"), c.sent)
    }
}
