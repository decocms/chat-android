package cx.deco.android.features.home

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cx.deco.android.core.chat.ChatApi
import cx.deco.android.core.chat.Me
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/** Home's data. iOS: `App/Features/Home/HomeModel.swift` (here only `/api/me` so far). */
class HomeModel(private val api: ChatApi) : ViewModel() {
    sealed interface State {
        data object Loading : State
        data class Loaded(val me: Me, val handle: String?, val photo: Bitmap?) : State
        data class Failed(val message: String) : State
    }

    private val _state = MutableStateFlow<State>(State.Loading)
    val state: StateFlow<State> = _state

    init {
        load()
    }

    fun load() {
        _state.value = State.Loading
        viewModelScope.launch {
            _state.value = try {
                val me = api.me()
                // Handle and photo are extras: the card shows without them.
                val handle = optional { api.profile(me.email).handle }
                val photo = me.avatar?.let { v -> optional { api.avatar(me.email, v).let { BitmapFactory.decodeByteArray(it, 0, it.size) } } }
                State.Loaded(me, handle, photo)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                State.Failed(e.message ?: e.toString())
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
