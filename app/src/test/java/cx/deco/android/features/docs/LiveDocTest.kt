package cx.deco.android.features.docs

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import okio.ByteString.Companion.toByteString
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.Base64
import java.util.Collections

class LiveDocTest {
    private val server = MockWebServer()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val delivered: MutableList<String> = Collections.synchronizedList(mutableListOf())
    private val paths: MutableList<String> = Collections.synchronizedList(mutableListOf())
    private val client = OkHttpClient()

    @Before fun setUp() = server.start()

    @After fun tearDown() {
        scope.cancel()
        server.close()
    }

    private fun bridge() = DocSocketBridge(scope, { path, listener ->
        paths += path
        client.newWebSocket(Request.Builder().url(server.url(path)).header("Authorization", "Bearer tok").build(), listener)
    }) { delivered += it }

    private suspend fun until(what: String, check: () -> Boolean) = withTimeout(5_000) {
        while (!check()) delay(20)
    }.also { assertTrue(what, check()) }

    @Test fun onlyTheRoomsYjsSocketIsOpened() {
        val b = bridge()
        assertEquals("/yjs/abc123", b.pathOf("wss://chat.decocms.com/yjs/abc123"))
        assertEquals("/yjs/abc123~e1f2", b.pathOf("wss://chat.decocms.com/yjs/abc123~e1f2"))
        assertNull(b.pathOf("wss://chat.decocms.com/ws/abc123"))
        assertNull(b.pathOf("wss://chat.decocms.com/yjs/../api/me"))
        b.open(7, "wss://evil.example/api/me")
        assertEquals(listOf("__decoWs.close(7,4403)"), delivered)
        assertTrue(paths.isEmpty())
    }

    @Test fun bytesGoBothWaysAsBase64() = runBlocking {
        val received: MutableList<ByteString> = Collections.synchronizedList(mutableListOf())
        var auth: String? = null
        server.enqueue(
            MockResponse.Builder().webSocketUpgrade(object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    webSocket.send(byteArrayOf(0, 1, 2, -1).toByteString())
                }
                override fun onMessage(webSocket: WebSocket, bytes: ByteString) { received += bytes }
                override fun onClosing(webSocket: WebSocket, code: Int, reason: String) { webSocket.close(code, null) }
            }).build(),
        )
        val b = bridge()
        b.open(1, "wss://chat.decocms.com/yjs/room1~e1")
        until("open") { "__decoWs.open(1)" in delivered }
        auth = server.takeRequest().headers["Authorization"]
        assertEquals("Bearer tok", auth)
        assertEquals("/yjs/room1~e1", paths.single())
        val expected = "__decoWs.message(1,\"" + Base64.getEncoder().encodeToString(byteArrayOf(0, 1, 2, -1)) + "\")"
        until("message") { expected in delivered }
        b.send(1, Base64.getEncoder().encodeToString(byteArrayOf(9, 8, 7)))
        until("sent") { received.isNotEmpty() }
        assertEquals(byteArrayOf(9, 8, 7).toByteString(), received.single())
        b.close(1)
        // The page is not told about a close it asked for (its socket is already gone); the server side is closed.
        delay(200)
        client.dispatcher.executorService.shutdown()
        client.connectionPool.evictAll()
    }

    @Test fun aRefusedUpgradeIsFinalForTheEditor() = runBlocking {
        server.enqueue(MockResponse.Builder().code(403).body("""{"error":"forbidden"}""").build())
        val b = bridge()
        b.open(2, "wss://chat.decocms.com/yjs/room1")
        until("closed") { "__decoWs.close(2,4403)" in delivered }
    }

    @Test fun mountSaysWhereAndWho() {
        val mount = DocSocketBridge.mount("https://chat.decocms.com/", DocSocketBridge.room("r1", "e1"), "Dex \"D\"", 0xFF2A9D8F.toInt(), dark = true, label = "Doc")
        assertTrue(mount.contains("\"url\":\"wss://chat.decocms.com/yjs\""))
        assertTrue(mount.contains("\"room\":\"r1~e1\""))
        assertTrue(mount.contains("\"color\":\"#2a9d8f\""))
        assertTrue(mount.contains("\\\"D\\\""))
        assertEquals("r1", DocSocketBridge.room("r1", ""))
        assertTrue(DocSocketBridge.page("BUNDLE", mount).contains("decoEditor.mount($mount)"))
    }

    @Test fun prontoKeepsAnUnconfirmedEditToReview() {
        val typing = DocsModel.Ui(editing = true, draft = "novo texto", typed = true)
        // Connected and synced: the room has it.
        val ok = DocRules.finishLive(typing.copy(liveStatus = LiveStatus.Connected, synced = true))
        assertFalse(ok.editing)
        assertNull(ok.unsaved)
        // Not synced (or offline): kept, to use, copy or discard.
        assertEquals("novo texto", DocRules.finishLive(typing.copy(liveStatus = LiveStatus.Disconnected)).unsaved)
        // Nothing typed here: nothing to keep.
        assertNull(DocRules.finishLive(typing.copy(typed = false)).unsaved)
    }
}
