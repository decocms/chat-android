package cx.deco.android.core.chat

import cx.deco.android.features.chat.Timeline
import cx.deco.android.features.chat.TimelineItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneOffset

/** inbox.chat-room and inbox.agent-off-composer (decocms/chat #1379): the web's chatMark, continues and smartComposer. */
class InboxChatTest {
    private val inbox = "si0123456789abcdef0123"
    private val room = "0123456789ab"

    private fun ai(id: Long, clientId: String? = null, tag: String? = null, ts: Double = 1_000.0 * id) =
        Message(id = id, author = "ai", ts = ts, text = "linha $id", clientId = clientId, tag = tag)

    @Test
    fun aNoticeIsAnOfficialNoticeAndChatsOtherLinesAreOnlyYours() {
        assertEquals(InboxChat.Mark.Notice, InboxChat.mark(inbox, ai(1, clientId = "chat-notice-k-retro")))
        assertEquals(InboxChat.Mark.Private, InboxChat.mark(inbox, ai(2)))
        assertEquals(InboxChat.Mark.Private, InboxChat.mark(inbox, ai(3, clientId = "abc")))
    }

    @Test
    fun noMarkOutsideTheInboxOnPeopleOrOnACallNote() {
        assertNull(InboxChat.mark(room, ai(1, clientId = "chat-notice-1")))
        assertNull(InboxChat.mark(inbox, Message(id = 2, author = "ana@x.com", clientId = "chat-notice-2")))
        assertNull(InboxChat.mark(inbox, ai(3, tag = "recorder")))
        assertFalse(InboxChat.isNotice(Message(id = 4, author = "ana@x.com", clientId = "chat-notice-4")))
    }

    @Test
    fun aNoticeAndTheSummaryAreNeverGroupedUnderOneHeader() {
        val lines = Timeline.build(listOf(ai(1, clientId = "chat-notice-1"), ai(2), ai(3)), me = "me@x.com", zone = ZoneOffset.UTC)
            .filterIsInstance<TimelineItem.Line>()
        assertEquals(listOf(false, false, true), lines.map { it.grouped })
    }

    private fun agent(name: String, on: Boolean, listening: Boolean = false) =
        InboxAgents.Agent(id = name, name = name, on = on, listening = listening)

    @Test
    fun theComposerFollowsYourAgentsOn() {
        assertEquals(InboxChat.Composer.Unknown, InboxChat.composer(null))
        assertEquals(InboxChat.Composer.Off, InboxChat.composer(InboxAgents()))
        assertEquals(InboxChat.Composer.Off, InboxChat.composer(InboxAgents(mine = listOf(agent("claude", on = false)))))
        assertEquals(InboxChat.Composer.On("claude"), InboxChat.composer(InboxAgents(mine = listOf(agent("claude", on = true), agent("codex", on = true)))))
        // One that listens comes first.
        val on = InboxChat.composer(InboxAgents(mine = listOf(agent("claude", on = true), agent("codex", on = true, listening = true))))
        assertTrue(on == InboxChat.Composer.On("codex"))
    }
}
