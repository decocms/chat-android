package cx.deco.android.testing

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.Description
import org.junit.runners.model.Statement
import java.util.concurrent.CountDownLatch

/** The rule itself: when a test ends, its models and scopes are done before Main goes. */
class MainDispatcherRuleTest {
    /** A screen whose load is still on IO when the test ends (a slow CI runner). */
    class SlowModel : ViewModel() {
        val started = CountDownLatch(1)
        val load: Job = viewModelScope.launch {
            withContext(Dispatchers.IO + NonCancellable) { started.countDown(); Thread.sleep(200) }
        }
        var cleared = false
        override fun onCleared() {
            cleared = true
        }
    }

    /** Launches [block] in [scope] and returns once it is running (a job cancelled before it starts proves nothing). */
    private fun running(scope: CoroutineScope, block: () -> Unit): Job {
        val started = CountDownLatch(1)
        return scope.launch { withContext(NonCancellable) { started.countDown(); block() } }.also { started.await() }
    }

    private fun run(rule: MainDispatcherRule, body: () -> Unit) =
        rule.apply(object : Statement() { override fun evaluate() = body() }, Description.createTestDescription("T", "t")).evaluate()

    @Test fun aModelIsClearedAndItsLastResumeOnMainHappensBeforeMainIsReset() {
        val rule = MainDispatcherRule()
        lateinit var model: SlowModel
        run(rule) { model = rule.model { SlowModel() }.also { it.started.await() } }
        assertTrue("onCleared ran", model.cleared)
        // Without the drain this job would still be sleeping, and resume on a Main that is gone.
        assertTrue("the load finished inside the test", model.load.isCompleted)
    }

    @Test fun aScopeIsCancelledAndDrained() {
        val rule = MainDispatcherRule()
        lateinit var job: Job
        run(rule) {
            job = running(rule.scope()) { Thread.sleep(200) }
        }
        assertTrue(job.isCompleted)
    }

    @Test fun whatDoesNotEndFailsTheTestThatStartedIt() {
        val rule = MainDispatcherRule(drainMs = 100)
        try {
            run(rule) { running(rule.scope()) { Thread.sleep(1_000) } }
            fail("a stuck coroutine must fail its own test")
        } catch (e: AssertionError) {
            assertTrue(e.message, e.message!!.startsWith("t(T): still running 100ms after the test ended"))
        }
    }

    @Test fun onEndHooksRunBeforeTheDrain() {
        val rule = MainDispatcherRule()
        val order = mutableListOf<String>()
        run(rule) {
            running(rule.scope()) { Thread.sleep(100); order += "drained" }
            rule.onEnd { order += "hook" }
        }
        assertEquals(listOf("hook", "drained"), order)
    }
}
