package cx.deco.android.core.chat

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * What the triage's focus mode shows of a row beyond the brief (decocms/chat `shared/triagePeek.ts`, #1643):
 * `POST /api/smart-inbox/triage` gives, for every row in one request, the thread doc's **Agora:** paragraph, the pull
 * requests the thread names and its files. Only threads of rooms you are in; at most [MAX] rows a request.
 */
@Serializable
data class TriagePeek(
    @SerialName("book_id") val bookId: String,
    val thread: String,
    /** The thread doc's **Agora:** (**Now:**) paragraph, as markdown text; null: the doc has none. */
    val summary: String? = null,
    @SerialName("summary_ts") val summaryTs: Double? = null,
    @SerialName("last_ts") val lastTs: Double = 0.0,
    /** The summary is older than the thread's last line by 6 h or more. */
    val stale: Boolean = false,
    val prs: List<Pr> = emptyList(),
    val files: List<File> = emptyList(),
) {
    /** The brief's key of the row (`book/thread`). */
    val key: String get() = "$bookId/$thread"

    @Serializable
    data class Pr(val url: String, val repo: String, val n: Int)

    @Serializable
    data class File(val id: String, val name: String, val type: String = "") {
        val image: Boolean get() = type.startsWith("image/")
    }

    companion object {
        const val MAX = 20
    }
}

@Serializable
data class TriagePeekResult(val items: List<TriagePeek> = emptyList())

/** `POST /api/smart-inbox/brief` (decocms/chat#1763 `BriefRefreshResult`): posted | updated | same | skip. */
@Serializable
data class BriefRefreshResult(val brief: String = "same")

/**
 * One row's thread for the triage's preview (`POST /api/smart-inbox/triage/thread`, decocms/chat #1648): its newest
 * messages as the room sends them, oldest first (at least the last 30, all of the last 2 days when there are more, up
 * to 80), the names of the people who wrote them, you, and [more]: the thread has older messages than these.
 */
@Serializable
data class TriageThread(
    val messages: List<Message> = emptyList(),
    val names: Map<String, String> = emptyMap(),
    val me: String = "",
    val more: Boolean = false,
)
