package cx.deco.android.features.call

import cx.deco.android.core.chat.CallPeer
import cx.deco.android.core.chat.ChatJson
import cx.deco.android.testing.MainDispatcherRule
import kotlinx.coroutines.Dispatchers
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.OkHttpClient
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
 * The call's negotiation against a fake SFU: MockWebServer answers the Worker's /call routes the
 * way src/calls.ts passes the Cloudflare Realtime SFU on, and [FakeMedia] stands for the peer
 * connection. No real room is ever called.
 */
class CallSessionTest {
    private lateinit var server: MockWebServer
    private lateinit var sfu: FakeSfu
    private lateinit var media: FakeMedia
    private val commands = Collections.synchronizedList(mutableListOf<Pair<String, JsonObject>>())
    // The rule drains the session's coroutines when the test ends (testing/MainDispatcherRule):
    // one thread, like the app's Main, so the session's steps never run at once.
    @get:Rule val main = MainDispatcherRule()
    private val scope = main.scope(Dispatchers.Default.limitedParallelism(1))
    private lateinit var call: CallSession

    @Before fun setUp() {
        sfu = FakeSfu()
        server = MockWebServer().apply {
            dispatcher = sfu
            start()
        }
        media = FakeMedia()
        call = CallSession(
            "r1",
            CallApi(server.url("/"), OkHttpClient()),
            media,
            scope,
            send = { method, params -> commands += method to params },
            timing = CallSession.Timing(usageMs = 60_000, speakMs = 60_000, pullRetryMs = 50),
        )
        call.setMe("me@x.co")
    }

    @After fun tearDown() {
        server.close()
    }

    private fun eventually(what: String, timeoutMs: Long = 5_000, check: () -> Boolean) {
        val end = System.currentTimeMillis() + timeoutMs
        while (!check()) {
            if (System.currentTimeMillis() > end) throw AssertionError("never: $what (requests: ${sfu.lines})")
            Thread.sleep(10)
        }
    }

    private fun joined() {
        call.join("main")
        eventually("in the call") { call.view.value.phase == CallView.Phase.In }
    }

    private val me = CallPeer("me@x.co", "me-s", listOf("mic"))

    @Test fun joinPublishesTheMicrophoneWithDtx() {
        joined()
        assertEquals("me-s", call.session)
        val join = sfu.requests.first()
        assertEquals("POST /api/books/r1/call/join", join.line())
        assertEquals("main", join.url.queryParameter("thread"))
        val push = sfu.json("tracks")
        assertEquals("me-s", push["session"]!!.jsonPrimitive.content)
        assertEquals("offer", push["offer"]!!.jsonObject["type"]!!.jsonPrimitive.content)
        val pushed = push["push"]!!.jsonArray.single().jsonObject
        assertEquals("0", pushed["mid"]!!.jsonPrimitive.content)
        assertEquals("mic", pushed["name"]!!.jsonPrimitive.content)
        // The SFU's answer, with the ask for DTX added to its Opus line.
        assertTrue(media.remote.last().second.contains("useinbandfec=1;usedtx=1"))
        assertEquals(listOf("mic"), media.limited)
        eventually("call.mute said") { commands.any { it.first == "call.mute" } }
    }

    @Test fun noMicrophoneEndsTheJoin() {
        media.micOpens = false
        call.join("main")
        eventually("idle with mic error") { call.view.value.error == CallError.Mic }
        assertEquals(CallView.Phase.Idle, call.view.value.phase)
        assertTrue(sfu.lines.isEmpty())
    }

    @Test fun pullsOthersTracksAndAnswersTheSfusOffer() {
        joined()
        call.setPeers(listOf(me, CallPeer("ana@x.co", "ana-s", listOf("mic", "cam")), CallPeer("gravador-r1@call-recorder.invalid", "rec", listOf("mic"))))
        eventually("answered") { sfu.lines.contains("POST /api/books/r1/call/answer") }
        val pull = sfu.json("tracks", last = true)["pull"]!!.jsonArray.map { it.jsonObject["session"]!!.jsonPrimitive.content + "/" + it.jsonObject["name"]!!.jsonPrimitive.content }
        // Never the recorder's tracks.
        assertEquals(listOf("ana-s/mic", "ana-s/cam"), pull)
        assertEquals("offer" to "sfu-offer", media.remote.last())
        assertEquals("answer", sfu.json("answer")["answer"]!!.jsonObject["type"]!!.jsonPrimitive.content)
        assertEquals(1, call.view.value.others)
        // The camera's picture comes on its transceiver.
        media.events!!.onTrack("m2", FakeVideo("ana cam"))
        eventually("ana's camera") { call.view.value.cams["ana@x.co"] == FakeVideo("ana cam") }
        // Ana turns her camera off: its track is closed and the picture leaves the stage.
        call.setPeers(listOf(me, CallPeer("ana@x.co", "ana-s", listOf("mic"))))
        eventually("closed") { sfu.lines.contains("POST /api/books/r1/call/close") }
        val close = sfu.json("close")
        assertEquals(listOf("m2"), close["mids"]!!.jsonArray.map { it.jsonPrimitive.content })
        eventually("camera gone") { call.view.value.cams.isEmpty() }
    }

    @Test fun aTrackTheSfuDidNotGiveIsAskedAgain() {
        joined()
        sfu.failNextPull = true
        call.setPeers(listOf(me, CallPeer("ana@x.co", "ana-s", listOf("mic"))))
        eventually("asked twice") { sfu.lines.count { it == "POST /api/books/r1/call/tracks" } >= 3 }
    }

    @Test fun droppedFromTheCallTearsDown() {
        joined()
        call.setPeers(listOf(CallPeer("ana@x.co", "ana-s", listOf("mic"))))
        eventually("dropped") { call.view.value.error == CallError.Dropped }
        assertEquals(CallView.Phase.Idle, call.view.value.phase)
        assertTrue(media.closed)
    }

    @Test fun hangingUpLeavesThisSessionOnly() {
        joined()
        call.leave()
        eventually("left") { sfu.lines.contains("POST /api/books/r1/call/leave") }
        assertEquals("me-s", sfu.json("leave")["session"]!!.jsonPrimitive.content)
        assertEquals(CallView.Phase.Idle, call.view.value.phase)
        assertNull(call.view.value.error)
    }

    @Test fun hangingUpWhileTheRoomLetsMeInLeavesThatSession() {
        sfu.joinDelayMs = 300
        call.join("main")
        call.leave()
        eventually("left") { sfu.lines.contains("POST /api/books/r1/call/leave") }
        assertEquals(CallView.Phase.Idle, call.view.value.phase)
        assertFalse(sfu.lines.contains("POST /api/books/r1/call/tracks"))
    }

    @Test fun muteDisablesTheTrackAndTellsTheRoom() {
        joined()
        call.toggleMute()
        assertFalse(media.micOn)
        eventually("call.mute true") { commands.any { it.first == "call.mute" && it.second["muted"]!!.jsonPrimitive.content == "true" } }
    }

    @Test fun cameraPublishesAndStopsByMid() {
        joined()
        call.startCamera(front = true)
        eventually("camera on") { media.limited.contains("cam") }
        assertTrue(call.view.value.camera)
        call.setBlur(Blur.Strong)
        assertEquals(Blur.Strong, media.blurred)
        call.stopCamera()
        eventually("cam closed") { sfu.lines.contains("POST /api/books/r1/call/close") }
        val close = sfu.json("close")
        assertEquals(listOf("cam"), close["names"]!!.jsonArray.map { it.jsonPrimitive.content })
        assertFalse(media.cameraOn)
    }

    @Test fun screenRefusedByTheBudgetOffersMeet() {
        joined()
        call.setPeers(listOf(me, CallPeer("ana@x.co", "ana-s", listOf("mic"))))
        sfu.screenLimit = true
        call.share(Any())
        eventually("limit") { call.view.value.limit }
        assertFalse(call.view.value.sharing)
        assertFalse(media.screenOn)
    }

    @Test fun aloneThereIsNoScreenShare() {
        joined()
        call.setPeers(listOf(me))
        call.share(Any())
        assertEquals(CallNotice.Alone, call.view.value.notice)
        assertFalse(media.screenOn)
    }

    @Test fun silencedAndVolumeReachTheVoice() {
        joined()
        call.setPeers(listOf(me, CallPeer("ana@x.co", "ana-s", listOf("mic"))))
        eventually("pulled") { sfu.lines.contains("POST /api/books/r1/call/answer") }
        media.events!!.onTrack("m1", null)
        eventually("default volume") { media.volumes["m1"] == 1.0 }
        call.setVolume("ana@x.co", 1.5)
        eventually("louder") { media.volumes["m1"] == 1.5 }
        call.toggleSilence("ana@x.co")
        eventually("silenced") { media.volumes["m1"] == 0.0 }
        assertTrue("ana@x.co" in call.view.value.silenced)
        call.setVolume("ana@x.co", 9.0)
        assertEquals(CallSession.MAX_VOLUME, call.volume("ana@x.co"), 0.0)
    }

    // ---- the fakes ----

    data class FakeVideo(val name: String) : CallVideo

    class FakeMedia : CallMedia {
        var micOpens = true
        var micOn = true
        var cameraOn = false
        var screenOn = false
        var closed = false
        var events: CallMedia.Events? = null
        private var nextMid = 0
        private val mids = mutableMapOf<String, String>()
        private val pending = mutableListOf<String>()
        val remote = Collections.synchronizedList(mutableListOf<Pair<String, String>>())
        val limited = Collections.synchronizedList(mutableListOf<String>())
        val volumes = java.util.concurrent.ConcurrentHashMap<String, Double>()

        override fun openMic(noise: Boolean) = micOpens
        override fun connect(events: CallMedia.Events) { this.events = events; closed = false }
        override fun addSender(name: String): Boolean { pending += name; return true }
        override suspend fun offer(): String {
            pending.forEach { mids[it] = (nextMid++).toString() }
            pending.clear()
            return "local-offer"
        }
        override suspend fun answer() = "local-answer"
        override suspend fun setRemote(type: String, sdp: String) { remote += type to sdp }
        override suspend fun rollback() = Unit
        override fun mid(name: String) = mids[name].orEmpty()
        override fun limit(name: String) { limited += name }
        override fun removeSender(name: String) { mids.remove(name) }
        override fun setMicEnabled(on: Boolean) { micOn = on }
        override fun setNoise(on: Boolean) = Unit
        override fun startCamera(front: Boolean): CallVideo { cameraOn = true; return FakeVideo("me cam") }
        override fun switchCamera(front: Boolean) = Unit
        override fun stopCamera() { cameraOn = false }
        var blurred = Blur.None
        override fun setBlur(blur: Blur) { blurred = blur }
        override fun startScreen(permission: Any, onStopped: () -> Unit): CallVideo { screenOn = true; return FakeVideo("me screen") }
        override fun stopScreen() { screenOn = false }
        override fun setRemoteVolume(mid: String, volume: Double) { volumes[mid] = volume }
        override suspend fun stats() = CallMedia.Stats()
        override fun close() { closed = true; cameraOn = false; screenOn = false }
    }

    /** The Worker's /call routes in front of the SFU (src/calls.ts), with the SFU's shapes. */
    class FakeSfu : Dispatcher() {
        val requests = Collections.synchronizedList(mutableListOf<RecordedRequest>())
        val lines: List<String> get() = synchronized(requests) { requests.map { it.line() } }
        @Volatile var screenLimit = false
        @Volatile var failNextPull = false
        @Volatile var joinDelayMs = 0L
        private var pulls = 0

        fun json(step: String, last: Boolean = false): JsonObject {
            val matching = synchronized(requests) { requests.filter { it.url.encodedPath.endsWith("/call/$step") } }
            val request = if (last) matching.last() else matching.first()
            return ChatJson.parseToJsonElement(request.body!!.utf8()).jsonObject
        }

        override fun dispatch(request: RecordedRequest): MockResponse {
            requests += request
            val step = request.url.encodedPath.substringAfterLast('/')
            return when (step) {
                "join" -> {
                    if (joinDelayMs > 0) Thread.sleep(joinDelayMs)
                    ok("""{"session":"me-s"}""")
                }
                "tracks" -> tracks(ChatJson.parseToJsonElement(request.body!!.utf8()).jsonObject)
                else -> ok("""{"ok":true}""")
            }
        }

        private fun tracks(body: JsonObject): MockResponse {
            val push = body["push"]?.jsonArray
            if (push != null) {
                val names = push.map { it.jsonObject["name"]!!.jsonPrimitive.content }
                if ("screen" in names && screenLimit) return MockResponse.Builder().code(409).body("""{"error":"call screen limit"}""").build()
                val sdp = "v=0\\r\\na=fmtp:111 minptime=10;useinbandfec=1\\r\\n"
                return ok("""{"sessionDescription":{"type":"answer","sdp":"$sdp"},"tracks":[{"mid":"${push[0].jsonObject["mid"]!!.jsonPrimitive.content}"}]}""")
            }
            val pull = body["pull"]!!.jsonArray
            if (failNextPull) {
                failNextPull = false
                return ok("""{"tracks":[{"errorCode":"not_found","trackName":"mic"}]}""")
            }
            val tracks = pull.joinToString(",") { """{"mid":"m${++pulls}","trackName":"${it.jsonObject["name"]!!.jsonPrimitive.content}"}""" }
            return ok("""{"requiresImmediateRenegotiation":true,"sessionDescription":{"type":"offer","sdp":"sfu-offer"},"tracks":[$tracks]}""")
        }

        private fun ok(body: String) = MockResponse.Builder().code(200).body(body).build()
    }
}

private fun RecordedRequest.line() = "$method ${url.encodedPath}"
