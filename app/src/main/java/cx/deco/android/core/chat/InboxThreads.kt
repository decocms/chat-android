package cx.deco.android.core.chat

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * A thread that is for you across your rooms (`GET /api/inbox/threads`, decocms/chat shared/schemas.ts `InboxThread`):
 * the phone home's Threads tab draws one row each. iOS: `InboxThread` in `App/Core/Chat/ChatAPI.swift`.
 */
@Serializable
data class InboxThread(
    @SerialName("book_id") val bookId: String,
    val room: String = "",
    val thread: String,
    val title: String = "",
    /** Why it is for you: need, mentioned, wrote, agent (the server only adds reasons). */
    val why: List<String> = emptyList(),
    /** Who opened it (its avatar): the thread's owner, else its first line's author. */
    val creator: String? = null,
    @SerialName("creator_agent") val creatorAgent: Agent? = null,
    /** The newest public line. */
    val last: Last? = null,
    /** The last interaction, ms since the epoch. */
    val ts: Double = 0.0,
    val done: Boolean = false,
    /** todo | doing | review | done (shared/epicStatus.ts). */
    val status: String? = null,
    /**
     * The revision of your follow of the thread (src/forYou.ts `follow_revision`): "Não tenho interesse" and a mention
     * that brings the thread back each bump it. Null: never dismissed.
     */
    @SerialName("follow_revision") val followRevision: Long? = null,
    /**
     * Your read point in the thread (decocms/chat#1535, src/forYou.ts): new since you read it when [last]'s id is past
     * it ([ThreadBold]). Null: not known yet (a row from before it), drawn as read.
     */
    @SerialName("read_id") val readId: Long? = null,
) {
    @Serializable
    data class Agent(val via: String? = null)

    /** `kind` "agent": an agent wrote it; then `name` is the agent's and `author` its person's. */
    @Serializable
    data class Last(
        val id: Long = 0,
        val author: String = "",
        @SerialName("author_name") val authorName: String? = null,
        val kind: String? = null,
        val name: String? = null,
        val via: String? = null,
        val text: String = "",
    )

    /**
     * Your read point as [ThreadBold] reads it (web shared/state/facts.ts `readId`): a row without one and your own
     * last line (not your agent's) count as read.
     */
    fun readPoint(account: String?): Long {
        val lastId = last?.id ?: 0L
        return if (readId == null || (last?.author == account && last?.kind == null)) lastId else readId
    }

    /** `${book_id}/${thread}`: one row per thread (web threadInbox.ts `threadKey`). */
    val key: String get() = "$bookId/$thread"
}

/**
 * A page of [InboxThread]s; [next] is the cursor of the following page, null at the end. [scopeComplete]: with `room=`,
 * the server has projected every thread you follow there (shared/schemas.ts `InboxThreadsResult.scope_complete`).
 */
@Serializable
data class InboxThreadsPage(
    val threads: List<InboxThread> = emptyList(),
    val next: String? = null,
    @SerialName("scope_complete") val scopeComplete: Boolean? = null,
)
