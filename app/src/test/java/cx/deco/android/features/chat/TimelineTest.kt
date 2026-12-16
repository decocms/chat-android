package cx.deco.android.features.chat

import cx.deco.android.core.chat.Ack
import cx.deco.android.core.chat.Epic
import cx.deco.android.core.chat.Message
import cx.deco.android.core.chat.Receipt
import cx.deco.android.core.chat.RoomEvent
import cx.deco.android.core.chat.RoomSnapshot
import cx.deco.android.core.chat.RoomState
import cx.deco.android.core.chat.MAIN_THREAD
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.ZoneOffset

class TimelineTest {
    @Test
    fun answersArePersonalAndConfinedToTheirThread() {
        val reader = "ana@x"
        val ask = Message(id = 1, author = "bia@x", text = "@ana pode ver?")
        val rows = listOf(
            ask, Message(id = 2, author = reader), ask.copy(id = 3),
            ask.copy(id = 4, reactions = mapOf("ok" to listOf(reader))),
            ask.copy(id = 5, reactions = mapOf("ok" to listOf("$reader#agent"))),
            ask.copy(id = 6, author = reader, kind = "agent"),
            ask.copy(id = 7, author = reader, thread = "elsewhere"),
            ask.copy(id = 10, text = "[@ana](https://chat.decocms.com/u/abc)"),
            ask.copy(id = 8, deleted = true), ask.copy(id = 9, text = "`@ana`"),
            Message(id = 11, author = reader, deleted = true),
            Message(id = 0, author = reader),
        )
        val waits = listOf("m3", "m4").map { cx.deco.android.core.chat.Me.Wait(bookId = "r", ref = it) } +
            cx.deco.android.core.chat.Me.Wait(bookId = "other", ref = "m5")
        fun marks(sending: String?) = unansweredRows(rows, reader, MAIN_THREAD, "r", waits, RichContext(me = setOf("ana")), sending)
        assertEquals(mapOf(3L to RowAttention.Wait, 5L to RowAttention.Mention, 10L to RowAttention.Mention), marks(null))
        assertEquals(marks(null), marks("elsewhere"))
        assertEquals(emptyMap<Long, RowAttention>(), marks(MAIN_THREAD))
    }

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

    @Test fun timesOutOfOrderAcrossMidnightKeepEveryKeyUnique() {
        // The Als room (Crashlytics, 0.1.212): in id order the times went 18/11 · 19/11 · 18/11 · 19/11, so
        // "day-2026-11-19" came twice and LazyColumn threw "Key ... was already used" when the room opened.
        val night = 1_763_510_400_000.0 // 2025-11-19T00:00Z
        val items = Timeline.build(
            listOf(m(1, ts = night - 5 * min), m(2, ts = night + 5 * min), m(3, ts = night - 2 * min), m(4, ts = night + 9 * min)),
            null,
            ZoneOffset.UTC,
        )
        val keys = items.map { it.key }
        assertEquals(keys.size, keys.toSet().size)
        // Each run of a date still gets its separator, and never two in a row.
        assertEquals(listOf("day", "line", "day", "line", "day", "line", "day", "line"), items.map { if (it is TimelineItem.Day) "day" else "line" })
        assertEquals(2, items.filterIsInstance<TimelineItem.Day>().count { it.date.toString() == "2025-11-19" })
    }

    @Test fun aPollOrAnotherKindStartsItsOwnGroup() {
        // room-shell.phone-layout: same author, same kind, < 5 min, not a reply nor a poll.
        val poll = Message(id = 2, author = "ana@x", ts = day + 2 * min, text = "?", poll = "p1")
        val items = Timeline.build(listOf(m(1), poll, m(3), m(4, kind = "transcript"), m(5, kind = "transcript")), null, ZoneOffset.UTC)
        assertEquals(listOf(false, false, false, false, true), lines(items).map { it.grouped })
    }

    @Test fun seenFacesHangUnderAMessageOnlyWithoutReactions() {
        val footer = Footers.Footer(emptyList(), listOf(Footers.Reader(Receipt("gui@x", read = 1, delivered = 1, person = true), read = true)), emptyList())
        assertEquals(true, hangsFaces(m(1), footer))
        assertEquals(false, hangsFaces(m(1).copy(reactions = mapOf("👍" to listOf("gui@x"))), footer))
        assertEquals(false, hangsFaces(m(1), null))
        assertEquals(false, hangsFaces(m(1), Footers.Footer(emptyList(), emptyList(), emptyList())))
    }

    @Test fun whatAMessageHangsInTheGapUnderIt() {
        // Seen faces alone fill the 24 under a message; reaction chips keep 12 of it for the finger (48 tall, 24 drawn).
        val footer = Footers.Footer(emptyList(), listOf(Footers.Reader(Receipt("gui@x", read = 1, delivered = 1, person = true), read = true)), emptyList())
        val reacted = m(1).copy(reactions = mapOf("👍" to listOf("gui@x")))
        assertEquals(24.dp, hangBelow(m(1), footer))
        assertEquals(12.dp, hangBelow(reacted, footer))
        assertEquals(12.dp, hangBelow(reacted, null))
        assertEquals(0.dp, hangBelow(m(1), null))
        assertEquals(0.dp, hangBelow(m(1, tag = "call").copy(reactions = reacted.reactions), null))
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

    private fun room(messages: List<Message>, acks: List<Ack> = emptyList(), receipts: List<Receipt> = emptyList(), epics: List<Epic> = emptyList()) =
        RoomState().apply(
            RoomEvent.State(
                RoomSnapshot(
                    me = "dex@x", members = listOf("dex@x", "ana@x", "rui@x"), names = mapOf("dex@x" to "Dex"),
                    messages = messages, acks = acks, receipts = receipts, epics = epics,
                ),
            ),
            MAIN_THREAD,
        )

    @Test fun acksAreLinesWhileOnItAndFacesOnceDone() {
        val now = 10_000_000L
        val state = room(
            listOf(m(10, author = "dex@x")),
            acks = listOf(
                Ack(10, "dex@x", "Claude", "doing", now - 1_000.0, name = "claude-2"),
                Ack(10, "dex@x", "Claude", "done", now - 500.0, name = "claude-3"),
                Ack(10, "ana@x", "Claude", "doing", now - 30 * min, name = "claude"),
                Ack(10, "rui@x", "Claude", "blocked", now - 100.0, note = "aprovar", name = "claude-9"),
                Ack(10, "rui@x", "Claude", "doing", now - 200.0, name = "claude-8"),
                Ack(10, "rui@x", "Claude", "dismissed", now - 100.0, name = "claude-8"),
            ),
        )
        val footer = Footers.of(state, MAIN_THREAD, now).getValue(10)
        assertEquals(listOf("claude-2" to Footers.Kind.Doing, "claude-9" to Footers.Kind.Blocked), footer.statuses.map { it.ack.name to it.kind })
        assertEquals(listOf("claude" to Footers.Kind.Idle, "claude-3" to Footers.Kind.Done), footer.passed.map { it.ack.name to it.kind })
        assertEquals(listOf("claude-2 de Dex"), Footers.workers(state, MAIN_THREAD, now) { a, p -> "$a de $p" })
    }

    @Test fun aStaleAckOnAThreadThatWaitsOnSomeoneIsWaiting() {
        val now = 10_000_000L
        val epic = Epic("t1", fromMsg = 10, tasks = listOf(Epic.Task("a", owner = "ana@x"), Epic.Task("b", owner = "rui@x", done = true)))
        val state = room(listOf(m(10)), acks = listOf(Ack(10, "dex@x", "Claude", "doing", now - 30 * min, name = "claude")), epics = listOf(epic))
        val status = Footers.of(state, MAIN_THREAD, now).getValue(10).statuses.single()
        assertEquals(Footers.Kind.Waiting, status.kind)
        assertEquals(listOf("ana@x"), status.owners)
    }

    @Test fun aReadersFaceSitsOnTheLastMessageOfSomeoneElseTheySaw() {
        val state = room(
            listOf(m(1, author = "ana@x", ts = day), m(2, author = "dex@x", ts = day + 10 * min), m(3, author = "rui@x", ts = day + 20 * min)),
            receipts = listOf(
                Receipt("ana@x", read = 3, delivered = 3, person = true), // read all, but never on her own: m3
                Receipt("rui@x", read = 2, delivered = 3, person = true), // his own m3 is skipped: on m2, read
                Receipt("dex@x", read = 3, delivered = 3, person = true), // me: never shown
                Receipt("ana@x", who = "Claude", read = 1, delivered = 2, name = "claude-2"), // delivered up to m2
            ),
        )
        val footers = Footers.of(state, MAIN_THREAD, 0)
        assertEquals(listOf("ana@x" to true), footers.getValue(3).readers.map { it.receipt.email to it.read })
        assertEquals(listOf(Triple("rui@x", true, true), Triple("ana@x", false, false)), footers.getValue(2).readers.map { Triple(it.receipt.email, it.read, it.receipt.person == true) })
        assertNull(footers[1])
        assertEquals(1, footers.getValue(2).readCount)
    }

    @Test fun aRunOfOnePersonsMessagesHasOneSeenOnItsLast() {
        val state = room(
            listOf(m(1, author = "dex@x"), m(2, author = "dex@x"), m(3, author = "dex@x", replyTo = 1)),
            receipts = listOf(Receipt("ana@x", read = 1, delivered = 1, person = true), Receipt("rui@x", read = 2, delivered = 2, person = true)),
        )
        val footers = Footers.of(state, MAIN_THREAD, 0)
        assertNull(footers[1])
        // Ana's read point stops at m1 but the run ends at m2: she is there, not read; Rui read it.
        assertEquals(listOf("rui@x" to true, "ana@x" to false), footers.getValue(2).readers.map { it.receipt.email to it.read })
        assertNull(footers[3]) // a reply starts its own run
    }

    @Test fun facesAreReadersThenAgentsThatPassedOnce() {
        val now = 10_000_000L
        val state = room(
            listOf(m(10)),
            acks = listOf(Ack(10, "dex@x", "Claude", "done", now - 500.0, name = "claude-3"), Ack(10, "rui@x", "Claude", "done", now - 400.0, name = "claude")),
            receipts = listOf(Receipt("rui@x", who = "Claude", read = 10, delivered = 10, name = "claude"), Receipt("dex@x", read = 10, delivered = 10, person = true)),
        )
        // Rui's claude both read and finished: the ack wins (seen), so it is one face, as "terminou".
        val faces = Footers.faces(Footers.of(state, MAIN_THREAD, now).getValue(10))
        assertEquals(listOf("claude-3", "claude"), faces.map { (it as Footers.Face.Agent).name })
    }
}
