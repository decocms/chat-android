package cx.deco.android.features.home

import cx.deco.android.core.chat.Me
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Every coroutine here runs on one [StandardTestDispatcher]: the window, the
 * sends and the "screen" scope advance only when the test says so, and
 * teardown cancels what is left, so nothing outlives a test.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class UndoableResolveTest {
    private val dispatcher = StandardTestDispatcher()
    private val test = TestScope(dispatcher)
    /** The screen (viewModelScope) and where sends go (the app scope), both on the test scheduler. */
    private val screen = CoroutineScope(Job() + dispatcher)
    private val commits = CoroutineScope(Job() + dispatcher)
    private val sent = mutableListOf<String>()
    private val resolve = UndoableResolve(screen, 5_000, commits) { sent += it.ref }

    private fun item(ref: String) = InboxItem.Wait(Me.Wait(bookId = "b", ref = ref))

    @After fun tearDown() {
        screen.cancel()
        commits.cancel()
        dispatcher.scheduler.advanceUntilIdle()
    }

    @Test fun sendsAfterTheWindowUnlessUndone() = test.runTest {
        resolve.resolve(item("m1"))
        assertEquals("m1", resolve.pending.value?.ref)
        advanceTimeBy(4_999); runCurrent()
        assertEquals(emptyList<String>(), sent)
        advanceTimeBy(2); runCurrent()
        assertEquals(listOf("m1"), sent)
        assertNull(resolve.pending.value)

        resolve.resolve(item("m2"))
        resolve.undo()
        assertNull(resolve.pending.value)
        advanceTimeBy(10_000); runCurrent()
        assertEquals(listOf("m1"), sent)
    }

    @Test fun aSecondResolveSendsTheFirstAtOnce() = test.runTest {
        resolve.resolve(item("m1"))
        advanceTimeBy(1_000)
        resolve.resolve(item("m2"))
        runCurrent()
        assertEquals(listOf("m1"), sent)
        assertEquals("m2", resolve.pending.value?.ref)
        resolve.flush()
        advanceUntilIdle()
        assertEquals(listOf("m1", "m2"), sent)
        assertNull(resolve.pending.value)
    }

    @Test fun leavingTheScreenStillSendsWhatIsPending() = test.runTest {
        resolve.resolve(item("m1"))
        advanceTimeBy(1_000)
        // ViewModel.clear(): its scope is cancelled first, then onCleared flushes.
        screen.cancel()
        resolve.flush()
        advanceUntilIdle()
        assertEquals(listOf("m1"), sent)
    }
}
