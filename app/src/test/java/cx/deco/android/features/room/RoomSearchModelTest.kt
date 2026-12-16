package cx.deco.android.features.room

import cx.deco.android.core.chat.ChatApi
import cx.deco.android.testing.MainDispatcherRule
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class RoomSearchModelTest {
    @get:Rule val main = MainDispatcherRule(Dispatchers.Unconfined)

    /** Every search comes back empty; a search for [held] waits for [release]. */
    private fun emptyServer(held: String? = null, release: CountDownLatch = CountDownLatch(0)) = MockWebServer().apply {
        dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                if (held != null && request.url.queryParameter("q") == held) release.await(5, TimeUnit.SECONDS)
                return MockResponse.Builder().body("""{"messages":[],"more":false}""").build()
            }
        }
        start()
    }

    @Test fun anEmptyAnswerKeepsTheTrimmedTermOfItsSearchUntilTheNextAnswer() = runBlocking {
        val release = CountDownLatch(1)
        val server = emptyServer(held = "pix", release = release)
        try {
            val model = main.model { RoomSearchModel(ChatApi(server.url("/"), OkHttpClient()), "room", debounceMs = 0) }
            model.setQuery("  boleto  ")
            val empty = withTimeout(5000) { model.state.first { it.searched && !it.loading } }
            assertTrue(empty.hits.isEmpty())
            assertEquals("boleto", empty.term)

            // Typing something else does not change the message before its answer lands.
            model.setQuery("pix")
            server.takeRequest(5, TimeUnit.SECONDS)
            assertEquals("pix", server.takeRequest(5, TimeUnit.SECONDS)?.url?.queryParameter("q"))
            assertEquals("pix", model.state.value.query)
            assertEquals("boleto", model.state.value.term)

            release.countDown()
            assertEquals("pix", withTimeout(5000) { model.state.first { it.searched && !it.loading } }.term)
        } finally {
            release.countDown()
            server.close()
        }
    }

    @Test fun wordsWithAPersonKeepTheTermLiterallyAndAPersonAloneHasNone() = runBlocking {
        val server = emptyServer()
        try {
            val model = main.model { RoomSearchModel(ChatApi(server.url("/"), OkHttpClient()), "room", debounceMs = 0) }
            model.toggleFrom("a@test.com")
            assertEquals("", withTimeout(5000) { model.state.first { it.searched && !it.loading } }.term)

            // One character is not words (the server ignores it): still a person-only search.
            model.setQuery(" a ")
            server.takeRequest(5, TimeUnit.SECONDS) // the person-only search above
            assertEquals("a", server.takeRequest(5, TimeUnit.SECONDS)?.url?.queryParameter("q"))
            assertEquals("", withTimeout(5000) { model.state.first { it.searched && !it.loading } }.term)

            // Nor are one-letter words: "a b" is still person only.
            model.setQuery(" a b ")
            assertEquals("a b", server.takeRequest(5, TimeUnit.SECONDS)?.url?.queryParameter("q"))
            assertEquals("", withTimeout(5000) { model.state.first { it.searched && !it.loading } }.term)

            // One word of 2+ letters makes them words, and the whole trimmed text is the term.
            model.setQuery(" a bc ")
            assertEquals("a bc", withTimeout(5000) { model.state.first { it.searched && !it.loading && it.term.isNotEmpty() } }.term)

            model.setQuery(" %1\$s {q} <b>“x” ")
            assertEquals("%1\$s {q} <b>“x”", withTimeout(5000) { model.state.first { it.searched && !it.loading && it.term.isNotEmpty() } }.term)

            model.setQuery("")
            assertEquals("", withTimeout(5000) { model.state.first { it.searched && !it.loading && it.term.isEmpty() } }.term)
            assertEquals("a@test.com", model.state.value.from)
        } finally {
            server.close()
        }
    }
}
