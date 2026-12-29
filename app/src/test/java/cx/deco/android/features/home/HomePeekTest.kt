package cx.deco.android.features.home

import coil3.ImageLoader
import cx.deco.android.core.AppContainer
import cx.deco.android.core.LocalCache
import cx.deco.android.core.auth.AuthModel
import cx.deco.android.core.chat.ChatApi
import cx.deco.android.core.chat.ChatRealtime
import cx.deco.android.core.chat.InboxBrief
import cx.deco.android.core.chat.MeRepository
import cx.deco.android.core.chat.RoomSocket
import cx.deco.android.core.chat.SocketException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.buildJsonObject
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList

/**
 * A thread shown from the Home (the triage's "Responder", a command from a list) is not read (Dex, deco.chat thread
 * 91d2d2bb), nor is main when "Nova thread" opens on a room from the Home: the room socket is a peek (`peek=1`, no
 * `reads=1`), which the server neither reads on open nor counts as looking (decocms/chat Book `isPeekSocket`,
 * `threadViewers`), so no "seen" moves (decocms/chat#1627).
 */
class HomePeekTest {
    /** Every upgrade tried; none gets through (offline). */
    private val upgrades = CopyOnWriteArrayList<HttpUrl>()
    private val http = OkHttpClient.Builder().addInterceptor { chain ->
        upgrades += chain.request().url
        throw IOException("offline")
    }.build()
    private val origin = "https://chat.example".toHttpUrl()
    private val realtime = ChatRealtime(origin, http, token = { "token" }, backoff = RoomSocket.Backoff(10, 20))

    private suspend fun first(): HttpUrl = withTimeout(5_000) {
        while (upgrades.isEmpty()) delay(5)
        upgrades.first()
    }

    private fun assertPeek(url: HttpUrl, thread: String) {
        assertEquals(listOf("1"), url.queryParameterValues("peek"))
        assertEquals(emptyList<String?>(), url.queryParameterValues("reads"))
        assertEquals(listOf(thread), url.queryParameterValues("t"))
    }

    private class Memory : LocalCache {
        private val files = mutableMapOf<String, ByteArray>()
        override fun read(name: String) = files[name]
        override fun write(name: String, bytes: ByteArray) { files[name] = bytes }
        override fun clear() = files.clear()
    }

    private fun container(scope: CoroutineScope): AppContainer {
        val api = ChatApi(origin, http)
        val rt = realtime
        val me = MeRepository(api, rt, scope)
        return object : AppContainer {
            override val auth: AuthModel get() = error("unused")
            override val api = api
            override val realtime = rt
            override val me = me
            override val cache: LocalCache = Memory()
            override val imageLoader: ImageLoader get() = error("unused")
            override val foreground: StateFlow<Boolean> = MutableStateFlow(true)
        }
    }

    @Test
    fun theTriagesReplyOpensItsThreadAsAPeek() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val row = InboxBrief.Need(key = "r1/t1", book = "r1", thread = "t1")
            val (_, close) = TriageRooms.app(container(scope)).open(row, scope)
            assertPeek(first(), "t1")
            close()
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun openingNovaThreadOnARoomIsAPeekOnMain() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val session = NewThreadLauncher.session(container(scope), "r1", scope)
            assertPeek(first(), "main")
            session.stop()
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun aCommandFromAListIsAPeek() = runBlocking {
        var offline = false
        try {
            SocketRoomCommands(realtime, readyMs = 300).send("r1", "task.status", buildJsonObject {})
        } catch (e: SocketException.Offline) {
            offline = true
        }
        assertTrue(offline)
        assertPeek(first(), "main")
    }
}
