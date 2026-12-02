package cx.deco.android.core.auth

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import cx.deco.android.core.AppForeground
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.first

/**
 * [ExchangeGate] on Android: in front = [AppForeground.visible]; network =
 * the default network as this app sees it. `activeNetwork` is null while
 * Android blocks the app (background network restrictions, Doze, Data Saver),
 * and the default-network callback hears when that changes
 * (`onBlockedStatusChanged`), so the exchange goes out as soon as it can.
 */
class AndroidExchangeGate(context: Context) : ExchangeGate {
    private val manager = context.applicationContext.getSystemService(ConnectivityManager::class.java)

    override suspend fun awaitForeground() {
        AppForeground.visible.first { it }
    }

    override suspend fun awaitNetwork() {
        val manager = manager ?: return
        usable(manager).first { it }
    }

    private fun usable(manager: ConnectivityManager): Flow<Boolean> = callbackFlow {
        // Re-asked on every event, so the brief onAvailable that precedes
        // onBlockedStatusChanged(blocked = true) never reads as usable.
        fun check() = manager.activeNetwork?.let(manager::getNetworkCapabilities)
            ?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) { trySend(check()) }
            override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) { trySend(check()) }
            override fun onBlockedStatusChanged(network: Network, blocked: Boolean) { trySend(!blocked && check()) }
            override fun onLost(network: Network) { trySend(false) }
        }
        trySend(check())
        manager.registerDefaultNetworkCallback(callback)
        awaitClose { runCatching { manager.unregisterNetworkCallback(callback) } }
    }
}
