package cx.deco.android.features.call

import cx.deco.android.core.chat.RoomEvent
import android.media.AudioDeviceInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The call's small rules: the ring, the audio route, the meter, the blur. */
class CallRulesTest {
    @Test fun ringsComeAndGo() {
        val ring = Rings.next(null, RoomEvent.Ring("r1", "ana@x.co", 10_000.0, "", null), clock = 1_000)!!
        assertEquals("ana", ring.name)
        // Another room's stop leaves it; its own stop ends it; one out of time never rings.
        assertEquals(ring, Rings.next(ring, RoomEvent.Ring("r2", null, null, null, null), 2_000))
        assertNull(Rings.next(ring, RoomEvent.Ring("r1", null, null, null, null), 2_000))
        assertNull(Rings.next(null, RoomEvent.Ring("r1", "ana@x.co", 500.0, "Ana", null), 1_000))
    }

    @Test fun audioGoesToAHeadsetElseTheLoudspeaker() {
        assertEquals(AudioKind.Speaker, AudioRoute.defaultOutput(listOf(AudioKind.Earpiece, AudioKind.Speaker)))
        assertEquals(AudioKind.Bluetooth, AudioRoute.defaultOutput(listOf(AudioKind.Earpiece, AudioKind.Speaker, AudioKind.Wired, AudioKind.Bluetooth)))
        // A chosen device that went away: the default; one that came back: used again.
        assertEquals(AudioKind.Speaker, AudioRoute.output(AudioKind.Bluetooth, listOf(AudioKind.Earpiece, AudioKind.Speaker)))
        assertEquals(AudioKind.Earpiece, AudioRoute.output(AudioKind.Earpiece, listOf(AudioKind.Earpiece, AudioKind.Speaker, AudioKind.Wired)))
        assertEquals(AudioKind.System, AudioRoute.input(AudioKind.Usb, listOf(AudioKind.Builtin)))
        assertEquals(AudioKind.Wired, AudioRoute.outputKind(AudioDeviceInfo.TYPE_WIRED_HEADPHONES))
        assertEquals(AudioKind.Bluetooth, AudioRoute.inputKind(AudioDeviceInfo.TYPE_BLUETOOTH_SCO))
    }

    @Test fun theMeterReadsDecibels() {
        assertEquals(0, CallPlan.meter(0.0))
        assertEquals(100, CallPlan.meter(1.0))
        assertEquals(60, CallPlan.meter(0.1))
        assertEquals(30, WebRtcMedia.screenSize(1440, 3120).first / 36)
        assertEquals(1080 to 2340, WebRtcMedia.screenSize(1440, 3120))
    }

    @Test fun blurKeepsThePersonAndBlursTheRoom() {
        val fg = intArrayOf(0xFFFF0000.toInt(), 0xFFFF0000.toInt(), 0xFFFF0000.toInt())
        val bg = intArrayOf(0xFF0000FF.toInt(), 0xFF0000FF.toInt(), 0xFF0000FF.toInt())
        BlurProcessor.composite(fg, bg, floatArrayOf(1f, 0f, 0.5f))
        assertEquals(0xFFFF0000.toInt(), fg[0])
        assertEquals(0xFF0000FF.toInt(), fg[1])
        assertEquals(0xFF7F007F.toInt(), fg[2])
        assertEquals(640 to 360, BlurProcessor.fit(1280, 720, 640))
        assertEquals(Blur.Light, Blur.of("Light"))
        assertEquals(Blur.None, Blur.of(null))
    }

    @Test fun theServersRingPushIsACall() {
        assertTrue(RingNotification.matches("Ana está ligando para você", "📞"))
        assertTrue(RingNotification.matches("Ana is calling you", " 📞 "))
        assertEquals(false, RingNotification.matches("Ana mencionou você", "📞"))
        assertEquals(false, RingNotification.matches("Ana está ligando para você", "oi"))
    }
}
