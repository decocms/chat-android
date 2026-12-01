package cx.deco.android.core.chat

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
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
        ok(); ok(); ok(); ok("""{"handle":"dex"}"""); ok("""{"on":false}""")
        api.resolveWait("b1", "t9")
        api.markRead("b1")
        api.setArchived("b1", true)
        assertEquals("dex", api.setHandle("Dex"))
        assertEquals(false, api.setReadReceipts(false))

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

    @Test fun errorsCarryTheServersMessage() = runBlocking {
        server.enqueue(MockResponse.Builder().code(409).body("""{"error":"handle em uso"}""").build())
        val e = assertThrows<ApiException> { runBlocking { api.setHandle("x") } }
        assertEquals(409, e.status)
        assertEquals("handle em uso", e.message)
    }
}
