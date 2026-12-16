package cx.deco.android.features.home

import cx.deco.android.core.chat.InboxAgents
import cx.deco.android.core.chat.Me
import cx.deco.android.core.chat.RoomMachine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SmartInboxTest {
    private val day = 86_400_000L
    private val now = 1_800_000_000_000L
    private fun week(pct: Double, resetInMs: Long) = InboxAgents.Usage(sevenDay = InboxAgents.Usage.Window(pct, (now + resetInMs) / 1000.0))

    @Test fun theHomeOpensOnThreadsAndNeverOnTheInboxRoom() {
        assertEquals(PhoneTab.Threads, PhoneTab.home(null))
        assertEquals(PhoneTab.Threads, PhoneTab.home("inbox"))
        assertEquals(PhoneTab.Threads, PhoneTab.home("nonsense"))
        assertEquals(PhoneTab.Rooms, PhoneTab.home("rooms"))
    }

    @Test fun yourInboxRoomsThreadsAreNotInThreads() {
        val inbox = "si0123456789abcdef0123"
        val me = Me(
            email = "dex@x",
            waits = listOf(Me.Wait(bookId = inbox, ref = "a1", ts = 3.0), Me.Wait(bookId = "room1", ref = "m2", ts = 2.0)),
        )
        assertEquals(listOf("room1"), inboxItems(me, null).map { it.bookId })
    }

    @Test fun halfwayThroughTheWeekAtThirtyPercentLeavesFortyPercent() {
        val pace = UsagePace.of(week(30.0, day * 7 / 2), now)!!
        assertEquals(50, pace.expected)
        assertEquals(40, pace.left)
        assertNull(pace.outAtMs)
        assertEquals(UsagePace.Tone.Ok, pace.tone)
    }

    @Test fun aWeekThatRunsOutFirstIsTheOnlyTightOne() {
        val pace = UsagePace.of(week(80.0, day * 7 / 2), now)!!
        assertEquals(0, pace.left)
        assertEquals(UsagePace.Tone.Tight, pace.tone)
        // 80% in 3.5 days: 100% at 4.375 days into the week, 0.875 day from now.
        assertEquals(now + day * 7 / 8, pace.outAtMs)
    }

    @Test fun tooEarlyUnknownResetAndAResetWeekSayLittle() {
        assertEquals(UsagePace.Tone.Early, UsagePace.of(week(1.0, day * 7 - 3_600_000), now)!!.tone)
        val unknown = UsagePace.of(InboxAgents.Usage(sevenDay = InboxAgents.Usage.Window(20.0, 0.0)), now)!!
        assertNull(unknown.expected)
        assertEquals(UsagePace.Tone.Early, unknown.tone)
        assertNull(UsagePace.of(week(20.0, -1000), now))
        assertNull(UsagePace.of(InboxAgents.Usage(), now))
        assertNull(UsagePace.of(null, now))
    }

    @Test fun ligarOffersOnlyWhatIsNotInTheRoomByTheNextFreeName() {
        val data = InboxAgents(
            mine = listOf(InboxAgents.Agent(id = "a_1", name = "claude", kind = "claude", machine = "m1")),
            machines = listOf(
                RoomMachine("m1", "MacBook", "herdr-app", online = true, kinds = mapOf("claude" to "2", "codex" to "1")),
                RoomMachine("m2", "Mac mini", "herdr", online = true, kinds = null),
                RoomMachine("m3", "Off", "herdr", online = false, kinds = mapOf("claude" to "2")),
                RoomMachine("sb_1", "Cloud", "sandbox", online = true, kinds = mapOf("claude" to "2")),
            ),
        )
        assertEquals(listOf("m1:codex", "m2:claude"), SmartInbox.ligar(data).map { it.id })
        assertEquals(listOf("codex", "claude-2"), SmartInbox.ligar(data).map { it.name })
    }

    @Test fun oneUsageLinePerAccount() {
        val data = InboxAgents(
            mine = listOf(
                InboxAgents.Agent(id = "a_1", name = "claude", kind = "claude", machine = "m1", usage = week(30.0, day * 3)),
                InboxAgents.Agent(id = "a_2", name = "claude-2", kind = "claude", machine = "m1"),
                InboxAgents.Agent(id = "a_3", name = "codex", kind = "codex", machine = "m1"),
            ),
        )
        val lines = SmartInbox.usageLines(data, now)
        assertEquals(listOf("claude", "codex"), lines.map { it.name })
        assertNull(lines[1].pace)
    }
}
