package cx.deco.android.features.call

import cx.deco.android.core.chat.CallPeer
import cx.deco.android.core.chat.CallRing
import cx.deco.android.core.chat.ChatJson
import cx.deco.android.core.chat.Message
import cx.deco.android.core.chat.RoomState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** chat.call-lines: what a call's line shows (shared/call.ts parseCallLine, web CallLine.svelte). */
class CallLineTest {
    private fun line(text: String, author: String) =
        ChatJson.decodeFromString<Message>("""{"id":5,"thread":"main","author":"$author","ts":1,"text":"$text","tag":"call"}""")

    private val room = RoomState(me = "me@x.co", members = listOf("me@x.co", "ana@x.co"))

    @Test fun aLineOfACallThatIsOnOffersToJoin() {
        val on = room.copy(call = listOf(CallPeer("ana@x.co", "s1")))
        assertEquals(CallLines.Line.Started("ana@x.co", you = false, joinable = true), CallLines.line(line("📞 iniciou uma call.", "ana@x.co"), on, 0))
        // In it already, or the call is over: no button.
        val mine = room.copy(call = listOf(CallPeer("ana@x.co", "s1"), CallPeer("me@x.co", "s2")))
        assertEquals(false, (CallLines.line(line("📞 iniciou uma call.", "ana@x.co"), mine, 0) as CallLines.Line.Started).joinable)
        assertEquals(false, (CallLines.line(line("📞 started a call.", "me@x.co"), room.copy(call = emptyList()), 0) as CallLines.Line.Started).joinable)
    }

    @Test fun aDmRingingMeShowsAnswerAndDecline() {
        val ringing = room.copy(call = listOf(CallPeer("ana@x.co", "s1")), ring = CallRing("ana@x.co", "me@x.co", 10_000.0))
        assertEquals(CallLines.Line.Ringing("ana@x.co"), CallLines.line(line("📞 iniciou uma call.", "ana@x.co"), ringing, 5_000))
        // Out of time: the plain line.
        assertTrue(CallLines.line(line("📞 iniciou uma call.", "ana@x.co"), ringing, 20_000) is CallLines.Line.Started)
    }

    @Test fun missedSaysWhoMissedIt() {
        assertEquals(CallLines.Line.Missed("ana@x.co", missedByMe = true), CallLines.line(line("📞 Call não atendida.", "ana@x.co"), room, 0))
        assertEquals(CallLines.Line.Missed("ana@x.co", missedByMe = false), CallLines.line(line("📞 Missed call.", "me@x.co"), room, 0))
        assertEquals(CallLines.Line.Lasted("12 min"), CallLines.line(line("📞 Call de 12 min.", "ana@x.co"), room, 0))
    }

}
