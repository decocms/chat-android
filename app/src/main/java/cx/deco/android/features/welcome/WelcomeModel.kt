package cx.deco.android.features.welcome

import cx.deco.android.core.chat.AgentsRoom
import cx.deco.android.core.chat.Book
import cx.deco.android.core.chat.Grant
import cx.deco.android.core.chat.isSmartInboxId
import kotlinx.serialization.Serializable

/**
 * onboarding.welcome-chat (decocms/chat web/features/welcome/model.ts): after the sign-in, a guide in the chat (@chat)
 * asks which AI you use (Claude, ChatGPT, or "Conectar depois"), gives a prompt for it, waits for your agent, then shows your rooms,
 * the company's, how the chat works, and makes or picks a room. The guide is a script, not a model: its lines follow
 * from what you did ([Progress]) and from what the server says now ([Live]). Pure: the screen reads these rules.
 */
object WelcomeModel {
    /** The agents the guide offers: the two the runner opens today. */
    val AGENTS = listOf("claude", "codex")
    val AGENT_NAME = mapOf("claude" to "Claude Code", "codex" to "Codex")
    /** What the guide asks is the AI you use, not the tool: Claude opens Claude Code, ChatGPT opens Codex. */
    val AI_NAME = mapOf("claude" to "Claude", "codex" to "ChatGPT")

    /** What you did in the conversation, kept on this device per person. */
    @Serializable
    data class Progress(
        val pick: String? = null,
        /** When you picked: an agent that connects after it is yours. */
        val pickedAt: Long = 0,
        val skipped: Boolean = false,
        val created: RoomRef? = null,
        /** The room the welcome ended in: the one you made or the one of yours you picked. */
        val landed: RoomRef? = null,
        /** The first run is over (you landed in a room). */
        val finished: Boolean = false,
    )

    @Serializable
    data class RoomRef(val id: String, val title: String)

    fun progressKey(email: String) = "vb:welcome:$email"

    /** What the server says now: a computer of yours whose app can open the picked agent, and whether one is online. */
    data class Live(
        /** A computer with the runner online that has the picked agent installed: one tap ("Conectar"). */
        val machine: Machine? = null,
        /** Your agent's @name when it is online, else null. */
        val online: String? = null,
        /** Waited long for the agent after the pick. */
        val late: Boolean = false,
        /** You approved your agent (a new grant) and it has not called deco.chat yet. */
        val connecting: Boolean = false,
    ) {
        data class Machine(val id: String, val name: String)
    }

    val NO_LIVE = Live()

    /** How long the guide waits for the agent before it offers help. */
    const val LATE_MS = 60_000L

    /** The live state from the Inbox room's agents and your connected agents (GET /api/agents). */
    fun liveOf(pick: String?, pickedAt: Long, agents: AgentsRoom?, grants: List<Grant>, now: Long): Live {
        if (pick == null) return NO_LIVE
        val mine = agents?.mine.orEmpty().firstOrNull { it.kind == pick && it.online }
        // A new grant is your agent past the consent page; it is in once it has called deco.chat (used_at).
        val fresh = grants.filter { it.connectedAt >= pickedAt }
        val used = fresh.any { it.usedAt != null }
        val online = mine?.name ?: if (used) pick else null
        val found = agents?.machines.orEmpty().firstOrNull { it.online && !it.isSandbox && !it.kinds?.get(pick).isNullOrEmpty() }
        return Live(
            machine = found?.let { Live.Machine(it.id, it.name) },
            online = online,
            late = online == null && now - pickedAt > LATE_MS,
            connecting = online == null && fresh.isNotEmpty(),
        )
    }

    /** One line of the conversation. */
    sealed interface Line {
        data class Guide(val key: String) : Line
        data class You(val text: String) : Line
        data object Connect : Line
        data object Prompt : Line
        data object Machine : Line
        data object Rooms : Line
        data object Org : Line
        data object How : Line
        data object Create : Line
    }

    /** How many rooms you are in (its cards) and how many are open to your company (null while it reads them). */
    data class Facts(val rooms: Int, val org: Int?)

    /** The conversation so far: the guide's script, from what you did and what the server says. */
    fun script(progress: Progress, live: Live, skipLabel: String, facts: Facts = Facts(1, 1)): List<Line> {
        val lines = mutableListOf<Line>(Line.Guide("hi"), Line.Guide("what"), Line.Guide("ask"), Line.Connect)
        if (progress.pick != null) {
            lines += Line.You(AI_NAME[progress.pick] ?: progress.pick)
            if (live.machine != null && live.online == null) lines += Line.Machine
            else lines += listOf(Line.Guide("webCopy"), Line.Prompt)
            if (live.online != null) lines += listOf(Line.Guide("agentIn"), Line.Guide("showChat"))
            // "Conectar depois" while waiting for the agent (Pamela, deco.chat thread 84a670d1): the AI you picked stays
            // picked, and the guide goes on as on a skip.
            else if (progress.skipped) lines += listOf(Line.You(skipLabel), Line.Guide("skipped"))
        } else if (progress.skipped) {
            lines += listOf(Line.You(skipLabel), Line.Guide("skipped"))
        }
        if (live.online == null && !progress.skipped) return lines
        if (facts.rooms > 0) lines += listOf(Line.Guide("roomsIn"), Line.Rooms)
        // The company's rooms are still being read: the guide waits for them before it goes on.
        if (facts.org == null) return lines
        if (facts.org > 0) lines += listOf(Line.Guide("roomsOpen"), Line.Org)
        lines += listOf(Line.Guide("how"), Line.How)
        lines += listOf(Line.Guide(if (facts.rooms > 0) "createOrPick" else "createAsk"), Line.Create)
        progress.landed?.let { lines += listOf(Line.You(it.title), Line.Guide("landing")) }
        return lines
    }

    /** Your rooms for the guide's cards: not DMs, groups or the Inbox, newest first, at most four. */
    fun roomCards(books: List<Book>): List<Book> =
        books.filter { !it.dm && !it.group && !isSmartInboxId(it.id) }
            .sortedByDescending { it.updatedAt }
            .take(4)

    const val READ_BASE_MS = 600L
    const val READ_WORD_MS = 25L
    const val READ_MAX_MS = 1600L
    /** One more second before a new part of the conversation. */
    const val SECTION_MS = 1000L
    val SECTION_KEYS = setOf("roomsIn", "roomsOpen", "how", "createAsk", "createOrPick")

    /** The guide's pause before its next line, as if you read the one before; your lines and cards follow at once. */
    fun lineDelay(line: Line, before: String = "", reduced: Boolean = false): Long {
        if (reduced) return 0
        if (line is Line.You) return 150
        if (line !is Line.Guide) return 250
        val words = before.trim().let { if (it.isEmpty()) 0 else it.split(Regex("\\s+")).size }
        val read = minOf(READ_BASE_MS + READ_WORD_MS * words, READ_MAX_MS)
        return if (line.key in SECTION_KEYS) read + SECTION_MS else read
    }

    /** The room name the guide suggests: the part before "com"/"with", its first letter up, at most 48 characters. */
    fun suggestTitle(text: String): String {
        val what = text.split(Regex("[,;]|\\s(?:com|with)\\s", RegexOption.IGNORE_CASE)).firstOrNull()
            ?.replace(Regex("\\s+"), " ")?.trim().orEmpty()
        if (what.isEmpty()) return ""
        val title = what.substring(0, 1).uppercase() + what.substring(1)
        return if (title.length > 48) title.substring(0, 47).trimEnd() + "…" else title
    }

    /** With the company's open rooms past this many, the list has a search. */
    const val ORG_SEARCH_AT = 6

    fun <T> filterRooms(rooms: List<T>, query: String, title: (T) -> String): List<T> {
        val q = query.trim().lowercase()
        return if (q.isEmpty()) rooms else rooms.filter { title(it).lowercase().contains(q) }
    }

    /** The waiting card's status line (web `waitingStep`, the "mix"). */
    fun waitingStep(copied: Boolean, live: Live): String = when {
        live.online != null -> "online"
        live.connecting -> "connecting"
        copied -> "paste"
        else -> "copy"
    }
}
