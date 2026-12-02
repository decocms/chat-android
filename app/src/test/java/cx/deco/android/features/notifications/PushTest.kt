package cx.deco.android.features.notifications

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PushTest {
    /** The server's data keys (decocms/chat src/fcm.ts). */
    @Test fun parsesTheServersData() {
        val push = PushMessage.parse(
            mapOf("title" to "Ana · Produto", "body" to "pode olhar?", "url" to "/b/r1?t=e1#m9", "tag" to "vb-r1", "book" to "r1", "thread" to "e1", "msg" to "9"),
        )!!
        assertEquals("Ana · Produto", push.title)
        assertEquals("pode olhar?", push.body)
        assertEquals("vb-r1", push.tag)
        assertEquals(RoomLink("r1", "e1", 9), push.link)
    }

    @Test fun fallsBackToTheUrl() {
        val push = PushMessage.parse(mapOf("title" to "Ana", "body" to "oi", "url" to "/b/d2#m7"))!!
        assertEquals(RoomLink("d2", null, 7), push.link)
        assertEquals("vb-d2", push.tag)
        assertEquals(RoomLink("r3", "e 4", null), PushMessage.parse(mapOf("url" to "/b/r3?t=e%204"))!!.link)
        assertEquals("deco.chat", PushMessage.parse(mapOf("book" to "r3"))!!.title)
    }

    /** The server's test push (src/api.ts testPush): no room, so the tap opens the app. */
    @Test fun theTestPushOpensTheApp() {
        val push = PushMessage.parse(mapOf("title" to "Notificações ligadas", "body" to "Assim chega", "url" to "/", "tag" to "test"))!!
        assertNull(push.link)
        assertEquals("test", push.tag)
        assertTrue(push.isTest)
        assertFalse(PushMessage.parse(mapOf("title" to "Ana", "url" to "/b/r1#m2", "tag" to "test"))!!.isTest)
        assertEquals("deco-chat", PushMessage.parse(mapOf("title" to "x", "url" to "/"))!!.tag)
    }

    @Test fun nothingToSayIsDropped() {
        assertNull(PushMessage.parse(mapOf("url" to "/")))
        assertNull(PushMessage.parse(emptyMap()))
    }

    @Test fun showsOnlyWithTheAppClosed() {
        assertTrue(PushPolicy.shows(signedIn = true, notificationsOn = true, visible = false))
        assertFalse(PushPolicy.shows(signedIn = true, notificationsOn = true, visible = true))
        assertFalse(PushPolicy.shows(signedIn = false, notificationsOn = true, visible = false))
        assertFalse(PushPolicy.shows(signedIn = true, notificationsOn = false, visible = false))
    }

    /** The welcome push shows on screen too (it is the answer to turning Notificações on), never signed out or off. */
    @Test fun theTestPushShowsWithTheAppOpen() {
        assertTrue(PushPolicy.shows(signedIn = true, notificationsOn = true, visible = true, test = true))
        assertFalse(PushPolicy.shows(signedIn = false, notificationsOn = true, visible = true, test = true))
        assertFalse(PushPolicy.shows(signedIn = true, notificationsOn = false, visible = true, test = true))
    }

    /** Android 13+ asks once, the first time the app opens signed in, only while the system can still ask. */
    @Test fun asksOnceOnAndroid13() {
        assertTrue(shouldAskOnce(33, prompted = false, on = false, permission = Permission.Ask))
        assertFalse(shouldAskOnce(33, prompted = true, on = false, permission = Permission.Ask))
        assertFalse(shouldAskOnce(32, prompted = false, on = false, permission = Permission.Ask))
        assertFalse(shouldAskOnce(34, prompted = false, on = true, permission = Permission.Ask))
        assertFalse(shouldAskOnce(34, prompted = false, on = false, permission = Permission.Granted))
        assertFalse(shouldAskOnce(34, prompted = false, on = false, permission = Permission.Blocked))
    }
}
