package cx.deco.android.features.welcome

import android.content.Context
import androidx.core.content.edit
import cx.deco.android.core.chat.AgentsRoom
import cx.deco.android.core.chat.ChatApi
import cx.deco.android.core.chat.ChatJson
import cx.deco.android.core.chat.Grant
import cx.deco.android.core.chat.MAIN_THREAD
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout

/** What the welcome keeps on this device: its progress per person (web localStorage `vb:welcome:<email>`). */
interface WelcomeStore {
    fun read(key: String): String?
    fun write(key: String, value: String)
}

class PrefsWelcomeStore(context: Context) : WelcomeStore {
    private val prefs = context.applicationContext.getSharedPreferences("welcome", Context.MODE_PRIVATE)
    override fun read(key: String): String? = prefs.getString(key, null)
    override fun write(key: String, value: String) = prefs.edit { putString(key, value) }
}

/** The server calls the welcome makes (the real one is [ChatApi]; tests a fake). */
interface WelcomeServer {
    suspend fun smartInbox(): String
    suspend fun agentsRoom(roomId: String): AgentsRoom
    suspend fun grants(): List<Grant>
    suspend fun addAgent(roomId: String, machine: String, kind: String): String?
    suspend fun turnOn(roomId: String, agent: String)
    suspend fun post(roomId: String, text: String)
}

class ApiWelcomeServer(private val api: ChatApi) : WelcomeServer {
    override suspend fun smartInbox() = api.smartInbox()
    override suspend fun agentsRoom(roomId: String) = api.agentsRoom(roomId)
    override suspend fun grants() = api.grants()
    override suspend fun addAgent(roomId: String, machine: String, kind: String) = api.addRoomAgent(roomId, machine, kind, null).name
    override suspend fun turnOn(roomId: String, agent: String) = api.setDelivery(roomId, true, agent = agent)
    override suspend fun post(roomId: String, text: String) = api.post(roomId, text, MAIN_THREAD)
}

/**
 * The welcome conversation's state (decocms/chat web/features/welcome/session.ts): what you did, kept on this device,
 * and what the server says, read every few seconds while the guide waits for your agent.
 */
class WelcomeSession(
    private val email: String,
    private val store: WelcomeStore,
    private val server: WelcomeServer,
    private val scope: CoroutineScope,
    private val now: () -> Long = System::currentTimeMillis,
) {
    data class Snapshot(
        val progress: WelcomeModel.Progress,
        val live: WelcomeModel.Live,
        /** "Conectar" on a computer is on its way, or failed: idle, busy or failed. */
        val connecting: String = "idle",
    )

    private val key = WelcomeModel.progressKey(email)
    private val _state = MutableStateFlow(
        Snapshot(
            runCatching { store.read(key)?.let { ChatJson.decodeFromString<WelcomeModel.Progress>(it) } }.getOrNull() ?: WelcomeModel.Progress(),
            WelcomeModel.NO_LIVE,
        ),
    )
    val state: StateFlow<Snapshot> = _state.asStateFlow()

    private var agents: AgentsRoom? = null
    private var grants: List<Grant> = emptyList()
    private var inbox: String? = null

    private fun relive() = _state.update { s ->
        s.copy(live = WelcomeModel.liveOf(s.progress.pick, s.progress.pickedAt, agents, grants, now()))
    }

    private fun save(progress: WelcomeModel.Progress) {
        _state.update { it.copy(progress = progress) }
        runCatching { store.write(key, ChatJson.encodeToString(WelcomeModel.Progress.serializer(), progress)) }
        relive()
    }

    suspend fun read() {
        val room = inbox ?: server.smartInbox().also { inbox = it }
        agents = server.agentsRoom(room)
        grants = server.grants()
        relive()
    }

    fun pick(agent: String) = save(_state.value.progress.copy(pick = agent, pickedAt = now(), skipped = false))

    /**
     * "Conectar depois", on the picker or while waiting (the AI you picked stays picked, so the later connect opens on
     * it): the guide goes on to the rooms and the last step; the first run is over when you land in a room.
     */
    fun skip() = save(_state.value.progress.copy(skipped = true))

    /** One tap: your computer's app opens the picked agent in your Inbox room. */
    suspend fun connect() {
        val s = _state.value
        val pick = s.progress.pick ?: return
        val machine = s.live.machine ?: return
        val room = inbox ?: return
        _state.update { it.copy(connecting = "busy") }
        try {
            server.addAgent(room, machine.id, pick)
            read()
            _state.update { it.copy(connecting = "idle") }
        } catch (_: Exception) {
            _state.update { it.copy(connecting = "failed") }
        }
    }

    fun created(room: WelcomeModel.RoomRef) = save(_state.value.progress.copy(created = room))

    /**
     * The last step: you made or picked a room, the first run is over and the welcome turns into that room. With your
     * agent online it gets a seat there that is on and your request ([kickoff], posted as you); the room shows how that
     * went ([WelcomeLanding]).
     */
    fun land(room: WelcomeModel.RoomRef, made: Boolean, idea: String, kickoff: ((String) -> String)?) {
        val (progress, live) = _state.value.let { it.progress to it.live }
        save(progress.copy(landed = room, finished = true))
        val kind = progress.pick
        val online = live.online
        val agent = if (kind != null && online != null && kickoff != null) WelcomeLanding.Agent(kind, online, "calling", 0) else null
        WelcomeLanding.set(WelcomeLanding.Landing(room.id, room.title, made, idea, now(), agent))
        if (agent == null || kickoff == null || kind == null) return
        scope.launch {
            try {
                withTimeout(20_000) {
                    // Your agent's seat in the room: on if it is off; made on a computer whose app can open it; else none.
                    val here = server.agentsRoom(room.id)
                    val seat = here.mine.orEmpty().firstOrNull { it.kind == kind }
                    var name = seat?.name ?: agent.name
                    var reach = seat != null
                    if (seat != null && !seat.on) {
                        server.turnOn(room.id, seat.id)
                    } else if (seat == null && live.machine != null) {
                        name = server.addAgent(room.id, live.machine.id, kind) ?: name
                        reach = true
                    }
                    server.post(room.id, kickoff(name))
                    WelcomeLanding.settle(room.id) { it.copy(name = name, status = if (reach) "called" else "away", sentAt = now()) }
                }
            } catch (_: Exception) {
                WelcomeLanding.settle(room.id) { it.copy(status = "failed") }
            }
        }
    }

    /** Read the server now and every [every] ms until your agent is online. */
    fun watch(every: Long = POLL_MS): Job = scope.launch {
        while (isActive) {
            runCatching { read() }
            if (_state.value.live.online != null) break
            delay(every)
        }
    }

    companion object {
        const val POLL_MS = 3_000L
    }
}

/**
 * The welcome's end (decocms/chat web/features/welcome/landing.ts): what the room you landed in shows while you arrive
 * (your agent called there, or @chat's welcome when you skipped it) and a card to bring people in. Only for the visit
 * that landed.
 */
object WelcomeLanding {
    /** calling, called, away (no computer of yours can open your agent there now) or failed. */
    data class Agent(val kind: String, val name: String, val status: String, val sentAt: Long)

    data class Landing(
        val room: String,
        val title: String,
        val made: Boolean,
        val idea: String,
        val at: Long,
        val agent: Agent?,
        val doc: Boolean = false,
        val closed: Boolean = false,
    )

    /** How long the room waits for your agent's answer before it says your agent is reading the room. */
    const val READING_AFTER_MS = 20_000L

    private val _current = MutableStateFlow<Landing?>(null)
    val current: StateFlow<Landing?> = _current.asStateFlow()

    fun set(landing: Landing?) { _current.value = landing }

    fun update(room: String, change: (Landing) -> Landing) = _current.update { l -> if (l != null && l.room == room) change(l) else l }

    fun settle(room: String, change: (Agent) -> Agent) = update(room) { l -> l.agent?.let { l.copy(agent = change(it)) } ?: l }
}
