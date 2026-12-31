package cx.deco.android.features.agents

import cx.deco.android.R
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cx.deco.android.core.chat.AgentsRoom
import cx.deco.android.core.chat.ApiException
import cx.deco.android.core.chat.ChatApi
import cx.deco.android.core.chat.RoomAgentsReads
import cx.deco.android.core.chat.SandboxCard
import cx.deco.android.core.chat.SandboxList
import cx.deco.android.core.chat.StudioProject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** A refused action: the HTTP status (0 = no answer) and the server's words. */
/** A failure of [action] ("Não deu para <ação>."), with the server's [status] (409: the name is taken). */
data class Failure(val status: Int, @param:androidx.annotation.StringRes val action: Int)

/** The raw reason goes to the log only (warnings pass 2): the screen says [action]'s words ([failureText]). */
private fun Throwable.failure(@androidx.annotation.StringRes action: Int): Failure {
    cx.deco.android.features.chat.Warnings.log("agents", this)
    return Failure((this as? ApiException)?.status ?: 0, cx.deco.android.features.chat.Warnings.text(this, action))
}

/**
 * The ✻ pane's REST side (agents.*): `GET /api/books/:id/agents`, refetched
 * when /ws-me says this room's agents changed, and the switches. iOS: the
 * `load` / `run` of `AgentsPane`.
 */
class AgentsModel(
    private val api: ChatApi,
    private val roomId: String,
    /** You in this room (the room state's `me`); null until the socket says. */
    private val me: () -> String?,
    changes: Flow<String>? = null,
) : ViewModel() {
    data class State(
        val room: AgentsRoom? = null,
        val loading: Boolean = true,
        /** The list didn't load (the last good one stays). */
        val loadError: Failure? = null,
        /** An action was refused. */
        val error: Failure? = null,
        /** Rows with an action on the way (their switch waits). */
        val busy: Set<String> = emptySet(),
        /** The setup card was up and an agent of yours just connected: "✓ Seu agent conectou". */
        val justConnected: Boolean = false,
        /** "Adicionar agent": the button on its way. Here, not in the sheet, so a rotation or a closed sheet keeps it. */
        val adding: Adding? = null,
        /** The computer the last add failed on, and why. */
        val addFailed: AddFailed? = null,
        /** The agent just added: the sheet closes on it. */
        val added: String? = null,
    )

    data class Adding(val machine: String, val kind: String)

    data class AddFailed(val machine: String, val error: Agents.AddError)

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()
    private var waited = false

    init {
        if (changes != null) viewModelScope.launch { RoomAgentsReads.notices(changes, roomId).collect { load() } }
    }

    fun load() {
        viewModelScope.launch { refresh() }
    }

    suspend fun refresh() {
        try {
            val room = api.agentsRoom(roomId)
            val has = Agents.hasAgent(room, me())
            val connected = has && waited
            if (!has) waited = true
            _state.update { it.copy(room = room, loading = false, loadError = null, justConnected = it.justConnected || connected) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _state.update { it.copy(loading = false, loadError = e.failure(R.string.agents_read_failed)) }
        }
    }

    /** "Ligar / Desligar agent" (agents.toggle). */
    fun setClaude(on: Boolean) = act(TOGGLE, if (on) R.string.agents_turn_on_failed else R.string.agents_turn_off_failed) {
        val now = api.setClaude(roomId, on)
        _state.update { s -> s.copy(room = s.room?.copy(claudeOn = now)) }
    }

    /** One agent's delivery here (agents.personas). */
    fun setDelivery(row: Agents.Mine, on: Boolean) {
        val switch = row.switch ?: return
        act(row.key, if (on) R.string.agents_turn_on_failed else R.string.agents_turn_off_failed) { api.setDelivery(roomId, on, persona = switch.persona, machine = switch.machine, agent = switch.agent) }
    }

    /**
     * agents.status "Tentar de novo" (decocms/chat#1616): turns the agent off and on again, a new launch (the server
     * sets its relaunches back to 0). No new endpoint; the switch ends on, as its person left it.
     */
    fun retry(row: Agents.Mine) {
        val switch = row.switch ?: return
        act(row.key, R.string.agents_turn_on_failed) {
            // Always ask for "on" at the end, also when "off" was refused: a retry never leaves it off.
            try {
                api.setDelivery(roomId, false, persona = switch.persona, machine = switch.machine, agent = switch.agent)
            } finally {
                api.setDelivery(roomId, true, persona = switch.persona, machine = switch.machine, agent = switch.agent)
            }
        }
    }

    /** Renames one of your agents: a room agent (decocms/chat#717) or, on an older server, a persona. */
    fun rename(row: Agents.Mine, name: String, done: () -> Unit) {
        val id = row.persona ?: return
        act(row.key, R.string.agents_rename_failed) {
            if (row.roomAgent) api.renameRoomAgent(roomId, id, name.trim()) else api.renamePersona(id, name.trim())
            done()
        }
    }

    fun remove(row: Agents.Mine) {
        val id = row.persona ?: return
        act(row.key, R.string.agents_remove_failed) { if (row.roomAgent) api.removeRoomAgent(roomId, id) else api.deletePersona(id) }
    }

    /**
     * agents.add-dialog: one tap adds that agent on that computer, on in this room, with the next free name
     * ([Agents.addWithFreeName]; `POST /api/books/:id/room-agents`).
     */
    fun addOnComputer(machine: String, kind: String, taken: Set<String>) {
        if (_state.value.adding != null) return
        _state.update { it.copy(adding = Adding(machine, kind), addFailed = null, added = null) }
        viewModelScope.launch {
            try {
                val name = Agents.addWithFreeName(kind, taken) { api.addRoomAgent(roomId, machine, kind, it).name }
                _state.update { it.copy(adding = null, added = name) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val failure = e.failure(R.string.agents_add_failed)
                _state.update { it.copy(adding = null, addFailed = AddFailed(machine, Agents.addError(failure.status))) }
            }
            refresh()
        }
    }

    /** The sheet opens, or its way changes: what the last add said goes away. */
    fun clearAdd() = _state.update { it.copy(addFailed = null, added = null) }

    fun clearError() = _state.update { it.copy(error = null) }

    private fun act(key: String, @androidx.annotation.StringRes action: Int, block: suspend () -> Unit) {
        if (key in _state.value.busy) return
        _state.update { it.copy(busy = it.busy + key, error = null) }
        viewModelScope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(error = e.failure(action)) }
            } finally {
                _state.update { it.copy(busy = it.busy - key) }
            }
            // The server's copy wins over anything assumed here.
            refresh()
        }
    }

    companion object {
        const val TOGGLE = "toggle"
    }
}

/**
 * Agents na nuvem (sandboxes.*): your machines in this room and the deco
 * Studio agent. iOS: `SandboxesPane`'s `load` / `run`.
 */
class SandboxesModel(
    private val api: ChatApi,
    private val roomId: String,
    changes: Flow<String>? = null,
) : ViewModel() {
    data class State(
        val list: SandboxList? = null,
        val loading: Boolean = true,
        /** The list didn't load (the last good one stays). */
        val loadError: Failure? = null,
        /** An action was refused. */
        val error: Failure? = null,
        val busy: Set<String> = emptySet(),
        /** Projects per Studio organization, as loaded. */
        val projects: Map<String, List<StudioProject>> = emptyMap(),
        val projectsFailed: Set<String> = emptySet(),
        /** A log to show: "Ver log", or what "Rodar setup" answered. */
        val log: String? = null,
    )

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    init {
        if (changes != null) viewModelScope.launch { RoomAgentsReads.notices(changes, roomId).collect { load() } }
    }

    fun load() {
        viewModelScope.launch { refresh() }
    }

    suspend fun refresh() {
        try {
            val list = api.sandboxes(roomId)
            _state.update { it.copy(list = list, loading = false, loadError = null) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _state.update { it.copy(loading = false, loadError = e.failure(R.string.sandboxes_read_failed)) }
        }
    }

    /** Pausar / Ligar (sandboxes.power). */
    fun power(card: SandboxCard) = act(card.id, if (card.running) R.string.sandboxes_pause_failed else R.string.sandboxes_start_failed) { api.sandboxPower(card.id, if (card.running) "pause" else "start") }

    /** Rodar setup: its log comes back and shows. */
    fun setup(card: SandboxCard) = act(card.id, R.string.sandboxes_setup_failed) {
        val r = api.sandboxSetup(card.id)
        _state.update { it.copy(log = listOfNotNull(r.log.takeIf { l -> l.isNotBlank() }, r.error).joinToString("\n")) }
    }

    fun remove(card: SandboxCard) = act(card.id, R.string.sandboxes_remove_failed) { api.deleteSandbox(card.id) }

    /** Criar sandbox (sandboxes.create). */
    fun create(name: String, done: () -> Unit = {}) = act(CREATE, R.string.sandboxes_create_failed) { api.createSandbox(roomId, name.trim().ifBlank { null }); done() }

    /** Criar agent do Studio: [project] null = the organization's agent (sandboxes.studio-agent). */
    fun createStudio(org: String, project: String?) = act(STUDIO, R.string.sandboxes_create_failed) { api.createSandbox(roomId, studioOrg = org, studioProject = project) }

    fun loadProjects(org: String) {
        if (org in _state.value.projects) return
        viewModelScope.launch {
            try {
                val projects = api.studioProjects(org)
                _state.update { it.copy(projects = it.projects + (org to projects), projectsFailed = it.projectsFailed - org) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                _state.update { it.copy(projectsFailed = it.projectsFailed + org) }
            }
        }
    }

    fun showLog(text: String?) = _state.update { it.copy(log = text) }

    fun clearError() = _state.update { it.copy(error = null) }

    private fun act(key: String, @androidx.annotation.StringRes action: Int, block: suspend () -> Unit) {
        if (key in _state.value.busy) return
        _state.update { it.copy(busy = it.busy + key, error = null) }
        viewModelScope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(error = e.failure(action)) }
            } finally {
                _state.update { it.copy(busy = it.busy - key) }
            }
            refresh()
        }
    }

    companion object {
        const val CREATE = "create"
        const val STUDIO = "studio"
    }
}
