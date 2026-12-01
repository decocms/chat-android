package cx.deco.android.features.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cx.deco.android.core.chat.ChatApi
import cx.deco.android.core.chat.MeRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Home's data. iOS: `App/Features/Home/HomeModel.swift`. The rooms and who you
 * are come from [MeRepository] (cached, live over /ws-me); this model only
 * asks it to refresh and fetches your handle.
 */
class HomeModel(private val me: MeRepository, private val api: ChatApi) : ViewModel() {
    val state: StateFlow<MeRepository.State> = me.state

    private val _handle = MutableStateFlow<String?>(null)
    val handle: StateFlow<String?> = _handle.asStateFlow()

    init {
        load()
    }

    fun load() {
        viewModelScope.launch {
            me.load()
            val email = me.state.value.me?.email ?: return@launch
            // The handle is an extra: the card shows without it.
            _handle.value = try {
                api.profile(email).handle
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                _handle.value
            }
        }
    }
}
