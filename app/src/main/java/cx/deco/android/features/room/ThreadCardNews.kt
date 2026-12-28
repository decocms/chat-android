package cx.deco.android.features.room

import cx.deco.android.core.chat.Epic
import cx.deco.android.core.chat.Message
import cx.deco.android.core.chat.RoomState
import cx.deco.android.features.chat.NewMessages
import cx.deco.android.features.chat.RichContext
import cx.deco.android.features.chat.mentionsText

/**
 * room-sidebar.thread-card-news (decocms/chat#1615, chat-ux `areas/room-sidebar/thread-card-news.md`): the "N novas"
 * pill at the end of a thread card's title line. Pure, JVM-tested.
 *
 * - [follows]: web room-sidebar/inbox.ts `followsThread`, the room's For-you rule without its waits.
 * - [count]: web chat-viewport `unreadIn`, the N of the "N mensagens não lidas" line if the thread opened now
 *   (the same read point and the same "not yours" rule as [NewMessages]), so the pill and the line always agree.
 */
object ThreadCardNews {
    /**
     * You follow [epic]: it is not done and you did not dismiss it ("Não tenho interesse"), and you made it, you wrote
     * there, your agent wrote there, or you were @mentioned there (its first line, the message it came from, too).
     */
    fun follows(state: RoomState, epic: Epic, context: RichContext): Boolean {
        if (epic.isDone || epic.id in state.dismissedThreads) return false
        val me = state.me?.takeIf { it.isNotEmpty() } ?: return false
        if (epic.owner == me) return true
        val origin = epic.fromMsg?.let { state.byId[it] }?.takeIf { it.thread != epic.id }
        val lines = state.byId.values.asSequence().filter { it.thread == epic.id } + listOfNotNull(origin)
        // web threadReason: a line of yours as a person ("wrote") or your agent's ("agentWrote": an agent's line carries
        // its owner as author), else one that mentions you. Your own agent mentioning you is still yours.
        return lines.any { !it.deleted && (it.author == me || mentions(it, me, context)) }
    }

    /** The line mentions you: the people its refs name (as the server resolved them), or its text (web `mentionedIn`). */
    private fun mentions(line: Message, me: String, context: RichContext): Boolean =
        line.refs?.people?.any { it.email == me } == true || mentionsText(line.text, context)

    /**
     * How many messages of [thread] the "N mensagens não lidas" line would count if it opened now: after the read point
     * ([NewMessages.readPoint] of the room's read point as this session opened, [roomPoint], and what you saw of the
     * thread since, [seen]) and not yours. 0 while the room does not say the thread has news for you
     * (`RoomState.unreadThreads`, web `Room.unread`) or the read point is unknown: then the line does not show either.
     */
    fun count(state: RoomState, thread: String, roomPoint: Long?, seen: Long?): Int {
        if (thread !in state.unreadThreads) return 0
        val point = NewMessages.readPoint(roomPoint, seen) ?: return 0
        val messages = state.messages(thread)
        val first = NewMessages.firstUnread(messages, point, state.me) ?: return 0
        return NewMessages.unreadCount(messages, first, state.me) ?: 0
    }

    /** What the card shows: [count] on a thread you [follows], else 0 (no pill). */
    fun of(state: RoomState, epic: Epic, context: RichContext, roomPoint: Long?, seen: Long?): Int {
        val n = count(state, epic.id, roomPoint, seen)
        return if (n > 0 && follows(state, epic, context)) n else 0
    }
}
