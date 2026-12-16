package cx.deco.android.features.home

import cx.deco.android.core.chat.Book
import cx.deco.android.core.chat.ChatApi
import cx.deco.android.core.chat.ChatJson
import cx.deco.android.core.chat.ChatRealtime
import cx.deco.android.core.chat.Inbox
import cx.deco.android.core.chat.MeRepository
import cx.deco.android.core.chat.RoomSocket
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.OkHttpClient
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.Collections
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** The home's actions against a MockWebServer deco.chat (REST + a room socket). */
@OptIn(ExperimentalCoroutinesApi::class)
class HomeModelTest {
    private lateinit var server: MockWebServer
    /** The model's thread (what Main is in the app), owned here so teardown can drain it. */
    private val main = Executors.newSingleThreadExecutor()
    private val modelScope = CoroutineScope(SupervisorJob() + main.asCoroutineDispatcher())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val requests: MutableList<RecordedRequest> = Collections.synchronizedList(mutableListOf())
    private val frames: MutableList<JsonObject> = Collections.synchronizedList(mutableListOf())
    @Volatile private var meBody = """{"email":"dex@x","books":[
        {"id":"b1","title":"Sala","updated_at":2,"last_human_id":5,"read_id":1}],
        "waits":[{"book_id":"b1","ref":"m5","thread":"e1","ts":3}]}"""
    @Volatile private var grantsBody = """{"agents":[]}"""
    @Volatile private var connectBody = """{"ok":true}"""
    /** `DELETE /api/books/:id`'s answer; a 200 also takes the room out of /api/me, as the server does. */
    @Volatile private var deleteCode = 200
    @Volatile private var deleteBody = """{"ok":true}"""

    private class Onboarding : OnboardingStore { override var done = false }

    @Before fun setUp() {
        server = MockWebServer().apply {
            dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    val path = request.url.encodedPath
                    if (path == "/ws/b1") {
                        return MockResponse.Builder().webSocketUpgrade(object : WebSocketListener() {
                            override fun onOpen(webSocket: WebSocket, response: Response) {
                                webSocket.send("""{"jsonrpc":"2.0","method":"state","params":{"me":"dex@x","messages":[]}}""")
                            }
                            override fun onMessage(webSocket: WebSocket, text: String) {
                                val frame = ChatJson.parseToJsonElement(text).jsonObject
                                frames += frame
                                webSocket.send("""{"jsonrpc":"2.0","id":"${frame["id"]!!.jsonPrimitive.content}","result":null}""")
                            }
                            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) = webSocket.close(code, null).let {}
                        }).build()
                    }
                    requests += request
                    if (request.method == "DELETE" && path.startsWith("/api/books/")) {
                        if (deleteCode == 200) meBody = meBody.replace(Regex("""\{"id":"${path.removePrefix("/api/books/")}"[^}]*\},?"""), "")
                        return MockResponse.Builder().code(deleteCode).body(deleteBody).build()
                    }
                    return when (path) {
                        "/api/me" -> MockResponse.Builder().body(meBody).build()
                        "/api/agents" -> MockResponse.Builder().body(grantsBody).build()
                        "/api/friends" -> MockResponse.Builder().body(connectBody).build()
                        "/guide" -> MockResponse.Builder().code(302).addHeader("Location", "/b/g1").build()
                        else -> MockResponse.Builder().body("{}").build()
                    }
                }
            }
            start()
        }
    }

    /**
     * Every coroutine this test started ends here, before the executor goes:
     * one left running would dispatch onto a shut-down executor and surface as
     * an uncaught exception in whichever test runs next.
     */
    @After fun tearDown() {
        runBlocking {
            modelScope.coroutineContext.job.cancelAndJoin()
            scope.coroutineContext.job.cancelAndJoin()
        }
        server.close()
        main.shutdown()
        assertTrue("model thread drained", main.awaitTermination(5, TimeUnit.SECONDS))
    }

    @Test fun resumeChecksOnceAfterTheAgentWaitEnds() = runBlocking {
        val (home, _) = model()
        home.resumeAgentWait()
        home.waitForAgent(everyMs = 0, times = 2)
        assertEquals(false, home.agentConnected.value)
        grantsBody = """{"agents":[{"id":"g1","client":"Claude","connected_at":1}]}"""
        home.resumeAgentWait()
        assertEquals(true, home.agentConnected.value)
        home.resumeAgentWait()
        assertEquals(3, requests.count { it.url.encodedPath == "/api/agents" })
    }

    private fun model(forget: (String) -> Unit = {}): Pair<HomeModel, MeRepository> {
        val http = OkHttpClient()
        val api = ChatApi(server.url("/"), http)
        val realtime = ChatRealtime(server.url("/"), http, { "tok" }, RoomSocket.Backoff(50, 200))
        val repo = MeRepository(api, realtime, scope, debounceMs = 10)
        return HomeModel(repo, api, SocketRoomCommands(realtime), Onboarding(), forgetRoom = forget, outlive = scope, searchDelayMs = 10, undoWindowMs = 100, scope = modelScope) to repo
    }

    private suspend fun until(what: String, condition: () -> Boolean) {
        withTimeout(5_000) { while (!condition()) delay(10) }
        assertTrue(what, condition())
    }

    private fun posted(path: String) = synchronized(requests) { requests.filter { it.url.encodedPath == path } }

    @Test fun theGuideOpensItsRoom() = runBlocking {
        val (model, _) = model()
        val opened = Collections.synchronizedList(mutableListOf<String>())
        main.submit { model.openGuide { opened += it }; model.openGuide { opened += it } }.get()
        until("guide opened") { opened.isNotEmpty() && !model.openingGuide.value }
        assertEquals(listOf("g1"), opened)
        assertEquals(1, posted("/guide").size)
    }

    @Test fun markReadShowsAtOnceThenTellsTheServer() = runBlocking {
        val (model, repo) = model()
        until("loaded") { repo.state.value.me != null }
        main.submit { model.markRead(repo.state.value.me!!.books.single()) }.get()
        assertEquals(Book.Unread.None, repo.state.value.me!!.books.single().unread)
        until("posted") { posted("/api/books/b1/read").isNotEmpty() }
    }

    @Test fun aNewFolderIsDrawnAtOnceAndTheWholeRailIsSaved() = runBlocking {
        meBody = """{"email":"dex@x","books":[{"id":"b1","title":"A","position":0},{"id":"b2","title":"B","position":1}]}"""
        val (model, repo) = model()
        until("loaded") { repo.state.value.me != null }
        main.submit { model.newFolder("b2") }.get()
        val folder = repo.state.value.me!!.books.first { it.id == "b2" }.railFolder!!
        assertTrue(folder in model.openFolders.value)
        until("posted") { posted("/api/rail").isNotEmpty() }
        val body = ChatJson.parseToJsonElement(posted("/api/rail").single().body!!.utf8()).jsonObject
        assertEquals("""[{"room":"b1"},{"folder":"$folder","rooms":["b2"]}]""", body["items"].toString())

        main.submit { model.saveFolder(folder, " Clientes ", "green") }.get()
        until("folder saved") { posted("/api/rail/folders/$folder").isNotEmpty() }
        assertEquals("""{"name":"Clientes","tint":"green"}""", posted("/api/rail/folders/$folder").single().body!!.utf8())
    }

    @Test fun resolveWaitsForTheUndoWindowThenDropsTheWait() = runBlocking {
        val (model, repo) = model()
        until("loaded") { repo.state.value.me != null }
        val item = inboxItems(repo.state.value.me, null).single()
        main.submit { model.resolve(item) }.get()
        assertEquals(item.id, model.resolving.value?.id)
        assertTrue(posted("/api/waits/resolve").isEmpty())
        until("resolved") { posted("/api/waits/resolve").isNotEmpty() && model.resolving.value == null }
        assertTrue(repo.state.value.me!!.waits.isEmpty())

        // Undo inside the window: nothing is sent.
        val again = InboxItem.Wait(item.let { (it as InboxItem.Wait).wait.copy(ref = "m6") })
        main.submit { model.resolve(again); model.undoResolve() }.get()
        delay(300)
        assertEquals(1, posted("/api/waits/resolve").size)
    }

    @Test fun replyGoesToTheItemsThreadAndResolvesIt() = runBlocking {
        val (model, repo) = model()
        until("loaded") { repo.state.value.me != null }
        val item = inboxItems(repo.state.value.me, null).single()
        assertTrue(model.reply(item, " ok ", alsoResolve = true))
        val body = ChatJson.parseToJsonElement(posted("/api/books/b1/post").single().body!!.utf8()).jsonObject
        assertEquals("e1", body["thread"]!!.jsonPrimitive.content)
        assertEquals("ok", body["text"]!!.jsonPrimitive.content)
        until("resolved") { posted("/api/waits/resolve").isNotEmpty() }
    }

    @Test fun reviewSetsTheTaskStatusOverTheRoomSocketThenResolves() = runBlocking {
        val (model, _) = model()
        main.submit { model.review(Inbox.Task(bookId = "b1", epicId = "e1", taskId = "k1", title = "T", status = "review"), "done") }.get()
        until("task.status sent") { frames.any { it["method"]?.jsonPrimitive?.content == "task.status" } }
        val params = frames.first { it["method"]!!.jsonPrimitive.content == "task.status" }["params"]!!.jsonObject
        assertEquals("k1", params["id"]!!.jsonPrimitive.content)
        assertEquals("done", params["status"]!!.jsonPrimitive.content)
        until("resolved") { posted("/api/waits/resolve").any { it.body!!.utf8().contains("\"tk1\"") } }
    }

    @Test fun deletingARoomDropsItEverywhereOnceTheServerSaysSo() = runBlocking {
        meBody = """{"email":"dex@x","books":[{"id":"b1","title":"Sala","owner":"dex@x"},{"id":"b2","title":"Outra","owner":"dex@x"}]}"""
        val forgotten = Collections.synchronizedList(mutableListOf<String>())
        val (model, repo) = model(forget = { forgotten += it })
        until("loaded") { repo.state.value.me != null }
        val deleted = Collections.synchronizedList(mutableListOf<String>())
        scope.launch(start = CoroutineStart.UNDISPATCHED) { model.deleted.collect { deleted += it } }

        main.submit { model.delete(repo.state.value.me!!.books.first { it.id == "b1" }) }.get()
        until("deleted") { deleted.isNotEmpty() }
        assertEquals(listOf("b1"), deleted.toList())
        val request = posted("/api/books/b1").single()
        assertEquals("DELETE", request.method)
        assertEquals(listOf("b2"), repo.state.value.me!!.books.map { it.id })
        assertNull(model.deleting.value)
        until("forgotten") { forgotten.isNotEmpty() }
        assertEquals(listOf("b1"), forgotten.toList())
        // /api/me read again after the delete, and the room stays gone.
        until("reloaded") { posted("/api/me").size >= 2 }
        assertEquals(listOf("b2"), repo.state.value.me!!.books.map { it.id })
    }

    @Test fun aRefusedDeleteKeepsTheRoomAndSaysWhy() = runBlocking {
        meBody = """{"email":"dex@x","books":[{"id":"b1","title":"Sala","owner":"ana@x"}]}"""
        deleteCode = 403
        deleteBody = """{"error":"Só o dono da sala pode apagar a sala."}"""
        val forgotten = Collections.synchronizedList(mutableListOf<String>())
        val (model, repo) = model(forget = { forgotten += it })
        until("loaded") { repo.state.value.me != null }
        val book = repo.state.value.me!!.books.single()

        main.submit { model.delete(book) }.get()
        until("refused") { model.deleting.value?.busy == false }
        assertEquals(RoomDelete.Pending("b1", busy = false, issue = RoomDelete.Issue.NotOwner), model.deleting.value)
        assertEquals(listOf("b1"), repo.state.value.me!!.books.map { it.id })
        assertTrue(forgotten.isEmpty())
        main.submit { model.dismissDelete() }.get()
        assertNull(model.deleting.value)

        // Before decocms/chat#1147 is deployed the route is missing: a bare 404, said as such, the room kept.
        deleteCode = 404
        deleteBody = "404 Not Found"
        main.submit { model.delete(book) }.get()
        until("unavailable") { model.deleting.value?.busy == false }
        assertEquals(RoomDelete.Issue.Unavailable, model.deleting.value?.issue)
        assertEquals(listOf("b1"), repo.state.value.me!!.books.map { it.id })
    }

    @Test fun writingOpensTheDmOrSendsARequest() = runBlocking {
        val (model, _) = model()
        assertEquals(HomeModel.Written.Requested, model.write("bia@x", "  "))
        assertTrue(!posted("/api/friends").single().body!!.utf8().contains("text"))
        connectBody = """{"ok":true,"id":"dm9"}"""
        assertEquals(HomeModel.Written.Open("dm9"), model.write("ana@x", "oi"))
    }
}
