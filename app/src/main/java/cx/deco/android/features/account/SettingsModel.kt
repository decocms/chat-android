package cx.deco.android.features.account

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cx.deco.android.core.chat.ApiException
import cx.deco.android.core.chat.ChatApi
import cx.deco.android.core.chat.Grant
import cx.deco.android.core.chat.Login
import cx.deco.android.core.chat.Me
import cx.deco.android.core.chat.MeRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Configurações' data and writes (account.*, profile.handle, agents.connections,
 * sandboxes.credentials). iOS: the state and `save` of `SettingsView.swift`.
 * Every write says it worked ("Salvo") or why not, then refreshes /api/me.
 */
class SettingsModel(private val api: ChatApi, private val me: MeRepository) : ViewModel() {
    sealed interface Notice {
        data object Saved : Notice
        data object InvalidHandle : Notice
        data object NameTooLong : Notice
        data object BadImage : Notice
        data class Failed(val message: String) : Notice
    }

    data class State(
        val handle: String? = null,
        val isPublic: Boolean = false,
        /** null until /api/me says; on unless turned off. */
        val readReceipts: Boolean? = null,
        /** "Mostrar de onde envio minhas mensagens": null until /api/me says; off unless turned on. */
        val showMessageVia: Boolean? = null,
        /** null = loading. */
        val logins: List<Login>? = null,
        val loginsFailed: Boolean = false,
        val grants: List<Grant>? = null,
        val freestyle: Boolean? = null,
        /** A new photo's version, before /api/me catches up. */
        val photoVersion: Double? = null,
        /** A write on its way ("Esperando confirmação…"). */
        val saving: Boolean = false,
        val notice: Notice? = null,
    )

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    /** Who you are, live (/ws-me). */
    val account: StateFlow<MeRepository.State> = me.state

    init {
        load()
    }

    fun load() {
        viewModelScope.launch {
            val profile = async { optional { api.profile(account.value.me?.email ?: api.me().email) } }
            val grants = async { optional { api.grants() } }
            val freestyle = async { optional { api.freestyleConnected() } }
            loadLogins()
            val p = profile.await()
            val g = grants.await()
            val f = freestyle.await()
            // A write that landed while this loaded wins over what was read before it.
            _state.update {
                it.copy(
                    handle = it.handle ?: p?.handle,
                    isPublic = p?.public ?: it.isPublic,
                    grants = it.grants ?: g ?: emptyList(),
                    freestyle = it.freestyle ?: f ?: false,
                )
            }
        }
    }

    fun loadLogins() {
        viewModelScope.launch {
            _state.update { it.copy(loginsFailed = false) }
            val logins = optional { api.logins() }
            _state.update { if (logins == null) it.copy(loginsFailed = true) else it.copy(logins = logins, loginsFailed = false) }
        }
    }

    fun dismissNotice() = _state.update { it.copy(notice = null) }

    fun saveName(raw: String) {
        val name = raw.trim()
        if (name.length > AccountRules.NAME_MAX) return notice(Notice.NameTooLong)
        save { api.setName(name) }
    }

    fun saveHandle(raw: String) {
        val handle = AccountRules.normalizeHandle(raw) ?: return notice(Notice.InvalidHandle)
        save {
            // The network call outside `update`: its lambda reruns when the state changed meanwhile.
            val saved = api.setHandle(handle)
            _state.update { it.copy(handle = saved) }
        }
    }

    fun setPublic(on: Boolean) {
        val before = _state.value.isPublic
        _state.update { it.copy(isPublic = on) }
        save(onError = { _state.update { it.copy(isPublic = before) } }) {
            val saved = api.setProfilePublic(on).public
            _state.update { it.copy(isPublic = saved) }
        }
    }

    fun setReadReceipts(on: Boolean) {
        val before = _state.value.readReceipts
        _state.update { it.copy(readReceipts = on) }
        save(onError = { _state.update { it.copy(readReceipts = before) } }) {
            val saved = api.setReadReceipts(on)
            _state.update { it.copy(readReceipts = saved) }
        }
    }

    fun setShowMessageVia(on: Boolean) {
        val before = _state.value.showMessageVia
        _state.update { it.copy(showMessageVia = on) }
        save(onError = { _state.update { it.copy(showMessageVia = before) } }) {
            val saved = api.setShowMessageVia(on)
            _state.update { it.copy(showMessageVia = saved) }
        }
    }

    /** [jpeg] already squared and under 1 MB (null = the image could not be read). */
    fun uploadPhoto(jpeg: ByteArray?) {
        if (jpeg == null) return notice(Notice.BadImage)
        save {
            val version = api.setAvatar(jpeg)
            _state.update { it.copy(photoVersion = version) }
        }
    }

    fun revoke(grant: Grant) {
        save(refresh = false) {
            api.revoke(listOf(grant.id))
            _state.update { s -> s.copy(grants = s.grants?.filterNot { it.id == grant.id }) }
        }
    }

    fun saveFreestyleKey(key: String?) {
        save(refresh = false) {
            api.setFreestyleKey(key?.trim())
            _state.update { it.copy(freestyle = key != null) }
        }
    }

    fun saveClaudeToken(token: String) {
        save(refresh = false) { api.setClaudeToken(token.trim()) }
    }

    /**
     * account.signout-all: ends every session on the server (web cookies and the
     * apps' tokens, decocms/chat#709 takes this app's Bearer), then [signOutHere]
     * clears this device. A 401 means this device's session had already ended
     * (signed out elsewhere): it signs out here too. Any other refusal keeps you
     * signed in here and says why.
     */
    fun signOutAll(signOutHere: () -> Unit) {
        viewModelScope.launch {
            _state.update { it.copy(saving = true, notice = null) }
            try {
                api.logoutAll()
                _state.update { it.copy(saving = false) }
                signOutHere()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (e is ApiException && e.status == 401) {
                    _state.update { it.copy(saving = false) }
                    signOutHere()
                } else {
                    _state.update { it.copy(saving = false, notice = Notice.Failed(e.message ?: e.toString())) }
                }
            }
        }
    }

    /** The account's read receipts: the local choice while one is on its way, else /api/me's. */
    fun readReceipts(me: Me?): Boolean = _state.value.readReceipts ?: me?.readReceipts ?: true

    /** Whether your messages say where you sent them from: the local choice while one is on its way, else /api/me's. */
    fun showMessageVia(me: Me?): Boolean = _state.value.showMessageVia ?: me?.showMessageVia ?: false

    private fun notice(notice: Notice) = _state.update { it.copy(notice = notice) }

    private fun save(refresh: Boolean = true, onError: () -> Unit = {}, write: suspend () -> Unit) {
        viewModelScope.launch {
            _state.update { it.copy(saving = true, notice = null) }
            try {
                write()
                _state.update { it.copy(saving = false, notice = Notice.Saved) }
                if (refresh) me.load()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                onError()
                _state.update { it.copy(saving = false, notice = Notice.Failed(e.message ?: e.toString())) }
            }
        }
    }

    private inline fun <T> optional(block: () -> T): T? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }
}
