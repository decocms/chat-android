package cx.deco.android.features.room

import cx.deco.android.core.chat.Epic
import cx.deco.android.core.chat.MAIN_THREAD
import cx.deco.android.core.chat.Me
import cx.deco.android.core.chat.Message
import cx.deco.android.core.chat.ThreadFile
import cx.deco.android.core.chat.RoomState
import cx.deco.android.core.chat.Suggestion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RoomShellTest {
    @Test fun aPhoneIsOneColumnATabletPutsThePaneBesideAndKeepsTheSidebar() {
        val phone = RoomShell.layout(412, paneOpen = true)
        assertTrue(phone.compact)
        assertFalse(phone.sidebar)
        // Unfolded foldable (~840dp): sidebar until a pane opens, then the pane wins the space.
        assertTrue(RoomShell.layout(841, paneOpen = false).sidebar)
        val fold = RoomShell.layout(841, paneOpen = true)
        assertTrue(fold.paneBeside)
        assertFalse(fold.sidebar)
        // Tablet landscape: all three.
        val tablet = RoomShell.layout(1280, paneOpen = true)
        assertTrue(tablet.sidebar && tablet.paneBeside)
        // A small tablet in portrait: beside, no sidebar.
        assertEquals(RoomShell.Layout(sidebar = false, paneBeside = true), RoomShell.layout(744, paneOpen = true))
    }

    private val epics = listOf(
        Epic("a", "A", owner = "dex@x", tasks = listOf(Epic.Task("t1", done = true), Epic.Task("t2"))),
        Epic("b", "B", owner = "ana@x", tasks = listOf(Epic.Task("t3", owner = "dex@x"))),
        Epic("c", "C", owner = "ana@x", status = "done"),
        Epic("d", "D", owner = "ana@x", parent = "a"),
        Epic("e", "E", owner = "dex@x", archived = true),
    )
    private val state = RoomState(title = "Sala", me = "dex@x", members = listOf("dex@x", "ana@x", "bob@x"), epics = epics, loaded = true)

    @Test fun headerSaysWhoIsHereOrTheThreadsTasks() {
        assertEquals(RoomShell.Subtitle.People(3), RoomShell.subtitle(state, MAIN_THREAD, connected = true, isDm = false))
        assertEquals(RoomShell.Subtitle.Online(2, 3), RoomShell.subtitle(state.copy(online = listOf("dex@x", "ana@x")), MAIN_THREAD, true, false))
        assertEquals(RoomShell.Subtitle.Thread("Sala", 1, 2), RoomShell.subtitle(state, "a", true, false))
        assertEquals(RoomShell.Subtitle.Reconnecting, RoomShell.subtitle(state, "a", false, false))
        assertEquals(RoomShell.Subtitle.Alone, RoomShell.subtitle(state.copy(members = listOf("dex@x")), MAIN_THREAD, true, false))
        assertEquals(RoomShell.Subtitle.DmOnline, RoomShell.subtitle(state.copy(online = listOf("ana@x")), MAIN_THREAD, true, isDm = true))
        assertEquals(RoomShell.Subtitle.None, RoomShell.subtitle(state, MAIN_THREAD, true, isDm = true))
    }

    @Test fun tabsFilterMineOpenDoneAndHideArchived() {
        fun ids(tab: RoomShell.Tab) = RoomShell.threads(epics, tab, "dex@x").map { it.id }
        assertEquals(listOf("a", "b"), ids(RoomShell.Tab.Mine))
        assertEquals(listOf("a", "b", "d"), ids(RoomShell.Tab.Open))
        assertEquals(listOf("c"), ids(RoomShell.Tab.Done))
    }

    @Test fun subThreadsSitUnderTheirParentAndTheListFoldsKeepingTheOpenOne() {
        val (rows, hidden) = RoomShell.visibleThreads(state, RoomShell.Tab.Open, "b", expanded = false)
        assertEquals(listOf("a" to 0, "d" to 1, "b" to 0), rows.map { it.first.id to it.second })
        assertEquals(0, hidden)
        val many = state.copy(epics = (1..14).map { Epic("x$it", "X$it") })
        val (short, left) = RoomShell.visibleThreads(many, RoomShell.Tab.Open, "x13", expanded = false)
        assertEquals(11, short.size)
        assertEquals("x13", short.last().first.id)
        assertEquals(3, left)
        assertEquals(14, RoomShell.visibleThreads(many, RoomShell.Tab.Open, "x13", expanded = true).first.size)
    }

    @Test fun movingSwapsOnlyWithAnOpenSibling() {
        assertEquals(listOf("b", "a", "c", "d", "e"), RoomShell.move(epics, "b", up = true))
        // d's only sibling under a: nowhere to go.
        assertNull(RoomShell.move(epics, "d", up = true))
        assertNull(RoomShell.move(epics, "a", up = true))
    }

    @Test fun draggingTakesTheTargetsSlotAmongOpenSiblings() {
        assertEquals(listOf("b", "a", "c", "d", "e"), RoomShell.place(epics, "a", "b"))
        val four = (1..4).map { Epic("x$it", "X$it") }
        assertEquals(listOf("x4", "x1", "x2", "x3"), RoomShell.place(four, "x4", "x1"))
        assertEquals(listOf("x2", "x3", "x1", "x4"), RoomShell.place(four, "x1", "x3"))
        // Done threads keep their place; a done one sits between open siblings untouched.
        val mixed = listOf(Epic("p", "P"), Epic("q", "Q", status = "done"), Epic("r", "R"))
        assertEquals(listOf("r", "q", "p"), RoomShell.place(mixed, "r", "p"))
        // Not siblings, a done thread, or itself: no move.
        assertNull(RoomShell.place(epics, "d", "a"))
        assertNull(RoomShell.place(epics, "c", "a"))
        assertNull(RoomShell.place(epics, "a", "a"))
    }

    @Test fun backClosesThePaneThenGoesToMainThenLeaves() {
        assertEquals(RoomShell.Back.ClosePane, RoomShell.back(paneOpenAlone = true, thread = "a"))
        assertEquals(RoomShell.Back.MainThread, RoomShell.back(false, "a"))
        assertEquals(RoomShell.Back.LeaveRoom, RoomShell.back(false, MAIN_THREAD))
    }

    @Test fun backReturnsToThePreviousThreadFirst() {
        assertEquals(RoomShell.Back.PreviousThread, RoomShell.back(false, "a", previous = true))
        assertEquals(RoomShell.Back.PreviousThread, RoomShell.back(false, MAIN_THREAD, previous = true))
        assertEquals(RoomShell.Back.ClosePane, RoomShell.back(true, "a", previous = true))
    }

    @Test fun theBackArrowCountsNoticesFromElsewhere() {
        val me = Me(
            email = "dex@x",
            waits = listOf(Me.Wait("r1", ref = "m1"), Me.Wait("r2", ref = "m2")),
            invites = listOf(Me.Invite("r3"), Me.Invite("r1")),
            requests = listOf(Me.FriendRequest("ana@x")),
        )
        assertEquals(3, RoomShell.notices(me, "r1"))
        assertEquals(0, RoomShell.notices(null, "r1"))
    }

    @Test fun waitsCountPerThreadAndElsewhere() {
        val me = Me(
            email = "dex@x",
            waits = listOf(
                Me.Wait("r1", ref = "m1", thread = "a"),
                Me.Wait("r1", ref = "m2", thread = null),
                Me.Wait("r2", ref = "m3"),
            ),
        )
        assertEquals(1, RoomShell.waits(me, "r1", "a"))
        assertEquals(1, RoomShell.waits(me, "r1", MAIN_THREAD))
        assertEquals(1, RoomShell.waitingElsewhere(me, "r1"))
        assertEquals("https://chat.decocms.com/b/r1?t=a", RoomShell.threadLink("https://chat.decocms.com/", "r1", "a"))
    }

    @Test fun personalInboxHidesPeopleButKeepsDocAndAgents() {
        val panes = RoomPanes.available(state, isDm = false, isSmartInbox = true)
        assertFalse(PeoplePane in panes)
        assertTrue(RoomPanes.byId("agents")!! in panes)
        assertTrue(RoomPanes.byId("doc")!! in panes)
        // "Seus agents" in the bar where other rooms have Pessoas, and only there.
        assertTrue(cx.deco.android.features.home.InboxAgentsPane in panes)
        assertFalse(cx.deco.android.features.home.InboxAgentsPane in RoomPanes.available(state, isDm = false))
    }

    @Test fun peopleIsNotInADmAndDocShowsTasks() {
        assertFalse(PeoplePane in RoomPanes.available(state, isDm = true))
        assertTrue(PeoplePane in RoomPanes.available(state, isDm = false))
        // dms.conversation: a DM has no Doc either.
        assertFalse(RoomPanes.byId("doc")!! in RoomPanes.available(state, isDm = true))
        assertTrue(RoomPanes.byId("doc")!! in RoomPanes.available(state, isDm = false))
        assertEquals("1/2", RoomPanes.byId("doc")!!.badge(state, "a"))
        assertNull(RoomPanes.byId("doc")!!.badge(state, MAIN_THREAD))
        // Ids are unique: test tags and openPane() rely on it.
        assertEquals(RoomPanes.all.size, RoomPanes.all.map { it.id }.toSet().size)
    }

    @Test fun threadCardFindsTheThreadMadeFromAMessage() {
        val s = state.copy(epics = listOf(Epic("a", "A", fromMsg = 7)), counts = mapOf("a" to 4))
        val card = ThreadCardInfo.of(s, 7)!!
        assertEquals("a", card.epic.id)
        assertEquals(4, card.replies)
        assertNull(ThreadCardInfo.of(s, 8))
    }

    @Test fun threadCardListsTheFilesOfTheThreadAndItsSubThreadsOnePerName() {
        val epics = listOf(
            Epic("a", "A", fromMsg = 7, files = listOf(ThreadFile("f0", "plano.md", "text/markdown", n = 3))),
            Epic("b", "B", parent = "a"),
            Epic("c", "C"),
        )
        val messages = listOf(
            Message(10, thread = "a", files = listOf(Message.File("f1", "foto.png", "image/png"))),
            Message(11, thread = "b", files = listOf(Message.File("f2", "foto.png", "image/png"), Message.File("f3", "log.txt", "text/plain"))),
            Message(12, thread = "c", files = listOf(Message.File("f4", "other.txt", "text/plain"))),
        )
        val s = state.copy(epics = epics, byId = messages.associateBy { it.id })
        val files = ThreadCardInfo.of(s, 7)!!.files
        // Newest first: foto.png's newest upload (f2, in the sub-thread) with both versions seen.
        assertEquals(listOf("foto.png", "log.txt", "plano.md"), files.map { it.name })
        assertEquals(ThreadFile("f2", "foto.png", "image/png", n = 2), files[0])
        assertEquals(3, files[2].n)
        assertTrue(files.none { it.name == "other.txt" })
    }

    @Test fun searchHighlightsTheWords() {
        val text = highlight("Login no Android funciona", "android login")
        assertEquals(2, text.spanStyles.size)
        assertEquals(0, highlight("abc", "a").spanStyles.size)
    }

    @Test fun theBarKeepsTheTitleReadableAndSendsTheRestToMore() {
        val plain = List(4) { false }
        // A room beside the rail (≈340 dp) without ←: two icons, the rest in ⋮.
        assertEquals(2, RoomShell.barIcons(340, back = false, badged = plain))
        // A full phone (412) with ←: three.
        assertEquals(3, RoomShell.barIcons(412, back = true, badged = plain))
        // A badge ("2/5") makes its button wider: one fewer fits.
        assertEquals(2, RoomShell.barIcons(412, back = true, badged = listOf(true, false, false, false)))
        // Wide: all of them, never more than there are.
        assertEquals(4, RoomShell.barIcons(800, back = true, badged = plain))
        // Very narrow: none, never negative.
        assertEquals(0, RoomShell.barIcons(200, back = true, badged = plain))
    }

    @Test fun suggestionsRideInTheState() {
        assertEquals(1, state.copy(suggestions = listOf(Suggestion("x"))).suggestions.size)
    }
}
