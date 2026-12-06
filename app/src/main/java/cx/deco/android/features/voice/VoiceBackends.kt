package cx.deco.android.features.voice

import android.content.res.Resources
import cx.deco.android.R
import cx.deco.android.core.AppContainer
import cx.deco.android.core.chat.MAIN_THREAD
import cx.deco.android.core.chat.RoomSession
import cx.deco.android.core.chat.RoomState
import cx.deco.android.core.chat.RouteSuggestion
import cx.deco.android.features.agents.Agents
import cx.deco.android.features.car.PromptRoute
import cx.deco.android.features.files.RoomUploads
import cx.deco.android.features.home.homeRooms
import cx.deco.android.features.home.roomTitle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The voice's server side on the app's container. Routing is Android Auto's "Novo prompt…" ([PromptRoute]: the ask
 * router, else the newest room). The room it writes to gets the voice's own socket for the whole session, like the
 * call's (features/call CallHub): the session outlives the room screen and the app's foreground (VoiceService keeps
 * it), so it can't borrow the room screen's. [active] = online.
 */
class AppVoiceBackend(
    private val container: AppContainer,
    private val scope: CoroutineScope,
    private val active: Flow<Boolean>,
    /** "Você": the self-DM's name. */
    private val you: String,
) : VoiceBackend {
    private val sessions = mutableMapOf<String, RoomSession>()

    override suspend fun route(text: String): VoiceDest? {
        if (container.me.state.value.me == null) {
            try {
                container.me.load()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
            }
        }
        val me = container.me.state.value.me
        val suggestion: RouteSuggestion? = try {
            withTimeoutOrNull(ROUTE_TIMEOUT_MS) { container.api.route(text) }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
        val target = PromptRoute.of(suggestion, me) ?: return null
        val pick = suggestion?.pick?.takeIf { target.routed }
        val book = me?.books?.firstOrNull { it.id == target.key.room }
        val room = pick?.bookTitle?.takeIf { it.isNotBlank() } ?: book?.let { roomTitle(it, me, you) } ?: ""
        val thread = pick?.epicTitle?.takeIf { it.isNotBlank() && target.key.thread != MAIN_THREAD }
        return VoiceDest(target.key.room, target.key.thread, listOfNotNull(room.ifBlank { null }, thread).joinToString(" · "), routed = target.routed)
    }

    override suspend fun post(dest: VoiceDest, text: String, clientId: String, files: List<String>): Long? =
        container.api.post(dest.room, text, dest.thread, clientId = clientId, routed = dest.routed, files = files, via = VIA)

    override suspend fun upload(room: String, file: VoiceFile): String =
        RoomUploads.upload(container.api, room, RoomUploads.Picked(file.name, file.type, file.bytes)).id

    /**
     * The picker's list (voice.route): your agents in the room the voice was opened in (a message that starts with
     * the agent's @name), that room's recent threads, then your newest rooms.
     */
    suspend fun picks(context: VoiceDest?): List<VoicePick> {
        val me = container.me.state.value.me
        val out = mutableListOf<VoicePick>()
        if (context != null) {
            val state = room(context.room, context.thread).value
            val agents = try {
                Agents.mine(container.api.agentsRoom(context.room), me?.email)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                emptyList()
            }
            agents.filter { it.on }.forEach { agent ->
                out += VoicePick(VoicePick.Kind.Agent, agent.name, context.title, context.copy(title = "@${agent.name} · ${context.title}", agent = agent.name, routed = false))
            }
            val book = me?.books?.firstOrNull { it.id == context.room }
            val roomName = book?.let { roomTitle(it, me, you) } ?: context.title
            state.epics.filter { !it.archived && !it.done && it.title.isNotBlank() && it.id != context.thread }
                .sortedByDescending { it.created }.take(PICK_THREADS)
                .forEach { out += VoicePick(VoicePick.Kind.Thread, it.title, roomName, VoiceDest(context.room, it.id, "$roomName · ${it.title}")) }
        }
        homeRooms(me).filter { it.id != context?.room }.take(PICK_ROOMS).forEach { room ->
            val name = roomTitle(room, me, you).ifBlank { room.title }
            out += VoicePick(VoicePick.Kind.Room, name, null, VoiceDest(room.id, MAIN_THREAD, name))
        }
        return out
    }

    /** [VoiceGate]: the room's agents and your fresh acks (you = the room's `me`, else your account's email). */
    override suspend fun listening(dest: VoiceDest): Boolean? {
        val agents = container.api.agentsRoom(dest.room)
        val state = room(dest.room, dest.thread).value
        val me = state.me ?: container.me.state.value.me?.email ?: return null
        return VoiceGate.of(agents, state, me) == VoiceGate.Ready
    }

    override fun room(roomId: String, thread: String): StateFlow<RoomState> =
        sessions.getOrPut(roomId) {
            container.roomSession(roomId, thread, scope).also { it.start(active) }
        }.state

    override fun anyRoom(): String? = homeRooms(container.me.state.value.me).firstOrNull()?.id

    /**
     * The names of [roomId]'s people for Whisper's prompt, those online first, at most [VoiceCheck.MAX_NAMES]. Never the
     * list of every room: Whisper repeats a long prompt back on a quiet recording, and it was posted as you.
     */
    override fun names(roomId: String): List<String> {
        val state = sessions[roomId]?.state?.value ?: return emptyList()
        return (state.online + state.members).distinct()
            .filter { it != state.me }
            .mapNotNull { state.names[it]?.takeIf { name -> name.isNotBlank() } }
            .distinct()
            .take(VoiceCheck.MAX_NAMES)
    }

    fun stop() {
        sessions.values.forEach { it.stop() }
        sessions.clear()
    }

    private companion object {
        const val VIA = "voice"
        const val ROUTE_TIMEOUT_MS = 20_000L
        const val PICK_THREADS = 6
        const val PICK_ROOMS = 8
    }
}

/** One row of the destination picker. */
data class VoicePick(val kind: Kind, val label: String, val detail: String?, val dest: VoiceDest) {
    enum class Kind { Agent, Thread, Room }
}

/** [VoicePhrases] from the app's strings (pt-BR or en, the app's language). */
fun voicePhrases(resources: Resources): VoicePhrases = VoicePhrases(
    destination = { resources.getString(R.string.voice_say_destination, it) },
    started = resources.getString(R.string.voice_say_started),
    notListening = resources.getString(R.string.voice_say_not_listening),
    noAgent = { resources.getString(R.string.voice_say_no_agent, it) },
    sendFailed = resources.getString(R.string.voice_say_send_failed),
    noRoom = resources.getString(R.string.voice_say_no_room),
    cancelled = resources.getString(R.string.voice_say_cancelled),
    offer = resources.getString(R.string.voice_say_offer),
    words = VoiceText.Words(
        code = resources.getString(R.string.voice_say_code),
        table = { resources.getQuantityString(R.plurals.voice_say_table, it, it) },
        options = { resources.getString(R.string.voice_say_options, it) },
        or = resources.getString(R.string.voice_say_or),
        done = resources.getString(R.string.voice_say_done),
        blocked = { resources.getString(R.string.voice_say_blocked, it) },
    ),
)
