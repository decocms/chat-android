package cx.deco.android.core.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The room's call as the room tells it: the snapshot, the `call` event and /ws-me's `ring` (decocms/chat shared/events.ts). */
class CallEventTest {
    @Test fun callEventFoldsIntoTheRoomState() {
        val event = RoomEvent.parse(
            """{"jsonrpc":"2.0","method":"call","params":{"call":[
            {"email":"a@x.co","session":"s1","tracks":["mic","cam"],"muted":true},
            {"email":"gravador-r1@call-recorder.invalid","session":"s9","tracks":[]},
            {"email":"b@x.co","session":"s2","tracks":["mic"]}],
            "thread":"e7","ring":{"from":"a@x.co","to":"b@x.co","until":1700000030000},"consent":{"yes":["a@x.co"],"no":[]},"transcriptOff":true}}""",
        ) as RoomEvent.Call
        assertEquals(3, event.call.size)
        assertEquals(true, event.call[0].muted)
        assertEquals(listOf("mic", "cam"), event.call[0].tracks)
        val s = RoomState().apply(event, MAIN_THREAD)
        assertEquals(listOf("a@x.co", "b@x.co"), s.callPeople)
        assertEquals("e7", s.callThread)
        assertEquals("b@x.co", s.ring?.to)
        assertEquals(listOf("a@x.co"), s.consent?.yes)
        assertTrue(s.transcriptOff)
        // The call ended: nobody, no thread, no ring.
        val ended = s.apply(RoomEvent.parse("""{"method":"call","params":{"call":[]}}""")!!, MAIN_THREAD)
        assertEquals(emptyList<String>(), ended.callPeople)
        assertNull(ended.callThread)
        assertNull(ended.ring)
    }

    @Test fun snapshotSaysWhetherCallsAreOn() {
        val on = RoomEvent.parse("""{"method":"state","params":{"me":"a@x.co","messages":[],"call":[],"callRecorded":true}}""")!!
        val s = RoomState().apply(on, MAIN_THREAD)
        assertEquals(emptyList<CallPeer>(), s.call)
        assertTrue(s.callRecorded)
        val off = RoomEvent.parse("""{"method":"state","params":{"me":"a@x.co","messages":[]}}""")!!
        assertNull(RoomState().apply(off, MAIN_THREAD).call)
    }

    @Test fun personChannelRings() {
        assertEquals(
            RoomEvent.Ring("r1", "a@x.co", 1700000030000.0, "Ana", 3.0),
            RoomEvent.parse("""{"method":"ring","params":{"book":"r1","from":"a@x.co","until":1700000030000,"name":"Ana","avatar":3}}"""),
        )
        val stop = RoomEvent.parse("""{"method":"ring","params":{"book":"r1"}}""") as RoomEvent.Ring
        assertNull(stop.from)
    }

    @Test fun theRecorderIsNoPerson() {
        assertTrue(isCallRecorder("gravador-r1@call-recorder.invalid"))
        assertFalse(isCallRecorder("a@x.co"))
    }
}
