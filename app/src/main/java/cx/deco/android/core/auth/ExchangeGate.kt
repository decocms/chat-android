package cx.deco.android.core.auth

import cx.deco.android.core.chat.AuthException
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketException
import java.net.UnknownHostException
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/**
 * What the sign-in's code exchange waits for before it goes to the network.
 *
 * Android (15+) cuts a background app's network a few seconds after it leaves
 * the screen, and gives it back only once the app is in front again. The OAuth
 * callback reaches the 127.0.0.1 listener while the browser is still on top, so
 * an exchange sent right then fails with "Can't reach deco.chat" even though
 * the person is online. The exchange waits for the app to be in front and for
 * Android to let it use the network, then retries while the network is still
 * coming back. Android side: [AndroidExchangeGate].
 */
interface ExchangeGate {
    /** Returns once one of the app's screens is in front. */
    suspend fun awaitForeground()

    /** Returns once there is a network with internet that Android does not block for this app. */
    suspend fun awaitNetwork()

    /** For the JVM tests and for anything with no lifecycle: never waits. */
    object Open : ExchangeGate {
        override suspend fun awaitForeground() = Unit
        override suspend fun awaitNetwork() = Unit
    }
}

/** How long the exchange waits, and how often it tries. Every wait is bounded. */
data class ExchangePolicy(
    /** For the app to come back in front (the browser page also links back to it). */
    val foregroundWait: Duration = 3.minutes,
    /** For Android to unblock the network, before each attempt. */
    val networkWait: Duration = 10.seconds,
    val attempts: Int = 4,
    /** Doubles after each failed attempt. */
    val firstBackoff: Duration = 500.milliseconds,
) {
    init {
        require(attempts >= 1)
    }
}

/**
 * A failure that happened before the request left the device: no address
 * (DNS refused, as while Android blocks the app), no connection, or the socket
 * refused outright (EPERM). Only these are retried: the authorization code is
 * single-use, and after a read timeout or a reset the server may already have
 * spent it, so a second try would only turn a slow success into `invalid_grant`.
 * An [AuthException] is an answer from the server (or a refusal of ours) and is final.
 */
internal fun isNetworkFailure(e: Throwable): Boolean = when (e) {
    is AuthException -> false
    is UnknownHostException, is ConnectException, is NoRouteToHostException -> true
    is SocketException -> e.message?.let { "EPERM" in it || "Operation not permitted" in it } == true
    else -> false
}

/**
 * Runs [block] once the network is usable, again (up to [ExchangePolicy.attempts])
 * after a failure that never reached the server ([isNetworkFailure]), waiting for the network and backing off in between.
 * The last failure is thrown as is, so the screen words it.
 */
internal suspend fun <T> withNetworkRetry(
    policy: ExchangePolicy,
    awaitNetwork: suspend () -> Unit,
    onRetry: (attempt: Int, error: Throwable) -> Unit = { _, _ -> },
    block: suspend () -> T,
): T {
    var backoff = policy.firstBackoff
    var attempt = 1
    while (true) {
        withTimeoutOrNull(policy.networkWait) { awaitNetwork() }
        try {
            return block()
        } catch (e: IOException) {
            if (!isNetworkFailure(e) || attempt >= policy.attempts) throw e
            onRetry(attempt, e)
        }
        delay(backoff)
        backoff *= 2
        attempt++
    }
}
