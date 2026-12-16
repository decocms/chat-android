package cx.deco.android.features.notifications

import cx.deco.android.core.Prefs
import cx.deco.android.core.chat.Book
import cx.deco.android.core.chat.Inbox
import cx.deco.android.core.chat.Me
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class ChimeTest {
    /** notifications.sound: rings for another room, not for the one on screen, not when off, not in the background. */
    @Test fun ringsOnlyForRoomsNotOnScreen() {
        assertFalse(AlertPolicy.rings("a", openRoom = "a", soundOn = true, visible = true))
        assertTrue(AlertPolicy.rings("b", openRoom = "a", soundOn = true, visible = true))
        assertTrue(AlertPolicy.rings("b", openRoom = null, soundOn = true, visible = true))
        assertFalse(AlertPolicy.rings("b", openRoom = "a", soundOn = false, visible = true))
        assertFalse(AlertPolicy.rings("b", openRoom = null, soundOn = true, visible = false))
    }

    /** The web's two notes: A5 then E6 120 ms later, silent at both ends. */
    @Test fun toneIsTheWebsChime() {
        val rate = ChimeTone.SAMPLE_RATE
        val pcm = ChimeTone.pcm(rate)
        assertEquals((0.67 * rate).toInt().toDouble(), pcm.size.toDouble(), 2.0)
        assertEquals(0, pcm[0].toInt())
        assertTrue(abs(pcm.last().toInt()) < 50)
        // Between 30 and 110 ms only the first note sounds: ~880 Hz by its zero crossings.
        assertEquals(880.0, frequency(pcm, rate, 0.03, 0.11), 15.0)
        // After 570 ms only the second: ~1318.5 Hz.
        assertEquals(1318.5, frequency(pcm, rate, 0.58, 0.64), 40.0)
        // It is loud enough to hear and never clips.
        assertTrue(pcm.maxOf { abs(it.toInt()) } in 5_000..Short.MAX_VALUE)
    }

    @Test fun envelopeRisesThenFades() {
        assertEquals(0.0, ChimeTone.envelope(-0.01), 0.0)
        assertEquals(0.5, ChimeTone.envelope(0.01), 1e-9)
        assertEquals(1.0, ChimeTone.envelope(0.02), 1e-9)
        assertEquals(0.001 / 0.18, ChimeTone.envelope(0.5), 1e-6)
        assertEquals(0.0, ChimeTone.envelope(0.56), 0.0)
    }

    private fun frequency(pcm: ShortArray, rate: Int, from: Double, to: Double): Double {
        val a = (from * rate).toInt()
        val b = (to * rate).toInt()
        var crossings = 0
        for (i in a + 1 until b) if ((pcm[i - 1] < 0) != (pcm[i] < 0)) crossings++
        return crossings / 2.0 / (to - from)
    }
}

class NoticesTest {
    private val me = "dex@deco.cx"

    private fun wait(book: String, ref: String, ts: Double = 1.0, author: String = "ana@deco.cx") = Me.Wait(
        bookId = book, room = "Produto", ref = ref, thread = "e1", author = author, authorName = "Ana".takeIf { author.isNotEmpty() }, text = "pode olhar?", ts = ts,
    )

    private fun dm(id: String, lastHuman: Long, read: Long, by: String = "ana@deco.cx") =
        Book(id = id, dm = true, lastHumanId = lastHuman, readId = read, lastBy = by, lastByName = "Ana", lastText = "oi", peerName = "Ana")

    @Test fun firstLookOnlySetsTheBaseline() {
        val now = Me(email = me, waits = listOf(wait("r1", "ue1")), books = listOf(dm("d1", 3, 1)))
        assertTrue(Notices.new(null, now, null).isEmpty())
    }

    @Test fun newWaitsMentionsAndDms() {
        val before = Seen(waits = setOf("r1:ue1"), dms = mapOf("d1" to 3))
        val now = Me(
            email = me,
            waits = listOf(wait("r1", "ue1"), wait("r2", "ue1"), wait("r3", "a12"), wait("r5", "r30")),
            books = listOf(dm("d1", 3, 1), dm("d2", 7, 6)),
        )
        val inbox = Inbox(mentions = listOf(Inbox.Mention(bookId = "r4", room = "Vendas", msgId = 40, thread = "main", authorName = "Bia", text = "@dex olha")))
        val got = Notices.new(before, now, inbox)
        assertEquals(listOf("r2", "r3", "r5", "r4", "d2"), got.map { it.roomId })
        val unread = got[0]
        assertEquals(Notice.Kind.Message, unread.kind)
        assertEquals("Ana", unread.who)
        assertNull(unread.messageId)
        assertEquals("e1", unread.thread)
        val agent = got[1]
        assertEquals(Notice.Kind.Agent, agent.kind)
        assertNull(agent.who)
        assertEquals(12L, agent.messageId)
        val answer = got[2]
        assertEquals(Notice.Kind.Message, answer.kind)
        assertEquals(30L, answer.messageId)
        assertEquals(Notice.Kind.Mention, got[3].kind)
        assertEquals(40L, got[3].messageId)
        val direct = got[4]
        assertEquals(Notice.Kind.Dm, direct.kind)
        assertNull(direct.room)
        assertEquals(7L, direct.messageId)
    }

    /** decocms/chat#1325: only what is addressed to you notifies, as the server's push. */
    @Test fun onlyWhatIsAddressedToYou() {
        val now = Me(
            email = me,
            waits = listOf(
                wait("r1", "m5"), // someone waits on your answer, without naming you: the server pushes no ask
                wait("r2", "t9"), // a task to review
                wait("r3", "e3"), // your open thread
                wait("r4", "ue4", author = ""), // a task in review made the thread unread: no author, no push
                wait("d1", "umain"), // a DM's unread: the DM's own notice says it
            ),
            books = listOf(dm("d1", 3, 3)),
        )
        assertTrue(Notices.new(Seen(), now, null).isEmpty())
    }

    @Test fun nothingTwiceAndNotYourOwn() {
        val now = Me(email = me, waits = listOf(wait("r1", "ue1"), wait("r1", "e3")), books = listOf(dm("d1", 4, 1, by = me), dm("d2", 5, 5)))
        val seen = Seen.of(now, null)
        assertTrue(Notices.new(seen, now, null).isEmpty())
        // Your own message in a DM (from another device), an already read DM, your open thread (e…): no notice.
        val quiet = now.copy(waits = listOf(wait("r1", "e3")))
        assertTrue(Notices.new(Seen(), quiet, null).isEmpty())
    }

    @Test fun onePerRoomNewestWins() {
        val now = Me(email = me, waits = listOf(wait("r1", "a5", ts = 1.0), wait("r1", "a6", ts = 2.0)))
        val got = Notices.new(Seen(), now, null)
        assertEquals(1, got.size)
        assertEquals(6L, got.single().messageId)
        assertEquals("vb-r1", got.single().tag)
    }

    @Test fun seenSurvivesTheDisk() {
        val seen = Seen(waits = setOf("a:m1"), mentions = setOf("b:d2"), dms = mapOf("c" to 9))
        assertEquals(seen, Seen.decode(seen.encode()))
        assertNull(Seen.decode("not json"))
    }
}

class NotificationLinksTest {
    @Test fun roundTrip() {
        val link = RoomLink("a6879c369533", "e65 45", 98)
        assertEquals("cx.deco.android://room/a6879c369533?t=e65%2045&m=98", NotificationLinks.uri(link))
        assertEquals(link, NotificationLinks.parse(NotificationLinks.uri(link)))
    }

    @Test fun mainThreadIsLeftOut() {
        assertEquals("cx.deco.android://room/r1", NotificationLinks.uri(RoomLink("r1", "main")))
        assertEquals(RoomLink("r1"), NotificationLinks.parse("cx.deco.android://room/r1"))
    }

    @Test fun otherLinksAreNotNotifications() {
        assertNull(NotificationLinks.parse("cx.deco.android://signed-in"))
        assertNull(NotificationLinks.parse("https://chat.decocms.com/b/r1"))
        assertNull(NotificationLinks.parse("cx.deco.android://room/"))
        assertNull(NotificationLinks.parse(null))
    }
}

class PermissionTest {
    @Test fun decides() {
        // Before Android 13 there is no dialog: on unless turned off in the system.
        assertEquals(Permission.Granted, Permission.decide(false, enabled = true, granted = true, asked = false, rationale = false, channelOff = false))
        assertEquals(Permission.Blocked, Permission.decide(false, enabled = false, granted = true, asked = false, rationale = false, channelOff = false))
        // Android 13+: never asked → ask; "no" once → ask again; "no" for good → blocked.
        assertEquals(Permission.Ask, Permission.decide(true, enabled = false, granted = false, asked = false, rationale = false, channelOff = false))
        assertEquals(Permission.Ask, Permission.decide(true, enabled = false, granted = false, asked = true, rationale = true, channelOff = false))
        assertEquals(Permission.Blocked, Permission.decide(true, enabled = false, granted = false, asked = true, rationale = false, channelOff = false))
        // Allowed, but our channel muted in the system's settings.
        assertEquals(Permission.Blocked, Permission.decide(true, enabled = true, granted = true, asked = true, rationale = false, channelOff = true))
    }
}

class AlertPrefsTest {
    private class Memory : Prefs.Store {
        val map = mutableMapOf<String, Any?>()
        override fun string(key: String) = map[key] as String?
        override fun putString(key: String, value: String?) { map[key] = value }
        override fun bool(key: String) = map[key] as Boolean? ?: false
        override fun putBool(key: String, value: Boolean) { map[key] = value }
    }

    @Test fun soundOnNotificationsOffByDefaultAndKept() {
        val store = Memory()
        val prefs = AlertPrefs(store)
        assertTrue(prefs.sound.value)
        assertFalse(prefs.notifications.value)
        prefs.setSound(false)
        prefs.setNotifications(true)
        prefs.seen = Seen(waits = setOf("a:m1"))
        val again = AlertPrefs(store)
        assertFalse(again.sound.value)
        assertTrue(again.notifications.value)
        assertEquals(setOf("a:m1"), again.seen?.waits)
        again.clearPerson()
        assertNull(AlertPrefs(store).seen)
        assertTrue(AlertPrefs(store).notifications.value)
    }
}
