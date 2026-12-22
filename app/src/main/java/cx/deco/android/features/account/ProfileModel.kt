package cx.deco.android.features.account

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cx.deco.android.core.chat.ApiException
import cx.deco.android.core.chat.ChatApi
import cx.deco.android.core.chat.Profile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * A person's profile (`/auth/profile/<who>`, profile.page / profile.person-card).
 * [who] is an email (someone you share a room with) or a handle; [self] = your
 * email, used when [who] is null.
 */
class ProfileModel(private val api: ChatApi, private val who: String?, private val self: suspend () -> String) : ViewModel() {
    sealed interface State {
        data object Loading : State
        data class Loaded(val profile: Profile, val who: String) : State
        /** 404: no such profile, or not public and you share no room. */
        data object Missing : State
        /** Did not load: "Não deu para carregar o perfil." (the reason only in the log). */
        data object Failed : State
    }

    private val _state = MutableStateFlow<State>(State.Loading)
    val state: StateFlow<State> = _state.asStateFlow()

    init {
        load()
    }

    fun load() {
        _state.value = State.Loading
        viewModelScope.launch {
            _state.value = try {
                val target = who?.takeIf { it.isNotBlank() } ?: self()
                State.Loaded(api.profile(target), target)
            } catch (e: CancellationException) {
                throw e
            } catch (e: ApiException) {
                // "Não deu para carregar o perfil." on screen; the reason only in the log.
                if (e.status == 404) State.Missing else State.Failed.also { cx.deco.android.features.chat.Warnings.log("profile", e) }
            } catch (e: Exception) {
                cx.deco.android.features.chat.Warnings.log("profile", e)
                State.Failed
            }
        }
    }
}
