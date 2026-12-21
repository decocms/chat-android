package cx.deco.android.core.chat

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.IOException

/** rich-text.tweet-cards: web link-preview/tweets.ts tweetIds and createTweetLoader. */
class TweetsTest {
    @Test fun idsInOrderWithoutRepeatsAtMostTwo() {
        val text = "olha https://x.com/jack/status/20 e https://twitter.com/i/web/status/21?s=1 " +
            "de novo https://mobile.twitter.com/jack/statuses/20 e https://www.x.com/a_b/status/22"
        assertEquals(listOf("20", "21"), Tweets.ids(text))
        assertEquals(listOf("20", "21", "22"), Tweets.ids(text, 5))
        assertEquals(emptyList<String>(), Tweets.ids("https://x.com/jack and https://example.com/a/status/1"))
    }

    private fun post(id: String) = TweetResult(id, "https://x.com/a/status/$id", "oi", 0.0, TweetResult.Author("A", "a"))

    @Test fun oneRequestPerIdAndAFailureThatCanPassAsksAgain() = runBlocking {
        var calls = 0
        var fail = true
        val loader = Tweets.Loader { id ->
            calls++
            when {
                id == "404" -> null
                fail -> throw IOException("rate limited")
                else -> post(id)
            }
        }
        assertNull(loader.get("1"))
        fail = false
        assertEquals("1", loader.get("1")?.id)
        assertEquals("1", loader.get("1")?.id)
        assertNull(loader.get("404"))
        assertNull(loader.get("404"))
        assertEquals(3, calls)
    }

    @Test fun decodesTheServersPost() {
        val t = ChatJson.decodeFromString<TweetResult>(
            """{"id":"1","url":"https://x.com/a/status/1","text":"hi","ts":1700000000000,"author":{"name":"A","handle":"a","avatar":"https://pbs.twimg.com/a.jpg"},"media":[{"kind":"video","url":"https://video.twimg.com/v.mp4","poster":"https://pbs.twimg.com/p.jpg","width":1280,"height":720}]}""",
        )
        assertEquals("video", t.media.single().kind)
        assertEquals("a", t.author.handle)
    }
}
