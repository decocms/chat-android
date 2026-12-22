package cx.deco.android.features.account

import androidx.lifecycle.ViewModel
import cx.deco.android.R
import androidx.lifecycle.viewModelScope
import cx.deco.android.core.chat.ApiException
import cx.deco.android.core.chat.ChatApi
import cx.deco.android.core.chat.Grant
import cx.deco.android.core.chat.Login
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
        /** "Não deu para <ação>." ([text]); the raw reason only in the log. */
        data class Failed(@param:androidx.annotation.StringRes val text: Int) : Notice
    }

    data class State(
        val handle: String? = null,
        val isPublic: Boolean = false,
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
        /** account.auto-approve: the switch while its write goes (null: /api/me's), and whether the last one failed. */
        val autoApprove: Boolean? = null,
        val autoApproveBusy: Boolean = false,
        val autoApproveFailed: Boolean = false,
        /** account.settings: the level being saved (web `notificationLevelPending`), and whether the last one failed. */
        val levelPending: String? = null,
        val levelFailed: Boolean = false,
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

    /**
     * account.auto-approve (web AutoApproveSetting.svelte): the switch moves at once; the saved value wins, and a failure
     * puts it back and says "Não deu para salvar. Tente de novo.".
     */
    fun setAutoApprove(on: Boolean) {
        if (_state.value.autoApproveBusy) return
        _state.update { it.copy(autoApprove = on, autoApproveBusy = true, autoApproveFailed = false) }
        viewModelScope.launch {
            val saved = optional { api.setAutoApprove(on) }
            if (saved != null) me.update { it.copy(autoApprove = saved) }
            _state.update { it.copy(autoApprove = null, autoApproveBusy = false, autoApproveFailed = saved == null) }
        }
    }

    /** account.settings (web account/session.ts `setNotificationLevel`): one write at a time; the saved level goes to /api/me's copy. */
    fun setNotificationLevel(level: String) {
        val current = _state.value
        if (current.levelPending != null || account.value.me?.notificationLevel == level) return
        _state.update { it.copy(levelPending = level, levelFailed = false) }
        viewModelScope.launch {
            val saved = optional { api.setNotificationLevel(level) }
            if (saved != null) me.update { it.copy(notificationLevel = saved) }
            _state.update { it.copy(levelPending = null, levelFailed = saved == null) }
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
                    cx.deco.android.features.chat.Warnings.log("logout all", e)
                    _state.update { it.copy(saving = false, notice = Notice.Failed(R.string.settings_signout_all_failed)) }
                }
            }
        }
    }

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
                cx.deco.android.features.chat.Warnings.log("settings", e)
                _state.update { it.copy(saving = false, notice = Notice.Failed(cx.deco.android.features.chat.Warnings.text(e, R.string.settings_save_failed))) }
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
