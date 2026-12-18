package cx.deco.android.features.home

import cx.deco.android.core.chat.Book
import cx.deco.android.core.chat.ChatApi
import cx.deco.android.core.chat.ChatJson
import cx.deco.android.core.chat.ChatRealtime
import cx.deco.android.core.chat.Inbox
import cx.deco.android.core.chat.Me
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
        until("folder saved") { posted("/api/rail/folders/$folder").size == 2 }
        assertEquals("""{"name":"Clientes","tint":"green"}""", posted("/api/rail/folders/$folder")[1].body!!.utf8())
    }

    private fun railBody(i: Int) = ChatJson.parseToJsonElement(posted("/api/rail")[i].body!!.utf8()).jsonObject["items"].toString()

    @Test fun aNewFolderIsNamedAfterItsRoomInTheNextColourAndItsNameFieldOpens() = runBlocking {
        meBody = """{"email":"dex@x","books":[{"id":"b1","title":"A","position":0},{"id":"b2","title":"Marketing","position":2,"rail_folder":"fold00000001"},
            {"id":"b3","title":"C","position":3,"rail_folder":"fold00000001"},{"id":"b4","title":"D","position":4}],
            "folders":[{"id":"fold00000001","name":"Clientes","tint":"blue","position":1}]}"""
        val (model, repo) = model()
        until("loaded") { repo.state.value.me != null }
        val id = main.submit<String> { model.newFolder("b4") }.get()
        val drawn = repo.state.value.me!!.folders.first { it.id == id }
        assertEquals("D", drawn.name)
        assertEquals("green", drawn.tint)
        assertEquals(id, model.naming.value?.id)
        until("named") { posted("/api/rail/folders/$id").isNotEmpty() }
        assertEquals("""{"name":"D","tint":"green"}""", posted("/api/rail/folders/$id").single().body!!.utf8())

        // Done with nothing typed: the room's name stays, nothing more is sent.
        main.submit { model.finishNewFolder("  ") }.get()
        assertNull(model.naming.value)
        delay(100)
        assertEquals(1, posted("/api/rail/folders/$id").size)
    }

    @Test fun aNewFolderTypedNameIsSavedAndCancelTakesTheFolderBack() = runBlocking {
        meBody = """{"email":"dex@x","books":[{"id":"b1","title":"A","position":0},{"id":"b2","title":"B","position":1}]}"""
        val (model, repo) = model()
        until("loaded") { repo.state.value.me != null }
        val id = main.submit<String> { model.newFolder("b2") }.get()
        main.submit { model.finishNewFolder(" Vendas ") }.get()
        until("renamed") { posted("/api/rail/folders/$id").size == 2 }
        assertEquals("""{"name":"Vendas","tint":"blue"}""", posted("/api/rail/folders/$id")[1].body!!.utf8())

        // The server keeps it (this fake's /api/me is fixed): b2 in the folder.
        meBody = """{"email":"dex@x","books":[{"id":"b1","title":"A","position":0},{"id":"b2","title":"B","position":2,"rail_folder":"$id"}],
            "folders":[{"id":"$id","name":"Vendas","tint":"blue","position":1}]}"""
        main.submit { model.refresh() }.get()
        until("reloaded") { repo.state.value.me!!.folders.isNotEmpty() }
        val other = main.submit<String> { model.newFolder("b1") }.get()
        main.submit { model.cancelNewFolder() }.get()
        assertNull(model.naming.value)
        assertEquals(null, repo.state.value.me!!.books.first { it.id == "b1" }.railFolder)
        until("cancel saved") { posted("/api/rail").size == 3 }
        // In order: the create, then the rail as it was before it.
        assertTrue(railBody(1).contains(other))
        assertEquals("""[{"room":"b1"},{"folder":"$id","rooms":["b2"]}]""", railBody(2))
    }

    @Test fun deletingAFolderFreesItsRoomsInPlaceAndUndoBringsItBackWithItsNameAndColour() = runBlocking {
        meBody = """{"email":"dex@x","books":[{"id":"b1","title":"A","position":0},{"id":"b2","title":"B","position":2,"rail_folder":"fold00000001"},
            {"id":"b3","title":"C","position":3,"rail_folder":"fold00000001"},{"id":"b4","title":"D","position":4}],
            "folders":[{"id":"fold00000001","name":"Clientes","tint":"pink","position":1}]}"""
        val (model, repo) = model()
        until("loaded") { repo.state.value.me != null }
        val said = Collections.synchronizedList(mutableListOf<HomeModel.DeletedFolder>())
        val listen = scope.launch(start = CoroutineStart.UNDISPATCHED) { model.folderDeleted.collect { said += it } }
        main.submit { model.deleteFolder("fold00000001") }.get()
        assertTrue(repo.state.value.me!!.folders.isEmpty())
        assertEquals(listOf("b1", "b2", "b3", "b4"), Rail.shape(Rail.entries(repo.state.value.me)).map { it.id })
        until("said") { said.isNotEmpty() }
        assertEquals("Clientes", said.single().folder.name)
        until("saved") { posted("/api/rail").isNotEmpty() }
        assertEquals("""[{"room":"b1"},{"room":"b2"},{"room":"b3"},{"room":"b4"}]""", railBody(0))

        main.submit { model.undoDeleteFolder(said.single()) }.get()
        assertEquals(Me.Folder("fold00000001", "Clientes", "pink", 1.0), repo.state.value.me!!.folders.single())
        until("undone") { posted("/api/rail/folders/fold00000001").isNotEmpty() }
        assertEquals("""[{"room":"b1"},{"folder":"fold00000001","rooms":["b2","b3"]},{"room":"b4"}]""", railBody(1))
        assertEquals("""{"name":"Clientes","tint":"pink"}""", posted("/api/rail/folders/fold00000001").single().body!!.utf8())
        listen.cancel()
    }

    @Test fun renameKeepsTheColourAndTintKeepsTheName() = runBlocking {
        meBody = """{"email":"dex@x","books":[{"id":"b2","title":"B","position":2,"rail_folder":"fold00000001"},{"id":"b3","title":"C","position":3,"rail_folder":"fold00000001"}],
            "folders":[{"id":"fold00000001","name":"Clientes","tint":"pink","position":1}]}"""
        val (model, repo) = model()
        until("loaded") { repo.state.value.me != null }
        main.submit { model.renameFolder("fold00000001", "   ") }.get()
        // The server keeps the new name (this fake's /api/me is fixed): the read of /api/me after the rename must not
        // bring "Clientes" back before the tint is set.
        meBody = meBody.replace(""""name":"Clientes",""", """"name":"Clientes 2026",""")
        main.submit { model.renameFolder("fold00000001", "Clientes 2026") }.get()
        assertEquals("Clientes 2026", repo.state.value.me!!.folders.single().name)
        until("renamed") { posted("/api/rail/folders/fold00000001").isNotEmpty() }
        main.submit { model.setFolderTint("fold00000001", "blue") }.get()
        until("tinted") { posted("/api/rail/folders/fold00000001").size == 2 }
        val sent = posted("/api/rail/folders/fold00000001").map { it.body!!.utf8() }
        assertEquals(listOf("""{"name":"Clientes 2026","tint":"pink"}""", """{"name":"Clientes 2026","tint":"blue"}"""), sent)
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
