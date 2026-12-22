package cx.deco.android.features.room

import cx.deco.android.features.home.RoomPill
import cx.deco.android.core.chat.Epic
import cx.deco.android.core.chat.InboxThread
import cx.deco.android.core.chat.InboxThreadsPage
import cx.deco.android.core.chat.Me
import cx.deco.android.core.chat.Message
import cx.deco.android.core.chat.RoomEvent
import cx.deco.android.core.chat.RoomState
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The room's Pra você follows the server (web room-sidebar/inbox.ts `scopedForYou` + `scopedForYouPreview`,
 * application/inbox.ts with a room): a thread is in iff open, not dismissed and (the server lists it, it waits on you,
 * or it is in the room copy's bounded preview while the server's scope is incomplete); a pending dismissal hides it.
 */
class RoomForYouTest {
    private val T = 1_700_000_000.0

    /** "mine" is mine by the room's copy; "theirs" only the server says is for me; "asks" waits on me (its badge does not move it: the newest first, decocms/chat#1523). */
    private val state = RoomState(
        me = "me@x",
        loaded = true,
        epics = listOf(
            Epic("mine", owner = "me@x", created = T + 300),
            Epic("theirs", owner = "ana@x", created = T + 200),
            Epic("asks", owner = "ana@x", created = T + 100),
            Epic("closed", owner = "me@x", created = T + 400, done = true),
            Epic("nope", owner = "me@x", created = T + 50),
        ),
        byId = mapOf(7L to Message(7, thread = "theirs", author = "ana@x", ts = (T + 200) * 1000)),
        dismissedThreads = setOf("nope"),
    )
    private val me = Me(email = "me@x", waits = listOf(Me.Wait(bookId = "r", ref = "m1", thread = "asks")))

    private fun ids(scope: RoomForYou.Scope, limit: Int = RoomForYou.PAGE) =
        RoomForYou.tab(state, me, "r", scope, limit).rows.map { it.epic.id }

    @Test fun beforeTheFirstReadTheRoomCopyPreviewsAndWaitsAreIn() {
        assertEquals(listOf("mine", "asks"), ids(RoomForYou.Scope()))
    }

    @Test fun theServerAddsWhatTheRoomCopyDoesNotKnow_butNeverDoneOrDismissed() {
        val scope = RoomForYou.Scope(ids = setOf("theirs", "closed", "nope"), phase = RoomForYou.Phase.Ready)
        assertEquals(listOf("mine", "theirs", "asks"), ids(scope))
    }

    @Test fun aCompleteScopeDropsThePreview() {
        val scope = RoomForYou.Scope(ids = setOf("theirs"), complete = true, phase = RoomForYou.Phase.Ready)
        assertEquals(listOf("theirs", "asks"), ids(scope))
    }

    @Test fun thePreviewIsBounded_andSaysWhenTheRoomCopyHasMore() {
        val scope = RoomForYou.Scope()
        val local = PhoneThreads.forYou(state, me, "r")
        val need = RoomForYou.waiting(me, "r")
        assertEquals(emptySet<String>(), RoomForYou.preview(local, need, complete = false, limit = 0))
        assertTrue(RoomForYou.tab(state, me, "r", scope, 0).localMore)
        assertFalse(RoomForYou.tab(state, me, "r", scope, 1).localMore)
        assertEquals(listOf("asks"), ids(scope, limit = 0))
    }

    @Test fun aPendingDismissalHidesTheRow_untilSomethingNewer() {
        val at = (T + 200) * 1000
        val pending = RoomForYou.Scope(ids = setOf("theirs"), dismissals = mapOf("theirs" to RoomForYou.Dismissal(at, seenId = 7)))
        assertFalse("theirs" in ids(pending))
        val older = pending.copy(dismissals = mapOf("theirs" to RoomForYou.Dismissal(at - 1, seenId = 6)))
        assertTrue("theirs" in ids(older))
        val confirmed = pending.copy(dismissals = mapOf("theirs" to RoomForYou.Dismissal(0.0, 0, confirmed = true)))
        assertFalse("theirs" in ids(confirmed))
    }

    @Test fun theReaderKeepsTheRoomsIds_pagesAndScopeComplete() = runBlocking {
        val asked = mutableListOf<Pair<Int, String?>>()
        val reader = RoomForYou.Reader(this, "r") { limit, cursor ->
            asked += limit to cursor
            if (cursor == null) {
                InboxThreadsPage(listOf(InboxThread(bookId = "r", thread = "a")), next = "c1", scopeComplete = false)
            } else {
                InboxThreadsPage(listOf(InboxThread(bookId = "r", thread = "b")), next = null, scopeComplete = true)
            }
        }
        reader.open()
        delay(20)
        assertEquals(setOf("a"), reader.state.value.ids)
        assertEquals("c1", reader.state.value.next)
        assertFalse(reader.state.value.complete)
        reader.more()
        delay(20)
        assertEquals(setOf("a", "b"), reader.state.value.ids)
        assertTrue(reader.state.value.complete)
        assertEquals(listOf(RoomForYou.PAGE to null, RoomForYou.PAGE to "c1"), asked)
    }

    @Test fun aPageWithAnotherRoomsRowIsNeverComplete() = runBlocking {
        val reader = RoomForYou.Reader(this, "r") { _, _ ->
            InboxThreadsPage(listOf(InboxThread(bookId = "x", thread = "a")), next = "c", scopeComplete = true)
        }
        reader.open()
        delay(20)
        assertEquals(emptySet<String>(), reader.state.value.ids)
        assertFalse(reader.state.value.complete)
        assertEquals(null, reader.state.value.next)
    }

    @Test fun theFollowingProjectedNoticeParses_onlyThatRoomNotice() {
        assertEquals(
            RoomEvent.FollowingProjected("r"),
            RoomEvent.parse("""{"jsonrpc":"2.0","method":"room","params":{"book":"r","ids":[],"kind":"state","what":"threadFollowProjected","seq":4}}"""),
        )
        assertEquals(null, RoomEvent.parse("""{"jsonrpc":"2.0","method":"room","params":{"book":"r","ids":[1],"kind":"new"}}"""))
        assertEquals(null, RoomEvent.parse("""{"jsonrpc":"2.0","method":"room","params":{"book":"r","ids":[],"kind":"state","what":"files"}}"""))
    }

    /** web application/inbox.ts `stopFollowing`: this room's notice reads the list again, once per burst; another room's does not. */
    @Test fun theFollowingProjectedNoticeReadsThisRoomAgain() = runBlocking {
        var reads = 0
        val reader = RoomForYou.Reader(this, "r") { _, _ ->
            reads++
            InboxThreadsPage(emptyList(), next = null, scopeComplete = false)
        }
        reader.followingProjected("r")
        delay(RoomForYou.AGAIN_MS + 100)
        assertEquals("nothing to redo before the first read", 0, reads)
        reader.open()
        delay(20)
        assertEquals(1, reads)
        reader.followingProjected("x")
        reader.followingProjected("r")
        reader.followingProjected("r")
        delay(RoomForYou.AGAIN_MS + 100)
        assertEquals(2, reads)
    }

    /** web InboxList + RoomScene `retry`: a failed read keeps the preview, says so, and "Tentar de novo" reads again. */
    @Test fun aFailedReadKeepsThePreview_andTryAgainReadsAgain() = runBlocking {
        var fail = true
        val reader = RoomForYou.Reader(this, "r") { _, _ ->
            if (fail) error("offline")
            InboxThreadsPage(listOf(InboxThread(bookId = "r", thread = "theirs")), next = null, scopeComplete = true)
        }
        assertFalse(RoomForYou.failed(reader.state.value))
        reader.open()
        delay(20)
        assertTrue(RoomForYou.failed(reader.state.value))
        assertEquals(listOf("mine", "asks"), ids(reader.state.value))
        fail = false
        reader.refresh()
        delay(20)
        assertFalse(RoomForYou.failed(reader.state.value))
        assertEquals(listOf("theirs", "asks"), ids(reader.state.value))
    }

    // room-sidebar.tabs (Pamela, deco.chat c0078524): a room opens on Pra você, also when it has nothing for you; its
    // empty state counts the open threads that lead to Todas. A pill you pick follows you to the next room.
    @Test fun aRoomOpensOnPraVoceEvenWhenNothingIsForYou_andOnThePillYouPicked() {
        val before = RoomForYou.picked
        try {
            RoomForYou.picked = RoomPill.You
            val nobody = Me(email = "zoe@x")
            val read = RoomForYou.Scope(complete = true, phase = RoomForYou.Phase.Ready)
            val empty = RoomForYou.tab(state, nobody, "r", read, RoomForYou.PAGE).rows
            assertTrue(empty.isEmpty())
            assertEquals(4, RoomForYou.openCount(PhoneThreads.all(state, nobody, "r")))
            assertEquals(RoomPill.You, RoomForYou.landing())
            RoomForYou.picked = RoomPill.All
            assertEquals(RoomPill.All, RoomForYou.landing())
            RoomForYou.picked = RoomPill.Unread
            assertEquals(RoomPill.Unread, RoomForYou.landing())
        } finally {
            RoomForYou.picked = before
        }
    }
}
