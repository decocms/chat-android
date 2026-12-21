package cx.deco.android.core.chat

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Deferred
import kotlinx.serialization.Serializable

/** A post on X's media (shared/schemas.ts TweetMedia): on X's media hosts (pbs.twimg.com, video.twimg.com) only. */
@Serializable
data class TweetMedia(
    /** photo, video or gif. */
    val kind: String,
    /** The image, or the mp4 of a video or a GIF. */
    val url: String,
    /** The still frame of a video or a GIF. */
    val poster: String? = null,
    val width: Double = 0.0,
    val height: Double = 0.0,
)

/** A post on X, read from X's public embed data (GET /api/tweets/:id, shared/schemas.ts TweetResult). */
@Serializable
data class TweetResult(
    val id: String,
    val url: String,
    val text: String = "",
    val ts: Double = 0.0,
    val author: Author,
    val media: List<TweetMedia> = emptyList(),
) {
    @Serializable
    data class Author(val name: String, val handle: String, val avatar: String = "")
}

/**
 * rich-text.tweet-cards (web link-preview/tweets.ts): the posts on X a message links to, and one request for each id.
 */
object Tweets {
    private val STATUS =
        Regex("""https?://(?:www\.|mobile\.)?(?:x|twitter)\.com/(?:[A-Za-z0-9_]{1,15}|i(?:/web)?)/status(?:es)?/(\d{1,20})""")

    /** At most this many cards under one message. */
    const val MAX = 2

    /** The ids of the posts on X that the text links to, in order, without repeats. */
    fun ids(text: String, max: Int = MAX): List<String> {
        val ids = mutableListOf<String>()
        for (match in STATUS.findAll(text)) {
            val id = match.groupValues[1]
            if (id !in ids) ids += id
            if (ids.size >= max) break
        }
        return ids
    }

    /**
     * One request for each id (web createTweetLoader). [load] answers null for a post X does not show (kept: no card)
     * and throws for a failure that can pass (rate limit, network): that one is not kept, so the next view asks again.
     */
    class Loader(private val load: suspend (String) -> TweetResult?) {
        private val cache = HashMap<String, Deferred<TweetResult?>>()

        suspend fun get(id: String): TweetResult? {
            val known = synchronized(cache) { cache[id] }
            if (known != null) return known.await()
            val next = CompletableDeferred<TweetResult?>()
            val mine = synchronized(cache) { cache.getOrPut(id) { next } }
            if (mine !== next) return mine.await()
            val result = runCatching { load(id) }
            if (result.isFailure) synchronized(cache) { cache.remove(id) }
            next.complete(result.getOrNull())
            return result.getOrNull()
        }
    }
}
