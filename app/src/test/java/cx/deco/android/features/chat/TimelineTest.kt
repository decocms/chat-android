package cx.deco.android.features.chat

import cx.deco.android.core.chat.Ack
import cx.deco.android.core.chat.Message
import cx.deco.android.core.chat.Receipt
import cx.deco.android.core.chat.RoomEvent
import cx.deco.android.core.chat.RoomSnapshot
import cx.deco.android.core.chat.RoomState
import cx.deco.android.core.chat.MAIN_THREAD
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.ZoneOffset

class TimelineTest {
    private val day = 1_764_590_400_000.0 // 2025-12-01T12:00Z
    private val min = 60_000.0
    private fun m(id: Long, author: String = "ana@x", ts: Double = day + id * min, text: String = "m$id", tag: String? = null, kind: String? = null, replyTo: Long? = null) =
        Message(id = id, author = author, ts = ts, text = text, tag = tag, kind = kind, replyTo = replyTo)

    private fun lines(items: List<TimelineItem>) = items.filterIsInstance<TimelineItem.Line>()

    @Test fun groupsTheSameAuthorWithinFiveMinutes() {
        val items = Timeline.build(listOf(m(1), m(2), m(3, author = "dex@x"), m(4, author = "dex@x", ts = day + 20 * min), m(5, author = "dex@x", ts = day + 21 * min, replyTo = 1)), "dex@x", ZoneOffset.UTC)
        assertEquals(listOf(false, true, false, false, false), lines(items).map { it.grouped })
    }

    @Test fun aNewDayGetsASeparatorAndBreaksTheGroup() {
        val items = Timeline.build(listOf(m(1), m(2, ts = day + 24 * 60 * min)), null, ZoneOffset.UTC)
        assertEquals(listOf("day", "line", "day", "line"), items.map { if (it is TimelineItem.Day) "day" else "line" })
        assertEquals(false, lines(items)[1].grouped)
    }

    @Test fun agentAndPersonDoNotGroup() {
        val items = Timeline.build(listOf(m(1), m(2, kind = "agent")), null, ZoneOffset.UTC)
        assertEquals(listOf(false, false), lines(items).map { it.grouped })
    }

    @Test fun reminderRunsFoldAndVibeRoutineHides() {
        val items = Timeline.build(
            listOf(
                m(1, tag = "reminder", text = "Status\nx"), m(2, tag = "reminder", text = "Status\ny"), m(3, tag = "reminder", text = "Outro"),
                m(4, author = "ai", tag = "notice"), m(5, author = "ai", text = "↩ Reabri a thread"), m(6, tag = "fire"), m(7, author = "dex@x", tag = "fire"),
            ),
            "dex@x", ZoneOffset.UTC,
        )
        assertEquals(listOf(1L to 2, 3L to 1, 7L to 1), lines(items).map { it.message.id to it.runs })
    }

    @Test fun callLines() {
        assertEquals(Timeline.Call.Started, Timeline.call("📞 Gui iniciou uma call."))
        assertEquals(Timeline.Call.Missed, Timeline.call("📞 Call não atendida"))
        assertEquals(Timeline.Call.Lasted("12 min"), Timeline.call("📞 Call de 12 min."))
    }

    @Test fun footersSayWhoIsDoingWhoDidAndWhoRead() {
        val now = 10_000_000L
        val state = RoomState().apply(
            RoomEvent.State(
                RoomSnapshot(
                    me = "dex@x", members = listOf("dex@x", "ana@x", "rui@x"), names = mapOf("dex@x" to "Dex"),
                    messages = listOf(m(10, author = "dex@x")),
                    acks = listOf(
                        Ack(10, "dex@x", "Claude", "doing", now - 1_000.0, name = "claude-2"),
                        Ack(10, "dex@x", "Claude", "done", now - 500.0, name = "claude-3"),
                        Ack(10, "ana@x", "Claude", "doing", now - 30 * min, name = "claude"),
                    ),
                    receipts = listOf(Receipt("ana@x", read = 10, person = true), Receipt("rui@x", read = 9, person = true)),
                ),
            ),
            MAIN_THREAD,
        )
        val message = state.message(10)!!
        val of = { a: String, p: String -> "$a de $p" }
        assertEquals(
            listOf(Footers.Line.Stopped("claude"), Footers.Line.Doing("claude-2 de Dex", now - 1_000.0), Footers.Line.Done("claude-3 de Dex")),
            Footers.lines(state, message, now, of),
        )
        assertEquals(listOf("claude-2 de Dex"), Footers.workers(state, MAIN_THREAD, now, of))
        assertEquals(listOf("ana") to 2, Footers.seen(state, message))
        assertNull(Footers.seen(state, m(11)))
    }
}
