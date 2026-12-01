package cx.deco.android.core

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppLockTest {
    private var now = 0L
    private var enabled = true

    @Test fun lockedAtStartWhenOn() {
        assertTrue(AppLock({ enabled }, { now }).locked.value)
        enabled = false
        assertFalse(AppLock({ enabled }, { now }).locked.value)
    }

    @Test fun locksAgainOnlyAfterFiveMinutesAway() {
        val lock = AppLock({ enabled }, { now })
        lock.unlock()
        lock.didEnterBackground()
        now += AppLock.GRACE_MS - 1
        lock.willEnterForeground()
        assertFalse(lock.locked.value)

        lock.didEnterBackground()
        now += AppLock.GRACE_MS
        lock.willEnterForeground()
        assertTrue(lock.locked.value)
    }

    @Test fun offNeverLocks() {
        enabled = false
        val lock = AppLock({ enabled }, { now })
        lock.didEnterBackground()
        now += AppLock.GRACE_MS * 10
        lock.willEnterForeground()
        assertFalse(lock.locked.value)
    }
}
