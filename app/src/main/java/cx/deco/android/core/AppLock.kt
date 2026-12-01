package cx.deco.android.core

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The local lock (account.device-lock): with it on, opening the app, or coming
 * back after [GRACE_MS] away, covers the screen until the person unlocks with
 * biometrics or the device's PIN. Only this device; the sign-in is untouched.
 * iOS: `AppLock` in `App/Core/Prefs.swift`. The prompt itself is UI
 * (`features/account/LockScreen.kt`).
 */
class AppLock(private val enabled: () -> Boolean, private val now: () -> Long = System::currentTimeMillis) {
    private val _locked = MutableStateFlow(enabled())
    /** Locked at start when the lock is on: a cold start (or a process the system killed) asks again. */
    val locked: StateFlow<Boolean> = _locked.asStateFlow()

    private var leftAt: Long? = null

    fun didEnterBackground() {
        leftAt = now()
    }

    fun willEnterForeground() {
        val left = leftAt ?: return
        leftAt = null
        if (enabled() && now() - left >= GRACE_MS) _locked.value = true
    }

    fun unlock() {
        _locked.value = false
    }

    companion object {
        const val GRACE_MS = 5 * 60 * 1000L
    }
}
