package cx.deco.android.core.chat

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class ChatApiTest {
    private lateinit var server: MockWebServer
    private lateinit var api: ChatApi

    @Before fun setUp() {
        server = MockWebServer().apply { start() }
        api = ChatApi(server.url("/"), OkHttpClient())
    }

    @After fun tearDown() = server.close()

    private fun ok(body: String = "{}") = server.enqueue(MockResponse.Builder().code(200).body(body).build())

    @Test fun meDecodesRoomsWaitsAndUnknownFields() = runBlocking {
        ok(
            """{"v":"x","email":"dex@deco.cx","name":null,"avatar":null,"dm":"dmself","folders":[],
            "books":[{"id":"b1","title":"Sala","updated_at":5,"last_human_id":3,"last_agent_id":0,"read_id":1,"dm":null,"icon":2,"new_field":true}],
            "waits":[{"book_id":"b1","room":"Sala","ref":"m3","thread":"main","topic":null,"author":"a@x","author_name":"Ana","text":"?","ts":9}],
            "invites":[],"requests":[],"sent":[],"people":[],"friends":[]}""",
        )
        val me = api.me()
        assertEquals("dmself", me.dm)
        val book = me.books.single()
        assertEquals("/api/books/b1/icon?v=2", book.iconPath)
        assertEquals(Book.Unread.Human(2), book.unread)
        assertEquals(1, me.waitCount("b1"))
        assertEquals("b1:m3", me.waits.single().id)
    }

    @Test fun writesGoWhereTheServerExpects() = runBlocking {
        ok(); ok(); ok(); ok("""{"handle":"dex"}"""); ok("""{"on":false}"""); ok("""{"on":true}""")
        api.resolveWait("b1", "t9")
        api.markRead("b1")
        api.setArchived("b1", true)
        assertEquals("dex", api.setHandle("Dex"))
        assertEquals(false, api.setReadReceipts(false))
        assertEquals(true, api.setShowMessageVia(true))

        val resolve = server.takeRequest()
        assertEquals("POST /api/waits/resolve", "${resolve.method} ${resolve.url.encodedPath}")
        val body = ChatJson.parseToJsonElement(resolve.body!!.utf8()).jsonObject
        assertEquals("t9", body["ref"]!!.jsonPrimitive.content)
        assertEquals("/api/books/b1/read", server.takeRequest().url.encodedPath)
        val archive = server.takeRequest()
        assertEquals("/api/books/b1/archive", archive.url.encodedPath)
        assertTrue(archive.body!!.utf8().contains("\"archived\":true"))
        assertEquals("/api/me/handle", server.takeRequest().url.encodedPath)
        assertEquals("/api/me/read-receipts", server.takeRequest().url.encodedPath)
        val via = server.takeRequest()
        assertEquals("/api/me/message-via", via.url.encodedPath)
        assertEquals("{\"on\":true}", via.body!!.utf8())
    }

    @Test fun inboxSearchAndProfile() = runBlocking {
        ok("""{"waits":[],"mentions":[{"book_id":"b","room":"R","msg_id":4,"thread":"main","author":"a","author_name":null,"text":"@dex","ts":1}],"tasks":[{"book_id":"b","room":"R","epic_id":"e","epic":"E","task_id":"t","title":"T","status":"review","due":null}]}""")
        ok("""{"epics":[],"messages":[{"id":1,"thread":"main","topic":null,"author":"a","snippet":"oi","room_id":"b","room":"R","ts":1}]}""")
        ok("""{"handle":"dex","name":"Dex","public":true,"self":true,"since":1,"totals":{"tokens":10,"messages":2,"deploys":0,"limits":0}}""")
        val inbox = api.inbox()
        assertEquals("d4", inbox.mentions.single().ref)
        assertEquals("tt", inbox.tasks.single().ref)
        assertEquals("oi", api.search("o i").messages.single().snippet)
        assertEquals(2L, api.profile("dex@deco.cx").totals!!.messages)

        server.takeRequest()
        assertEquals("o i", server.takeRequest().url.queryParameter("q"))
        assertEquals("/auth/profile/dex@deco.cx", server.takeRequest().url.encodedPath)
    }

    @Test fun homeWritesStartRouteConnectAndRoomLooks() = runBlocking {
        ok("""{"id":"r1","invited":["ana@x"],"unknown":[],"cost":1}""")
        ok("""{"pick":{"book_id":"b","book_title":"B","epic_id":null,"epic_title":null},"alternatives":[],"new_room_title":"Nova","cost":1}""")
        ok("""{"ok":true,"id":"dm1"}""")
        ok("""{"ok":true}""")
        ok(); ok(); ok("""{"icon":7}"""); ok()
        assertEquals(listOf("ana@x"), api.startRoom("app com ana@x").invited)
        val route = api.route("onde?")
        assertEquals("b", route.pick!!.bookId)
        assertEquals("Nova", route.newRoomTitle)
        assertEquals("dm1", api.connect("ana@x", "oi"))
        assertEquals(null, api.connect("bia@x"))
        api.dismissRequest("bia@x")
        api.setTint("b", null)
        assertEquals(7.0, api.setIcon("b", byteArrayOf(1, 2))!!, 0.0)
        api.post("b", "oi", "e1", routed = true)

        assertEquals("/api/books/start", server.takeRequest().url.encodedPath)
        assertEquals("/api/route", server.takeRequest().url.encodedPath)
        val connect = server.takeRequest()
        assertEquals("/api/friends", connect.url.encodedPath)
        assertTrue(connect.body!!.utf8().contains("\"text\":\"oi\""))
        assertTrue(!server.takeRequest().body!!.utf8().contains("text"))
        val dismiss = server.takeRequest()
        assertEquals("DELETE /api/friends/bia@x", "${dismiss.method} ${dismiss.url.encodedPath}")
        assertEquals("""{"tint":null}""", server.takeRequest().body!!.utf8())
        val icon = server.takeRequest()
        assertEquals("image/png", icon.headers["content-type"]?.substringBefore(';'))
        val post = ChatJson.parseToJsonElement(server.takeRequest().body!!.utf8()).jsonObject
        assertEquals("true", post["routed"]!!.jsonPrimitive.content)
        assertEquals("e1", post["thread"]!!.jsonPrimitive.content)
    }

    @Test fun errorsCarryTheServersMessage() = runBlocking {
        server.enqueue(MockResponse.Builder().code(409).body("""{"error":"handle em uso"}""").build())
        val e = assertThrows<ApiException> { runBlocking { api.setHandle("x") } }
        assertEquals(409, e.status)
        assertEquals("handle em uso", e.message)
    }

    @Test fun peopleOrgAgentsAndRoomSearch() = runBlocking {
        ok(); ok(); ok()
        ok("""{"domain":"deco.cx","org":null}""")
        ok("""{"domain":"deco.cx","org":"deco.cx"}""")
        ok("""{"agents":[{"email":"gui@x","who":"Claude Opus","repo":"ios","seen_at":null,"listening":true,"all_rooms":false,"context":{"tokens":64000,"window":200000},"name":"claude-2"}]}""")
        ok("""{"ok":true,"id":"dm123"}""")
        ok("""{"messages":[{"id":9,"thread":"e1","topic":"Login","author":"a@x","by_agent":false,"via":null,"ts":5,"files":[],"snippet":"oi"}],"more":true}""")

        api.invite("b1", "ana@x.com")
        api.removeMember("b1", "ana+1@x.com")
        api.answerAccess("b1", "bob@x.com", ok = false)
        assertEquals(false, api.org("b1").open)
        assertEquals(true, api.setOrgOpen("b1", true).open)
        val agent = api.roomAgents("b1").single()
        assertEquals(32, agent.context?.percent)
        assertEquals("gui@x/claude-2", agent.id)
        assertEquals("dm123", api.connect("ana@x.com"))
        val result = api.roomSearch("b1", "oi", from = "a@x", before = 50)
        assertEquals(true, result.more)
        assertEquals("Login", result.messages.single().topic)

        val invite = server.takeRequest()
        assertEquals("POST /api/books/b1/members", "${invite.method} ${invite.url.encodedPath}")
        assertTrue(invite.body!!.utf8().contains("ana@x.com"))
        val remove = server.takeRequest()
        assertEquals("DELETE", remove.method)
        assertEquals("ana+1@x.com", remove.url.pathSegments.last())
        val answer = server.takeRequest()
        assertEquals("/api/books/b1/requests", answer.url.encodedPath)
        assertTrue(answer.body!!.utf8().contains("\"ok\":false"))
        assertEquals("GET /api/books/b1/org", server.takeRequest().let { "${it.method} ${it.url.encodedPath}" })
        assertTrue(server.takeRequest().body!!.utf8().contains("\"open\":true"))
        assertEquals("/api/books/b1/agents", server.takeRequest().url.encodedPath)
        assertEquals("/api/friends", server.takeRequest().url.encodedPath)
        val search = server.takeRequest().url
        assertEquals("/api/books/b1/search", search.encodedPath)
        assertEquals("a@x", search.queryParameter("from"))
        assertEquals("50", search.queryParameter("before"))
    }

    @Test fun uploadSendsTheRawBodyAndItsName() = runBlocking {
        ok("""{"id":"f1","name":"foto 1.jpg","type":"image/jpeg","size":3,"author":"dex@x","ts":1}""")
        val file = api.upload("b1", byteArrayOf(1, 2, 3), "foto 1.jpg", "image/jpeg")
        assertEquals("f1", file.id)
        val request = server.takeRequest()
        assertEquals("/api/books/b1/files", request.url.encodedPath)
        assertEquals("foto%201.jpg", request.headers["x-filename"])
        assertEquals("image/jpeg", request.headers["content-type"])
        assertEquals(3L, request.bodySize)
    }

    @Test fun postCarriesFileIds() = runBlocking {
        ok("""{"ok":true}""")
        api.post("b1", "oi", "main", clientId = "c1", files = listOf("f1"))
        val body = server.takeRequest().body!!.utf8()
        assertTrue(body.contains("\"files\":[\"f1\"]"))
        assertTrue(body.contains("\"sent_via\":\"android\""))
    }

    /** voice.session: the voice's post says via "voice" (the server ignores it safely) and returns the message id it watches. */
    @Test fun voicePostReturnsItsIdAndSaysVoice() = runBlocking {
        ok("""{"ok":true,"id":512,"thread":"e1"}""")
        assertEquals(512L, api.post("b1", "roda os testes", "e1", clientId = "c9", via = "voice"))
        val post = ChatJson.parseToJsonElement(server.takeRequest().body!!.utf8()).jsonObject
        assertEquals("voice", post["via"]!!.jsonPrimitive.content)
        assertEquals("android", post["sent_via"]!!.jsonPrimitive.content)
        assertEquals("c9", post["client_id"]!!.jsonPrimitive.content)
    }

    /** voice.session: Whisper on the server gets the raw recording, with the language and the words to expect. */
    @Test fun sttSendsTheAudioAndReadsTheText() = runBlocking {
        ok("""{"ok":true,"text":" roda os testes "}""")
        assertEquals("roda os testes", api.stt("b1", byteArrayOf(1, 2, 3, 4), "audio/wav", "pt", "deco.chat, Android"))
        val request = server.takeRequest()
        assertEquals("POST /api/books/b1/stt", "${request.method} ${request.url.encodedPath}")
        assertEquals("pt", request.url.queryParameter("lang"))
        assertEquals("deco.chat, Android", request.url.queryParameter("prompt"))
        assertEquals("audio/wav", request.headers["content-type"])
        assertEquals(4L, request.bodySize)
    }

    /** car.notifications: a voice reply says it came from the car (sent_via); the room's read stays an empty body. */
    @Test fun carReplyAndPerThreadRead() = runBlocking {
        ok("""{"ok":true}"""); ok(); ok()
        api.post("b1", "já vou", "e1", clientId = "c1", sentVia = SentVia.ANDROID_AUTO)
        api.markRead("b1", thread = "e1", upTo = 42)
        api.markRead("b1")
        val post = ChatJson.parseToJsonElement(server.takeRequest().body!!.utf8()).jsonObject
        assertEquals("android-auto", post["sent_via"]!!.jsonPrimitive.content)
        assertNull("not the agent's via", post["via"])
        assertEquals("c1", post["client_id"]!!.jsonPrimitive.content)
        val read = server.takeRequest()
        assertEquals("/api/books/b1/read", read.url.encodedPath)
        val body = ChatJson.parseToJsonElement(read.body!!.utf8()).jsonObject
        assertEquals("e1", body["thread"]!!.jsonPrimitive.content)
        assertEquals("42", body["upTo"]!!.jsonPrimitive.content)
        assertEquals("{}", server.takeRequest().body!!.utf8())
    }

    /** decocms/chat#901: every subscribe tells the server what this app draws. */
    @Test fun subscribeSendsCaps() = runBlocking {
        ok()
        api.pushSubscribe("tok")
        val body = ChatJson.parseToJsonElement(server.takeRequest().body!!.utf8()).jsonObject
        assertEquals("tok", body["token"]!!.jsonPrimitive.content)
        assertEquals("[\"conversation\",\"silent\"]", body["caps"].toString())
    }

    @Test fun aReminderIsAMarkdownFileAndTheServerJudgesItsSchedule() = runBlocking {
        ok("""{"id":"f1","name":"reminders/bom dia.md","reminder":{"ok":false,"error":"diga quando"}}""")
        ok("""{"id":"f2","name":"reminders/x.md","reminder":{"ok":true,"every":"todo dia"}}""")
        assertEquals("diga quando", api.uploadReminder("b1", "bom dia", "poste o status"))
        assertNull(api.uploadReminder("b1", "x", "todo dia às 9h"))
        val first = server.takeRequest()
        assertEquals("POST /api/books/b1/files", "${first.method} ${first.url.encodedPath}")
        assertEquals("reminders%2Fbom%20dia.md", first.headers["x-filename"])
        assertTrue(first.headers["content-type"]!!.startsWith("text/markdown"))
        assertEquals("poste o status", first.body!!.utf8())
    }

    @Test fun messagesReadsOneThreadPage() = runBlocking {
        ok("""{"thread":"e1","messages":[{"id":4,"thread":"e1","author":"a@x","ts":5,"text":"oi","kind":"agent","agent_name":"claude"}],"acks":[],"more":true}""")
        val page = api.messages("b1", "e1", limit = 500)
        val request = server.takeRequest()
        assertEquals("GET /api/books/b1/messages", "${request.method} ${request.url.encodedPath}")
        assertEquals("e1", request.url.queryParameter("thread"))
        // The server caps a page at 100.
        assertEquals("100", request.url.queryParameter("limit"))
        assertEquals("e1", page.thread)
        assertTrue(page.more)
        assertTrue(page.messages.single().isAgent)
        assertEquals("claude", page.messages.single().agentName)
    }
}
