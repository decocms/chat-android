package cx.deco.android.features.call

import cx.deco.android.core.chat.CallPeer
import cx.deco.android.core.chat.isCallRecorder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** What the stage draws of the call I am in (web session.ts CallView). */
data class CallView(
    val phase: Phase = Phase.Idle,
    val muted: Boolean = false,
    val camera: Boolean = false,
    val front: Boolean = true,
    val sharing: Boolean = false,
    /** Other people's screens and cameras, by email. */
    val screens: Map<String, CallVideo> = emptyMap(),
    val cams: Map<String, CallVideo> = emptyMap(),
    /** My camera and my screen as my device has them. */
    val ownCam: CallVideo? = null,
    val ownScreen: CallVideo? = null,
    /** Whose screen I chose to see (an email, mine too); "" = the first one. */
    val watching: String = "",
    /** Who is speaking now (emails, mine too). */
    val speaking: Set<String> = emptySet(),
    val error: CallError? = null,
    /** A screen share was refused: the month's traffic budget is spent (offer Google Meet). */
    val limit: Boolean = false,
    /** Why my screen share stopped or did not start. */
    val notice: CallNotice? = null,
    /** The people I silenced for me only. */
    val silenced: Set<String> = emptySet(),
    /** How many other people are in the call (0: alone). */
    val others: Int = 0,
    /** Everyone in the call as the room says (the recorder too). */
    val peers: List<CallPeer> = emptyList(),
    /** My microphone's level now, 0 to 100 (the meter in Mais opções). */
    val level: Int = 0,
    /** "Ouvir meu microfone" is on (call.mic-test). */
    val hearingMe: Boolean = false,
    /** My camera's picture before it goes to the call (the camera dialog). */
    val preview: CallVideo? = null,
) {
    enum class Phase { Idle, Joining, In }

    val active: Boolean get() = phase != Phase.Idle
}

enum class CallError { Mic, Failed, Dropped }
enum class CallNotice { Alone, Idle }

/** What stays on this device between calls: each person's volume, the noise suppression. */
interface CallPrefs {
    var noise: Boolean
    var volumes: Map<String, Double>
    var frontCamera: Boolean
    var blur: Blur

    class Memory : CallPrefs {
        override var blur = Blur.None
        override var noise = true
        override var volumes: Map<String, Double> = emptyMap()
        override var frontCamera = true
    }
}

/**
 * The room's call on this device: one peer connection to the Cloudflare Realtime SFU. It publishes
 * the microphone (and the camera, the screen) and receives every track the others publish. The room
 * says who is in the call ([setPeers]); [api] passes the negotiation on to the SFU. One negotiation
 * at a time (the SFU takes one change to a session at a time), and each teardown starts a new epoch:
 * a step still on its way when the call ended does nothing. Port of decocms/chat
 * web/features/call/session.ts.
 */
class CallSession(
    val roomId: String,
    private val api: CallApi,
    private val media: CallMedia,
    private val scope: CoroutineScope,
    /** A room command over the call's socket (call.mute, call.usage, call.leave). */
    private val send: suspend (method: String, params: JsonObject) -> Unit,
    private val prefs: CallPrefs = CallPrefs.Memory(),
    private val timing: Timing = Timing(),
) {
    data class Timing(
        val usageMs: Long = 30_000,
        val speakMs: Long = 300,
        val pullRetryMs: Long = 3_000,
        /** A screen that sends less than this per report, [screenIdleReports] times in a row, stops. */
        val screenIdleBytes: Long = 50_000,
        val screenIdleReports: Int = 20,
    )

    private val _view = MutableStateFlow(CallView())
    val view: StateFlow<CallView> = _view.asStateFlow()

    /** My SFU session while in the call. */
    var session: String = ""
        private set

    private var me = ""
    private var peers: List<CallPeer> = emptyList()
    private var epoch = 0
    private val queue = Mutex()
    private var background = false
    private val mids = mutableMapOf<String, String>() // my track name → mid
    /** key "session/name" → mid of what I receive; mid → whose it is. */
    private val pulled = LinkedHashMap<String, String>()
    private val owners = mutableMapOf<String, Owner>()
    private val heard = mutableMapOf<String, Long>()
    private var timers: Job? = null
    private var retry: Job? = null
    private var reported = 0L
    private var screenSent = 0L
    private var idleReports = 0

    private data class Owner(val email: String, val key: String) {
        val video: Boolean get() = key.endsWith("/${CallPlan.CAM}") || key.endsWith("/${CallPlan.SCREEN}")
    }

    private fun patch(change: (CallView) -> CallView) = _view.update(change)

    /** Who I am: my own mark in the call. */
    fun setMe(email: String) {
        if (email.isNotEmpty()) me = email
    }

    /** The room's word on who is in the call. Missing from it while in the call = this device was dropped. */
    fun setPeers(next: List<CallPeer>) {
        peers = next
        val others = CallPlan.others(next, me)
        patch { it.copy(others = others, peers = next) }
        if (_view.value.phase != CallView.Phase.In) return
        if (next.none { it.session == session }) return teardown(CallError.Dropped)
        if (next.count { !isCallRecorder(it.email) } < 2) stopShare(CallNotice.Alone)
        enqueue { sync() }
    }

    /** The app went to the background (no cameras, no screens received) or came back. */
    fun setBackground(on: Boolean) {
        if (background == on) return
        background = on
        if (_view.value.phase == CallView.Phase.In) enqueue { sync() }
    }

    /** Joins the room's call (the microphone permission is already granted). Only a click does. */
    fun join(thread: String, muted: Boolean = false, record: Boolean = true) {
        if (_view.value.phase != CallView.Phase.Idle) return
        patch { CallView(phase = CallView.Phase.Joining, muted = muted, others = it.others, peers = it.peers) }
        val at = epoch
        scope.launch {
            if (!media.openMic(prefs.noise)) {
                if (at == epoch) teardown(CallError.Mic)
                return@launch
            }
            var joined = ""
            try {
                joined = api.join(roomId, thread, record)
                // Hung up while the room let me in: that session leaves at once.
                if (at != epoch) return@launch leaveServer(joined)
                session = joined
                media.connect(events(at))
                // The mute now, not the one of the click: a tap on the stage while it starts must hold.
                media.setMicEnabled(!_view.value.muted)
                val mid = queue.withLock { if (at == epoch) push(CallPlan.MIC) else null }
                if (at != epoch) return@launch leaveServer(joined)
                if (mid !is Pushed.Mid) return@launch teardown(CallError.Failed)
                patch { it.copy(phase = CallView.Phase.In, front = prefs.frontCamera) }
                startTimers(at)
                command("call.mute") { put("muted", _view.value.muted) }
                enqueue { sync() }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                if (at != epoch) {
                    if (joined.isNotEmpty()) leaveServer(joined)
                } else {
                    teardown(CallError.Failed)
                }
            }
        }
    }

    /** Hang up. Still joining with no session yet: the join leaves that session when the room answers. */
    fun leave() {
        if (_view.value.phase == CallView.Phase.Idle) return
        if (session.isNotEmpty()) leaveServer(session)
        teardown(null)
    }

    fun toggleMute() {
        val muted = !_view.value.muted
        media.setMicEnabled(!muted)
        patch { it.copy(muted = muted) }
        if (_view.value.phase == CallView.Phase.In) command("call.mute") { put("muted", muted) }
    }

    /** "Ouvir meu microfone" (web session.ts toggleHearMe): a sound test, my voice as the others get it. */
    fun toggleHearMe() {
        val on = !_view.value.hearingMe
        media.hearMe(on)
        patch { it.copy(hearingMe = on) }
    }

    fun toggleNoise(): Boolean {
        val on = !prefs.noise
        prefs.noise = on
        if (_view.value.phase == CallView.Phase.In) media.setNoise(on)
        return on
    }

    val noise: Boolean get() = prefs.noise

    /** My camera on at once (no preview). */
    fun startCamera(front: Boolean = prefs.frontCamera) {
        if (previewCamera(front)) publishCamera()
    }

    /** The camera dialog: my camera's picture, not sent yet. false: it did not open. */
    fun previewCamera(front: Boolean = prefs.frontCamera): Boolean {
        val now = _view.value
        if (now.phase != CallView.Phase.In || now.camera) return false
        media.setBlur(prefs.blur)
        val video = media.startCamera(front) ?: return false
        prefs.frontCamera = front
        patch { it.copy(preview = video, front = front) }
        return true
    }

    val blur: Blur get() = prefs.blur

    /** The background blur of my camera: in the preview and the call now, and in the next calls. */
    fun setBlur(blur: Blur) {
        prefs.blur = blur
        media.setBlur(blur)
    }

    /** The dialog closed without turning the camera on. */
    fun cancelCamera() {
        if (_view.value.preview == null) return
        media.stopCamera()
        patch { it.copy(preview = null) }
    }

    /** The previewed camera goes to the call. */
    fun publishCamera() {
        val video = _view.value.preview ?: return
        patch { it.copy(camera = true, ownCam = video, preview = null) }
        val at = epoch
        enqueue {
            if (push(CallPlan.CAM) !is Pushed.Mid && at == epoch) {
                media.stopCamera()
                patch { it.copy(camera = false, ownCam = null) }
            }
        }
    }

    fun switchCamera() {
        val front = !_view.value.front
        prefs.frontCamera = front
        media.switchCamera(front)
        patch { it.copy(front = front) }
    }

    fun stopCamera() {
        if (!_view.value.camera) return
        val mid = mids.remove(CallPlan.CAM).orEmpty()
        media.removeSender(CallPlan.CAM)
        media.stopCamera()
        patch { it.copy(camera = false, ownCam = null) }
        if (mid.isNotEmpty()) enqueue { api.close(roomId, session, listOf(mid), listOf(CallPlan.CAM)) }
    }

    /** Shares my screen ([permission]: the system's answer). Alone in the call there is no share. */
    fun share(permission: Any) {
        val now = _view.value
        if (now.phase != CallView.Phase.In || now.sharing) return
        if (peers.count { !isCallRecorder(it.email) } < 2) return patch { it.copy(notice = CallNotice.Alone) }
        val video = media.startScreen(permission) { scope.launch { stopShare(null) } } ?: return
        patch { it.copy(notice = null) }
        val at = epoch
        enqueue {
            when (push(CallPlan.SCREEN)) {
                is Pushed.Mid -> {
                    patch { it.copy(sharing = true, ownScreen = video) }
                    sync()
                }
                Pushed.Limit -> {
                    media.stopScreen()
                    if (at == epoch) patch { it.copy(limit = true) }
                }
                Pushed.None -> media.stopScreen()
            }
        }
    }

    fun stopShare(notice: CallNotice? = null) {
        if (!_view.value.sharing) return
        val mid = mids.remove(CallPlan.SCREEN).orEmpty()
        media.removeSender(CallPlan.SCREEN)
        media.stopScreen()
        idleReports = 0
        patch { it.copy(sharing = false, ownScreen = null, notice = notice) }
        enqueue {
            if (mid.isNotEmpty()) api.close(roomId, session, listOf(mid), listOf(CallPlan.SCREEN))
            sync()
        }
    }

    /** Choose whose screen to see: only that one is received. */
    fun watch(email: String) {
        patch { it.copy(watching = email) }
        enqueue { sync() }
    }

    /** A DM's call: my yes or no to the recording. */
    fun consent(yes: Boolean) = command("call.consent") { put("yes", yes) }

    /** The live transcript of the room's calls, on or off for everyone in the room. */
    fun transcript(on: Boolean) = command("call.transcript") { put("on", on) }

    fun dismissLimit() = patch { it.copy(limit = false) }
    fun dismissNotice() = patch { it.copy(notice = null) }
    fun dismissError() = patch { if (it.phase == CallView.Phase.Idle) it.copy(error = null) else it }

    /** Silence a person for me only, or hear them again. */
    fun toggleSilence(email: String) {
        val on = email !in _view.value.silenced
        patch { it.copy(silenced = if (on) it.silenced + email else it.silenced - email) }
        loudness(email)
    }

    /** How loud I hear a person, 0 to [MAX_VOLUME]: now, and in the next calls on this device. */
    fun setVolume(email: String, volume: Double) {
        prefs.volumes = prefs.volumes + (email to volume.coerceIn(0.0, MAX_VOLUME))
        loudness(email)
    }

    fun volume(email: String): Double = prefs.volumes[email] ?: 1.0

    private fun loudness(email: String) {
        val volume = if (email in _view.value.silenced) 0.0 else volume(email)
        owners.filter { (_, o) -> o.email == email && !o.video }.keys.forEach { media.setRemoteVolume(it, volume) }
    }

    // ---- the negotiation ----

    private sealed interface Pushed {
        data class Mid(val mid: String) : Pushed
        data object Limit : Pushed
        data object None : Pushed
    }

    private fun enqueue(job: suspend () -> Unit) {
        val at = epoch
        scope.launch {
            queue.withLock {
                if (at != epoch) return@withLock
                try {
                    job()
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    if (at == epoch && _view.value.phase == CallView.Phase.In) patch { it.copy(error = CallError.Failed) }
                }
            }
        }
    }

    /** Publishes one of my tracks: offer → the SFU's answer. */
    private suspend fun push(name: String): Pushed {
        if (!media.addSender(name)) return Pushed.None
        val offer = media.offer()
        val mid = media.mid(name)
        val out = api.tracks(roomId, CallTracksBody(session, CallDescription("offer", offer), push = listOf(PushTrack(mid, name))))
        val answer = (out as? TracksResult.Ok)?.result?.sessionDescription
        if (answer == null) {
            media.rollback()
            media.removeSender(name)
            return if (out is TracksResult.Limit) Pushed.Limit else Pushed.None
        }
        media.setRemote(answer.type, CallPlan.withDtx(answer.sdp))
        media.limit(name)
        mids[name] = mid
        return Pushed.Mid(mid)
    }

    /** Receives what the others publish, and stops what they no longer do. */
    private suspend fun sync() {
        if (session.isEmpty()) return
        val view = _view.value
        val none = background || (view.watching == me && view.sharing)
        val screenFrom = CallPlan.screenFrom(peers, session, view.watching, none)
        val plan = CallPlan.planTracks(peers, session, pulled.keys, screenFrom, cams = !background)
        if (plan.drop.isNotEmpty()) {
            val gone = plan.drop.mapNotNull { pulled.remove(it) }
            for (mid in gone) {
                val owner = owners.remove(mid) ?: continue
                when {
                    owner.key.endsWith("/${CallPlan.SCREEN}") -> patch {
                        it.copy(screens = it.screens - owner.email, watching = if (it.watching == owner.email) "" else it.watching)
                    }
                    owner.key.endsWith("/${CallPlan.CAM}") -> patch { it.copy(cams = it.cams - owner.email) }
                }
            }
            // The SFU refuses to close a track its publisher already stopped: nothing is left to do.
            runCatching { api.close(roomId, session, gone) }
        }
        if (plan.pull.isEmpty()) return
        val out = api.tracks(roomId, CallTracksBody(session, pull = plan.pull.map { PullTrack(it.session, it.name) }))
        if (out !is TracksResult.Ok) return
        var failed = false
        out.result.tracks.orEmpty().forEachIndexed { i, track ->
            val want = plan.pull.getOrNull(i)
            val mid = track.mid
            if (want == null || mid.isNullOrEmpty() || track.errorCode != null) {
                failed = true
                return@forEachIndexed
            }
            pulled[want.key] = mid
            owners[mid] = Owner(peers.firstOrNull { it.session == want.session }?.email.orEmpty(), want.key)
        }
        if (out.result.tracks.orEmpty().size < plan.pull.size) failed = true
        val offer = out.result.sessionDescription
        if (out.result.requiresImmediateRenegotiation == true && offer != null) {
            media.setRemote(offer.type, offer.sdp)
            val answer = media.answer()
            api.answer(roomId, session, CallDescription("answer", answer))
        }
        if (failed) {
            retry?.cancel()
            val at = epoch
            retry = scope.launch {
                delay(timing.pullRetryMs)
                if (at == epoch) enqueue { sync() }
            }
        }
    }

    private fun events(at: Int) = object : CallMedia.Events {
        override fun onTrack(mid: String, video: CallVideo?) {
            scope.launch { if (at == epoch) received(mid, video) }
        }

        override fun onFailed() {
            scope.launch { if (at == epoch && _view.value.active) teardown(CallError.Failed) }
        }
    }

    private fun received(mid: String, video: CallVideo?) {
        val owner = owners[mid] ?: return
        if (video == null) {
            loudness(owner.email)
            return
        }
        if (owner.key.endsWith("/${CallPlan.CAM}")) patch { it.copy(cams = it.cams + (owner.email to video)) }
        else patch { it.copy(screens = it.screens + (owner.email to video)) }
    }

    // ---- the timers: who is speaking, the month's budget, the idle screen ----

    private fun startTimers(at: Int) {
        timers?.cancel()
        timers = scope.launch {
            var sinceUsage = 0L
            while (isActive && at == epoch) {
                delay(timing.speakMs)
                if (at != epoch) break
                val stats = runCatching { media.stats() }.getOrNull() ?: continue
                measure(stats)
                sinceUsage += timing.speakMs
                if (sinceUsage >= timing.usageMs) {
                    sinceUsage = 0
                    report(stats)
                }
            }
        }
    }

    private fun measure(stats: CallMedia.Stats) {
        val now = System.currentTimeMillis()
        for ((mid, level) in stats.levels) {
            val owner = owners[mid] ?: continue
            if (level > CallPlan.SPEAK_LEVEL && owner.email !in _view.value.silenced) heard[owner.email] = now
        }
        if (stats.mine > CallPlan.SPEAK_LEVEL && !_view.value.muted && me.isNotEmpty()) heard[me] = now
        val speaking = CallPlan.speaking(heard, now)
        val level = CallPlan.meter(stats.mine)
        if (speaking != _view.value.speaking || level != _view.value.level) patch { it.copy(speaking = speaking, level = level) }
    }

    /** The bytes received since the last report (the month's budget), and my screen standing still. */
    private fun report(stats: CallMedia.Stats) {
        if (stats.received > reported) command("call.usage") { put("bytes", stats.received - reported) }
        reported = stats.received
        val screenMid = mids[CallPlan.SCREEN]
        val sent = screenMid?.let { stats.sent[it] } ?: 0L
        idleReports = if (_view.value.sharing && sent - screenSent < timing.screenIdleBytes) idleReports + 1 else 0
        screenSent = sent
        if (idleReports >= timing.screenIdleReports) stopShare(CallNotice.Idle)
    }

    private fun command(method: String, build: kotlinx.serialization.json.JsonObjectBuilder.() -> Unit) {
        val params = buildJsonObject(build)
        scope.launch { runCatching { send(method, params) } }
    }

    /** This session leaves the call on the server; without the route, the room's socket says it. */
    private fun leaveServer(gone: String) {
        scope.launch {
            try {
                api.leave(roomId, gone)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                runCatching { send("call.leave", JsonObject(emptyMap())) }
            }
        }
    }

    private fun teardown(error: CallError?) {
        epoch++
        timers?.cancel()
        retry?.cancel()
        media.close()
        session = ""
        mids.clear()
        pulled.clear()
        owners.clear()
        heard.clear()
        reported = 0
        screenSent = 0
        idleReports = 0
        patch { CallView(error = error, others = it.others, peers = it.peers) }
    }

    companion object {
        /** Past 100% for a quiet microphone, as on the web. */
        const val MAX_VOLUME = 2.0
    }
}
