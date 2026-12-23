package cx.deco.android.core.chat

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList

/**
 * The room socket opens on the thread on screen (deco.chat thread 91d2d2bb). The server reads the `?t=` thread when a
 * socket opens and, since decocms/chat#1627, that read is the person's "seen" there: a socket that opened on main
 * marked main as seen at every reconnect for a person looking at another thread.
 */
class RoomSocketThreadTest {
    /** Every upgrade the room's socket tries; none gets through (offline), so the socket keeps retrying. */
    private val upgrades = CopyOnWriteArrayList<HttpUrl>()
    private val http = OkHttpClient.Builder().addInterceptor { chain ->
        upgrades += chain.request().url
        throw IOException("offline")
    }.build()
    private val realtime = ChatRealtime("https://chat.example".toHttpUrl(), http, token = { "token" }, backoff = RoomSocket.Backoff(10, 20))

    private suspend fun next(after: Int): HttpUrl = withTimeout(5_000) {
        while (upgrades.size <= after) delay(5)
        upgrades.last()
    }

    @Test
    fun opensOnTheThreadOnScreenAndReconnectsOnTheOneOpenedSince() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val session = RoomSession("r1", realtime.room("r1"), scope, thread = "t1")
            session.start(MutableStateFlow(true)) // a flow that ends would stop the socket (runWhile)
            assertEquals(listOf("t1"), next(0).queryParameterValues("t"))
            // The person moves to another thread while the socket is down: the next try opens there, never on main.
            session.open("t2")
            val seen = upgrades.size
            assertEquals(listOf("t2"), next(seen).queryParameterValues("t"))
            session.stop()
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun mainStaysMain() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val session = RoomSession("r1", realtime.room("r1"), scope)
            session.start(MutableStateFlow(true)) // a flow that ends would stop the socket (runWhile)
            assertEquals(listOf(MAIN_THREAD), next(0).queryParameterValues("t"))
            session.stop()
        } finally {
            scope.cancel()
        }
    }
}
