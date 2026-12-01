package cx.deco.android.features.call

import cx.deco.android.core.chat.CallPeer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CallPlanTest {
    private val me = CallPeer("me@x.co", "s0", listOf("mic", "screen"))
    private val ana = CallPeer("ana@x.co", "s1", listOf("mic", "cam", "screen"))
    private val bia = CallPeer("bia@x.co", "s2", listOf("mic", "screen"))
    private val rec = CallPeer("gravador-r@call-recorder.invalid", "s9", listOf("mic"))

    @Test fun plansWhatToPullAndDrop() {
        val plan = CallPlan.planTracks(listOf(me, ana, bia, rec), "s0", setOf("s1/mic", "s3/mic"), screenFrom = "s2", cams = true)
        assertEquals(listOf("s1/cam", "s2/mic", "s2/screen"), plan.pull.map { it.key })
        assertEquals(listOf("s3/mic"), plan.drop)
    }

    @Test fun inTheBackgroundNoCamerasAndNoScreens() {
        val plan = CallPlan.planTracks(listOf(me, ana), "s0", setOf("s1/cam", "s1/screen", "s1/mic"), screenFrom = null, cams = false)
        assertTrue(plan.pull.isEmpty())
        assertEquals(listOf("s1/cam", "s1/screen"), plan.drop)
    }

    @Test fun oneScreenAtATime() {
        assertEquals("s1", CallPlan.screenFrom(listOf(me, ana, bia), "s0", "", none = false))
        assertEquals("s2", CallPlan.screenFrom(listOf(me, ana, bia), "s0", "bia@x.co", none = false))
        assertNull(CallPlan.screenFrom(listOf(me, ana), "s0", "", none = true))
    }

    @Test fun dtxIsAskedOncePerOpusLine() {
        val sdp = "a=fmtp:111 minptime=10;useinbandfec=1\r\na=fmtp:63 minptime=10;useinbandfec=1;usedtx=1\r\na=fmtp:96 apt=97\r\n"
        val out = CallPlan.withDtx(sdp)
        assertEquals("a=fmtp:111 minptime=10;useinbandfec=1;usedtx=1\r\na=fmtp:63 minptime=10;useinbandfec=1;usedtx=1\r\na=fmtp:96 apt=97\r\n", out)
    }

    @Test fun othersAndPeopleLeaveTheRecorderOut() {
        assertEquals(2, CallPlan.others(listOf(me, ana, bia, rec, me.copy(session = "s7")), "me@x.co"))
        assertEquals(listOf("me@x.co", "ana@x.co"), CallPlan.people(listOf(ana, rec, me), "me@x.co").map { it.email })
        assertTrue(CallPlan.recording(listOf(me, rec)))
    }

    @Test fun gridLikeAVideoApp() {
        assertEquals(CallPlan.Grid(1, 1), CallPlan.grid(1, 400f, 700f))
        // Two people on a tall phone stack; on a wide stage they sit side by side.
        assertEquals(CallPlan.Grid(1, 2), CallPlan.grid(2, 400f, 700f))
        assertEquals(CallPlan.Grid(2, 1), CallPlan.grid(2, 1200f, 600f))
        assertEquals(CallPlan.Grid(2, 2), CallPlan.grid(4, 1000f, 600f))
    }

    @Test fun colorsDifferWhileThereAreColorsLeft() {
        val colors = CallPlan.colors(listOf("a@x.co", "b@x.co", "c@x.co", "d@x.co", "e@x.co", "f@x.co"))
        assertEquals(6, colors.values.toSet().size)
        assertEquals(CallPlan.colorIndex("a@x.co"), CallPlan.colors(listOf("a@x.co"))["a@x.co"])
    }

    @Test fun speakingHoldsForAMoment() {
        assertEquals(setOf("a"), CallPlan.speaking(mapOf("a" to 1_000L, "b" to 0L), now = 1_500L))
    }

    @Test fun meetLinksAndTheirMessage() {
        assertEquals("https://meet.google.com/abc-defg-hij", CallPlan.meetLink(" https://meet.google.com/abc-defg-hij "))
        assertEquals("", CallPlan.meetLink("https://evil.com/meet.google.com/abc"))
        val text = CallPlan.meetMessage(listOf(me, ana, bia, rec), "me@x.co", mapOf("ana@x.co" to "@aninha"), "https://meet.google.com/abc-defg-hij", "Tela no Google Meet: {link}")
        assertEquals("Tela no Google Meet: https://meet.google.com/abc-defg-hij @aninha @bia", text)
    }
}
