package cx.deco.android.features.account

import cx.deco.android.core.chat.ChatApi
import cx.deco.android.core.chat.ChatJson
import cx.deco.android.core.chat.ChatRealtime
import cx.deco.android.core.chat.Grant
import cx.deco.android.core.chat.Me
import cx.deco.android.core.chat.MeRepository
import cx.deco.android.core.chat.RoomSocket
import cx.deco.android.testing.MainDispatcherRule
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.util.Collections

/**
 * Settings, profile and the user center against a fake deco.chat
 * (MockWebServer, real WebSocket upgrades). Nothing here touches a real account.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class AccountModelsTest {
    @get:Rule val main = MainDispatcherRule(Dispatchers.Unconfined)
    private lateinit var server: MockWebServer
    private val scope = main.scope(Dispatchers.Default)
    private val requests: MutableList<RecordedRequest> = Collections.synchronizedList(mutableListOf())
    private val frames: MutableList<String> = Collections.synchronizedList(mutableListOf())
    /** path → response; the default answers {}. */
    private val routes = Collections.synchronizedMap(mutableMapOf<String, () -> MockResponse>())
    private lateinit var api: ChatApi
    private lateinit var realtime: ChatRealtime
    private lateinit var me: MeRepository

    private fun json(body: String, code: Int = 200) = { MockResponse.Builder().code(code).body(body).build() }

    @Before fun setUp() {
        server = MockWebServer().apply {
            dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    requests += request
                    val path = request.url.encodedPath
                    if (path.startsWith("/ws/")) return MockResponse.Builder().webSocketUpgrade(Room()).build()
                    return routes["${request.method} $path"]?.invoke() ?: routes[path]?.invoke() ?: MockResponse.Builder().body("{}").build()
                }
            }
            start()
        }
        routes["/api/me"] = json("""{"email":"dex@x","name":"Dex","read_receipts":true}""")
        api = ChatApi(server.url("/"), OkHttpClient())
        realtime = ChatRealtime(server.url("/"), OkHttpClient(), token = { "tok" }, backoff = RoomSocket.Backoff(50, 200))
        me = MeRepository(api, realtime, scope)
    }

    @After fun tearDown() {
        server.close()
    }

    /** A room that sends `state` on open and answers every command. */
    private inner class Room : WebSocketListener() {
        override fun onOpen(webSocket: WebSocket, response: Response) {
            webSocket.send("""{"jsonrpc":"2.0","method":"state","params":{"me":"dex@x","messages":[]}}""")
        }
        override fun onMessage(webSocket: WebSocket, text: String) {
            frames += text
            val id = ChatJson.parseToJsonElement(text).jsonObject["id"]!!.jsonPrimitive.content
            webSocket.send("""{"jsonrpc":"2.0","id":"$id","result":null}""")
        }
        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) = webSocket.close(code, null).let {}
    }

    private suspend fun until(what: String, condition: () -> Boolean) {
        withTimeout(5_000) { while (!condition()) delay(10) }
        assertTrue(what, condition())
    }

    private fun posted(path: String) = requests.filter { it.method == "POST" && it.url.encodedPath == path }

    @Test fun settingsLoadsProfileLoginsGrantsAndCloud() = runBlocking {
        routes["/auth/profile/dex@x"] = json("""{"handle":"dex","name":"Dex","public":true,"self":true,"since":1,"totals":{"tokens":1,"messages":2,"deploys":3,"limits":4},"days":[],"limits":null,"hits":[]}""")
        routes["/api/me/logins"] = json("""{"logins":[{"method":"studio","last":5,"n":3}]}""")
        routes["/api/agents"] = json("""{"agents":[{"id":"g1","client":"Claude Code","connected_at":1,"used_at":null}]}""")
        routes["/api/freestyle"] = json("""{"connected":true}""")
        me.load()
        val model = main.model { SettingsModel(api, me) }
        until("loaded") { model.state.value.handle != null && model.state.value.logins != null && model.state.value.grants?.isNotEmpty() == true }
        val s = model.state.value
        assertEquals("dex", s.handle)
        assertTrue(s.isPublic)
        assertEquals(3, s.logins!!.single().n)
        assertEquals("Claude Code", s.grants!!.single().client)
        assertEquals(true, s.freestyle)
    }

    /** account.signout-all: the server ends every session first; only then this device signs out. */
    @Test fun signOutAllEndsSessionsThenSignsOutHere() = runBlocking {
        routes["POST /auth/logout-all"] = json("""{"ok":true}""")
        val model = SettingsModel(api, me)
        var signedOut = false
        model.signOutAll { signedOut = true }
        until("signed out") { signedOut }
        assertEquals(1, posted("/auth/logout-all").size)
        // The server refuses a request from another origin; a native app sends none (decocms/chat#709).
        assertNull(posted("/auth/logout-all").single().headers["origin"])
        // The model's first load finishes here, not in a later test (no coroutine outlives its test).
        until("loaded") { model.state.value.grants != null }
    }

    /** This device's session already ended (401 after the refresh): nothing left to keep, it signs out here too. */
    @Test fun signOutAllWithASessionAlreadyGoneSignsOutHere() = runBlocking {
        routes["POST /auth/logout-all"] = json("""{"error":"unauthenticated"}""", 401)
        val model = SettingsModel(api, me)
        var signedOut = false
        model.signOutAll { signedOut = true }
        until("signed out") { signedOut }
        assertFalse(model.state.value.saving)
        until("loaded") { model.state.value.grants != null }
    }

    /** Any other refusal: still signed in here, and told why. */
    @Test fun signOutAllRefusedKeepsYouIn() = runBlocking {
        routes["POST /auth/logout-all"] = json("""{"error":"boom"}""", 500)
        val model = SettingsModel(api, me)
        var signedOut = false
        model.signOutAll { signedOut = true }
        until("refused") { model.state.value.notice == SettingsModel.Notice.Failed("boom") }
        assertFalse(signedOut)
        assertFalse(model.state.value.saving)
        until("loaded") { model.state.value.grants != null }
    }

    @Test fun loginsFailureOffersRetry() = runBlocking {
        routes["/api/me/logins"] = json("""{"error":"boom"}""", 500)
        val model = main.model { SettingsModel(api, me) }
        until("failed") { model.state.value.loginsFailed }
        routes["/api/me/logins"] = json("""{"logins":[]}""")
        model.loadLogins()
        until("retried") { model.state.value.logins != null && !model.state.value.loginsFailed }
    }

    @Test fun anInvalidHandleNeverReachesTheServer() = runBlocking {
        val model = main.model { SettingsModel(api, me) }
        model.saveHandle("a")
        until("refused") { model.state.value.notice == SettingsModel.Notice.InvalidHandle }
        delay(100)
        assertTrue(posted("/api/me/handle").isEmpty())
    }

    @Test fun aValidHandleIsNormalizedSavedAndRefreshesMe() = runBlocking {
        routes["POST /api/me/handle"] = json("""{"handle":"gui"}""")
        val model = main.model { SettingsModel(api, me) }
        val before = requests.count { it.url.encodedPath == "/api/me" }
        model.saveHandle(" @Gui")
        until("saved") { model.state.value.notice == SettingsModel.Notice.Saved }
        assertEquals("gui", model.state.value.handle)
        assertTrue(posted("/api/me/handle").single().body!!.utf8().contains("\"handle\":\"gui\""))
        until("/api/me read again") { requests.count { it.url.encodedPath == "/api/me" } > before }
    }

    @Test fun aRefusedHandleSaysWhy() = runBlocking {
        routes["POST /api/me/handle"] = json("""{"error":"Alguém já usa esse @."}""", 409)
        val model = main.model { SettingsModel(api, me) }
        model.saveHandle("taken")
        until("failed") { model.state.value.notice is SettingsModel.Notice.Failed }
        assertEquals("Alguém já usa esse @.", (model.state.value.notice as SettingsModel.Notice.Failed).message)
    }

    @Test fun readReceiptsFlipAndRevertWhenRefused() = runBlocking {
        routes["POST /api/me/read-receipts"] = json("""{"error":"no"}""", 500)
        me.load()
        val model = main.model { SettingsModel(api, me) }
        model.setReadReceipts(false)
        until("failed") { model.state.value.notice is SettingsModel.Notice.Failed }
        assertNull("back to what /api/me says", model.state.value.readReceipts)
        assertTrue(model.readReceipts(me.state.value.me))

        routes["POST /api/me/read-receipts"] = json("""{"on":false}""")
        model.setReadReceipts(false)
        until("saved") { model.state.value.notice == SettingsModel.Notice.Saved }
        assertFalse(model.readReceipts(me.state.value.me))
        assertTrue(posted("/api/me/read-receipts").last().body!!.utf8().contains("\"on\":false"))
    }

    @Test fun showMessageViaIsOffUntilTurnedOnAndRevertsWhenRefused() = runBlocking {
        me.load()
        val model = main.model { SettingsModel(api, me) }
        assertFalse("off unless /api/me says on", model.showMessageVia(me.state.value.me))

        routes["POST /api/me/message-via"] = json("""{"error":"no"}""", 500)
        model.setShowMessageVia(true)
        until("failed") { model.state.value.notice is SettingsModel.Notice.Failed }
        assertNull("back to what /api/me says", model.state.value.showMessageVia)
        assertFalse(model.showMessageVia(me.state.value.me))

        routes["POST /api/me/message-via"] = json("""{"on":true}""")
        model.setShowMessageVia(true)
        until("saved") { model.state.value.notice == SettingsModel.Notice.Saved }
        assertTrue(model.showMessageVia(me.state.value.me))
        assertTrue(posted("/api/me/message-via").last().body!!.utf8().contains("\"on\":true"))
    }

    @Test fun nameTooLongIsRefusedLocally() = runBlocking {
        val model = main.model { SettingsModel(api, me) }
        model.saveName("x".repeat(61))
        until("refused") { model.state.value.notice == SettingsModel.Notice.NameTooLong }
        assertTrue(posted("/api/me").isEmpty())
        model.saveName("  Dex Novo ")
        until("saved") { model.state.value.notice == SettingsModel.Notice.Saved }
        assertTrue(posted("/api/me").single().body!!.utf8().contains("\"name\":\"Dex Novo\""))
    }

    @Test fun photoUploadsAsJpegAndKeepsTheNewVersion() = runBlocking {
        routes["POST /api/me/avatar"] = json("""{"avatar":42}""")
        val model = main.model { SettingsModel(api, me) }
        model.uploadPhoto(byteArrayOf(1, 2, 3))
        until("saved") { model.state.value.photoVersion == 42.0 }
        assertEquals("image/jpeg", posted("/api/me/avatar").single().headers["Content-Type"]?.substringBefore(';'))
        model.uploadPhoto(null)
        until("unreadable") { model.state.value.notice == SettingsModel.Notice.BadImage }
    }

    @Test fun revokeRemovesTheGrant() = runBlocking {
        routes["/api/agents"] = json("""{"agents":[{"id":"g1","client":"A","connected_at":1},{"id":"g2","client":"B","connected_at":1}]}""")
        val model = main.model { SettingsModel(api, me) }
        until("grants") { model.state.value.grants?.size == 2 }
        model.revoke(Grant("g1", "A"))
        until("removed") { model.state.value.grants?.map { it.id } == listOf("g2") }
        assertTrue(posted("/api/agents/revoke").single().body!!.utf8().contains("\"g1\""))
    }

    @Test fun cloudKeySaveAndRemove() = runBlocking {
        val model = main.model { SettingsModel(api, me) }
        model.saveFreestyleKey("k".repeat(20))
        until("connected") { model.state.value.freestyle == true && model.state.value.notice == SettingsModel.Notice.Saved }
        model.saveFreestyleKey(null)
        until("removed") { model.state.value.freestyle == false }
        assertTrue(requests.any { it.method == "DELETE" && it.url.encodedPath == "/api/freestyle" })
    }

    @Test fun profileDecodesDaysLimitsHitsAndFallsBackToYou() = runBlocking {
        routes["/auth/profile/dex@x"] = json(
            """{"handle":"dex","name":"Dex","avatar":"/u/dex/avatar?v=3","public":false,"self":true,"since":1,
            "totals":{"tokens":2e7,"messages":10,"deploys":1,"limits":0},"days":[{"day":"2026-11-30","tokens":5}],
            "limits":{"five_hour":{"p":81,"r":1700000000}},"hits":[{"kind":"seven_day","at":1}]}""",
        )
        val model = main.model { ProfileModel(api, null) { "dex@x" } }
        until("loaded") { model.state.value is ProfileModel.State.Loaded }
        val p = (model.state.value as ProfileModel.State.Loaded).profile
        assertEquals("/u/dex/avatar?v=3", p.avatar)
        assertEquals(5.0, p.days.single().tokens, 0.0)
        assertEquals(81.0, p.limits!!["five_hour"]!!.p, 0.0)
        assertEquals("seven_day", p.hits.single().kind)
    }

    @Test fun aMissingProfileIsNotAnError() = runBlocking {
        routes["/auth/profile/@nobody"] = json("""{"error":"not found"}""", 404)
        val model = main.model { ProfileModel(api, "@nobody") { "dex@x" } }
        until("missing") { model.state.value == ProfileModel.State.Missing }
    }

    @Test fun returningHomeFindsTheFirstAgentWithoutPollingAgain() = runBlocking {
        routes["/api/agents"] = json("""{"agents":[]}""")
        val model = main.model { UserCenterModel(api, realtime, me) }
        model.onResume()
        until("empty agent list") { model.state.value.agentConnected == false }
        routes["/api/agents"] = json("""{"agents":[{"id":"g1","client":"Claude","connected_at":1}]}""")
        model.onResume()
        until("agent connected elsewhere") { model.state.value.agentConnected == true }
        model.onResume()
        assertEquals(2, requests.count { it.url.encodedPath == "/api/agents" })
    }

    @Test fun approveAnswersOverAPeekSocketAndReadsMeAgain() = runBlocking {
        routes["/api/agents"] = json("""{"agents":[]}""")
        val ask = Me.Wait(bookId = "room1", room = "Sala", ref = "a77", thread = "ep1", text = "⏸ Seu Claude pede", ts = 1.0,
            about = """{"options":["Aprovar","Negar"]}""")
        routes["/api/me"] = json("""{"email":"dex@x","waits":[]}""")
        val model = main.model { UserCenterModel(api, realtime, me) }
        model.onResume()
        until("agent state") { model.state.value.agentConnected == false }
        val before = requests.count { it.url.encodedPath == "/api/me" }
        model.approve(ask)
        until("sent") { frames.isNotEmpty() }
        until("done") { model.state.value.busy == null }
        assertNull(model.state.value.failed)
        val upgrade = requests.first { it.url.encodedPath == "/ws/room1" }
        assertEquals("1", upgrade.url.queryParameter("peek"))
        assertEquals("ep1", upgrade.url.queryParameter("t"))
        val frame = ChatJson.parseToJsonElement(frames.single()).jsonObject
        assertEquals("msg", frame["method"]!!.jsonPrimitive.content)
        val params = frame["params"]!!.jsonObject
        assertEquals("Aprovar", params["text"]!!.jsonPrimitive.content)
        assertEquals(77L, params["reply_to"]!!.jsonPrimitive.long)
        assertEquals("ep1", params["thread"]!!.jsonPrimitive.content)
        assertEquals("android", params["sent_via"]!!.jsonPrimitive.content)
        until("/api/me read again") { requests.count { it.url.encodedPath == "/api/me" } > before }
    }

    @Test fun approveIsOnlyForPermissions() = runBlocking {
        val model = main.model { UserCenterModel(api, realtime, me) }
        model.approve(Me.Wait(bookId = "room1", ref = "a7", about = """{"options":["Sim","Não"]}"""))
        delay(200)
        assertTrue(frames.isEmpty())
        assertTrue(requests.none { it.url.encodedPath.startsWith("/ws/") })
    }
}
