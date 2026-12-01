package cx.deco.android.features.home

import cx.deco.android.core.chat.Me
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class UndoableResolveTest {
    private fun item(ref: String) = InboxItem.Wait(Me.Wait(bookId = "b", ref = ref))

    @Test fun sendsAfterTheWindowUnlessUndone() = runTest {
        val sent = mutableListOf<String>()
        val resolve = UndoableResolve(backgroundScope, 5_000) { sent += it.ref }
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

    @Test fun aSecondResolveSendsTheFirstAtOnce() = runTest {
        val sent = mutableListOf<String>()
        val resolve = UndoableResolve(backgroundScope, 5_000) { sent += it.ref }
        resolve.resolve(item("m1"))
        advanceTimeBy(1_000)
        resolve.resolve(item("m2"))
        runCurrent()
        assertEquals(listOf("m1"), sent)
        assertEquals("m2", resolve.pending.value?.ref)
        // Leaving the screen sends what is pending.
        resolve.flush()
        runCurrent()
        assertEquals(listOf("m1", "m2"), sent)
    }
}
