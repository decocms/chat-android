package cx.deco.android.core

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Whether the device has a network with internet (system.offline-reconnect).
 * Drives the "Sem conexão" banner, and the sockets: they stop while offline
 * and reconnect the moment a network is back, instead of waiting out the
 * backoff (up to 30 s).
 */
object Connectivity {
    private val _online = MutableStateFlow(true)
    val online: StateFlow<Boolean> = _online.asStateFlow()

    /**
     * How many room screens are open. A room says it is offline itself, with its connection chip (ds-aviso); outside a
     * room the app's frame says it (designsystem/OfflineFrame), so the two never show together.
     */
    val roomsOnScreen = MutableStateFlow(0)

    private val _reconnects = MutableStateFlow(0)

    /**
     * How many times /ws-me came back after a drop: a room icon that failed for a reason that may pass loads again on
     * the next one (core/ui RoomIcon, deco.chat thread 13af137f).
     */
    val reconnects: StateFlow<Int> = _reconnects.asStateFlow()

    fun reconnected() {
        _reconnects.value += 1
    }

    /** Call once from Application.onCreate. */
    fun install(context: Context) {
        val manager = context.getSystemService(ConnectivityManager::class.java) ?: return
        _online.value = manager.activeNetwork?.let(manager::getNetworkCapabilities)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
        manager.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) { _online.value = true }
            override fun onLost(network: Network) { _online.value = false }
            override fun onUnavailable() { _online.value = false }
        })
    }
}
