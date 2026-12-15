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

    @Test fun spacesKeepTheFirstPageButChangingThePersonStartsAnotherSearch() = runBlocking {
        val release = CountDownLatch(1)
        val server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                release.await(5, TimeUnit.SECONDS)
                return MockResponse.Builder().body("""{"messages":[{"id":7}]}""").build()
            }
        }
        server.start()
        try {
            val model = main.model { RoomSearchModel(ChatApi(server.url("/"), OkHttpClient()), "room", debounceMs = 0) }
            model.setQuery("sample")
            assertEquals("sample", server.takeRequest(5, TimeUnit.SECONDS)?.url?.queryParameter("q"))
            model.setQuery(" sample ")
            assertEquals(" sample ", model.state.value.query)
            release.countDown()
            val result = withTimeout(5000) { model.state.first { it.searched } }
            assertEquals(7L, result.hits.single().id)
            assertEquals(1, server.requestCount)
            model.toggleFrom("a@test.com")
            assertEquals("a@test.com", server.takeRequest(5, TimeUnit.SECONDS)?.url?.queryParameter("from"))
            assertTrue(withTimeout(5000) { model.state.first { !it.loading } }.searched)
        } finally {
            release.countDown()
            server.close()
        }
    }
}
