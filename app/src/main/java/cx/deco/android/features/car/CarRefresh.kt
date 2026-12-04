package cx.deco.android.features.car

import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/**
 * "Something changed" for Android Auto's list ([CarHomeScreen]): a push arrived (DeviceAlerts.pushed),
 * your car reply went out (CarReplyWorker). The screen loads again, at most once per
 * [CarHomeScreen.THROTTLE_MS]; nobody listening (no car) costs nothing.
 */
object CarRefresh {
    private val _pokes = MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    val pokes: SharedFlow<Unit> = _pokes.asSharedFlow()

    fun poke() {
        _pokes.tryEmit(Unit)
    }
}
