package cx.deco.android.features.chat

import cx.deco.android.core.chat.Message
import cx.deco.android.features.notifications.NotificationLinks
import cx.deco.android.features.notifications.RoomLink
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** chat.new-messages-pill / chat.unread-divider: the cases of web chat-viewport/controller.ts (decocms/chat#1498). */
class NewMessagesTest {
    private val me = "me@deco.cx"
    private val ana = "ana@deco.cx"
    private val context = RichContext(me = setOf("me"))

    private val thread = listOf(
        Message(1, author = ana, text = "oi"),
        Message(2, author = me, text = "oi Ana"),
        Message(3, author = me, text = "meu agente", kind = "agent"),
        Message(4, author = ana, text = "@me olha isso"),
        Message(5, author = me, text = "vi"),
        Message(6, author = ana, text = "e isso, @me?"),
    )

    @Test fun yourAgentsLinesAreNotYours() {
        assertTrue(NewMessages.mine(thread[1], me))
        assertFalse(NewMessages.mine(thread[2], me))
        assertFalse(NewMessages.mine(thread[0], me))
        assertFalse(NewMessages.mine(thread[1], null))
    }

    @Test fun theReadPointIsTheRoomsRaisedByWhatYouSawInTheThread() {
        assertEquals(10L, NewMessages.readPoint(10, null))
        assertEquals(14L, NewMessages.readPoint(10, 14))
        assertEquals(10L, NewMessages.readPoint(10, 3))
        // Unknown: the thread opens at the end, no line.
        assertNull(NewMessages.readPoint(null, 14))
    }

    @Test fun theLineGoesOverTheFirstMessageAfterTheReadPointThatIsNotYours() {
        // Read up to 1: 2 is yours, so the line is over your agent's 3, and counts 3, 4 and 6.
        assertEquals(3L, NewMessages.firstUnread(thread, 1, me))
        assertEquals(3, NewMessages.unreadCount(thread, 3, me))
        assertEquals(1, NewMessages.unreadCount(thread, 6, me))
        // Everything read, or the read point unknown: no line, the thread opens at the end.
        assertNull(NewMessages.firstUnread(thread, 6, me))
        assertNull(NewMessages.firstUnread(thread, null, me))
        // Only yours after it: nothing unread.
        assertNull(NewMessages.firstUnread(thread.take(2), 1, me))
        // The line's message is gone: no line.
        assertNull(NewMessages.unreadCount(thread, 99, me))
    }

    @Test fun theDownButtonCountsWhatCameAfterYouLeftTheBottomNotYours() {
        assertEquals(0, NewMessages.countBelow(thread, null, me))
        assertEquals(2, NewMessages.countBelow(thread, 3, me))
        assertEquals(3, NewMessages.countBelow(thread, 2, me))
        assertEquals(0, NewMessages.countBelow(thread, 6, me))
    }

    @Test fun theDownButtonShowsAwayFromTheEndWithNewOnesOrFar() {
        assertFalse(NewMessages.showsLatest(atBottom = true, count = 4, far = true))
        assertFalse(NewMessages.showsLatest(atBottom = false, count = 0, far = false))
        assertTrue(NewMessages.showsLatest(atBottom = false, count = 1, far = false))
        assertTrue(NewMessages.showsLatest(atBottom = false, count = 0, far = true))
    }

    @Test fun atTheBottomWithin80AndFarBeyondOneChatHeight() {
        assertTrue(NewMessages.atBottom(0, 80, 80f))
        assertFalse(NewMessages.atBottom(0, 81, 80f))
        assertFalse(NewMessages.atBottom(1, 0, 80f))
        assertFalse(NewMessages.far(NewMessages.distanceFromBottom(2, 100, 300f), 800))
        assertTrue(NewMessages.far(NewMessages.distanceFromBottom(3, 0, 300f), 800))
    }

    @Test fun theAtButtonCountsYourUnreadMentionsLessTheOnesPassed() {
        val mentions = { m: Message -> mentionsReader(m, me, context) }
        assertEquals(listOf(4L, 6L), NewMessages.mentions(thread, 1, emptySet(), mentions))
        assertEquals(listOf(6L), NewMessages.mentions(thread, 4, emptySet(), mentions))
        assertEquals(listOf(6L), NewMessages.mentions(thread, 1, setOf(4L), mentions))
        assertEquals(emptyList<Long>(), NewMessages.mentions(thread, null, emptySet(), mentions))
        // Your own line naming you and a deleted one are not mentions of you.
        assertFalse(mentionsReader(Message(7, author = me, text = "@me"), me, context))
        assertFalse(mentionsReader(Message(8, author = ana, text = "@me", deleted = true), me, context))
    }

    @Test fun aNotificationOpensTheThreadNotItsMessage() {
        // web service-worker/payload.ts drops the push's #m<id>: a room opens at what you last read.
        assertEquals(RoomLink("r1", "t1"), NotificationLinks.opening(RoomLink("r1", "t1", 42)))
        assertEquals(RoomLink("r1"), NotificationLinks.opening(RoomLink("r1", "main", 42)))
        val parsed = NotificationLinks.parse(NotificationLinks.uri(RoomLink("r1", "t1", 42)))!!
        assertNull(NotificationLinks.opening(parsed).messageId)
    }

    @Test fun theLatestButtonJumpsFirstOnlyFromMoreThanTwoScreensUp() {
        // chat#1500: up to two chat heights it glides from where you are.
        assertNull(NewMessages.glideJump(0f, 800))
        assertNull(NewMessages.glideJump(1600f, 800))
        // Further: at once to one chat height above the end, then the glide.
        assertEquals(800, NewMessages.glideJump(1601f, 800))
        assertEquals(800, NewMessages.glideJump(50_000f, 800))
        // Not laid out yet: no jump.
        assertNull(NewMessages.glideJump(50_000f, 0))
    }

    @Test fun aCachedOpenLandsOnTheLineWhenTheReadPointIsKnown() {
        // From the device's copy with a read point: open now (the line shows offline).
        assertTrue(NewMessages.opensNow(opened = false, openedCached = false, cached = true, point = 10, divider = null, moved = false))
        // No read point: the copy draws at the end until the room answers.
        assertFalse(NewMessages.opensNow(opened = false, openedCached = false, cached = true, point = null, divider = null, moved = false))
        assertTrue(NewMessages.opensNow(opened = false, openedCached = false, cached = false, point = null, divider = null, moved = false))
        // The room answers after a cached open with nothing unread: open again at its newer messages.
        assertTrue(NewMessages.opensNow(opened = true, openedCached = true, cached = false, point = 10, divider = null, moved = false))
        // ...not when the copy had a line, you moved, or the open was the room's.
        assertFalse(NewMessages.opensNow(opened = true, openedCached = true, cached = false, point = 10, divider = 12, moved = false))
        assertFalse(NewMessages.opensNow(opened = true, openedCached = true, cached = false, point = 10, divider = null, moved = true))
        assertFalse(NewMessages.opensNow(opened = true, openedCached = false, cached = false, point = 10, divider = null, moved = false))
    }

    @Test fun theMentionButtonPagesOlderWhileAGapIsAfterTheReadPoint() {
        assertTrue(NewMessages.needsOlder(oldestLoaded = 50, from = 10, hasOlder = true))
        assertFalse(NewMessages.needsOlder(oldestLoaded = 10, from = 10, hasOlder = true))
        assertFalse(NewMessages.needsOlder(oldestLoaded = 5, from = 10, hasOlder = true))
        assertFalse(NewMessages.needsOlder(oldestLoaded = 50, from = 10, hasOlder = false))
        assertFalse(NewMessages.needsOlder(oldestLoaded = 50, from = null, hasOlder = true))
    }
}
