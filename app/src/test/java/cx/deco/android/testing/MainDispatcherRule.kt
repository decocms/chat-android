package cx.deco.android.testing

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.rules.TestWatcher
import org.junit.runner.Description
import kotlin.coroutines.CoroutineContext
import kotlin.reflect.KClass

/**
 * `Dispatchers.Main` for a JVM test, and a teardown after which nothing the test
 * started is still running.
 *
 * Why it exists: kotlinx-coroutines-test collects every uncaught coroutine
 * exception in the JVM, and the *next* `runTest`/`TestScope` throws them as
 * `UncaughtExceptionsBeforeTest`. A ViewModel whose `viewModelScope` is still
 * busy when its test calls `resetMain()` resumes onto a Main that is gone,
 * throws, and an innocent test that runs later (UndoableResolveTest,
 * ChatModelTest) takes the blame. Cancelling is not finishing: a cancelled
 * coroutine still resumes on Main to end. On a fast laptop the work is always
 * done in time; on a 2-core CI runner it sometimes is not.
 *
 * So the test hands its models and scopes to the rule ([model], [scope]).
 * When the test ends (after its `@After`, so servers are already closed) the
 * rule clears the models (their `onCleared` runs), runs [onEnd] hooks, cancels
 * the scopes, waits for every one of those jobs to finish and only then resets
 * Main. A coroutine that does not finish in [drainMs] fails *this* test, by
 * name, instead of a random one later.
 *
 * ```kotlin
 * @get:Rule val main = MainDispatcherRule()
 * private val scope = main.scope()
 * val model = main.model { SettingsModel(api, me) }
 * ```
 */
@OptIn(ExperimentalCoroutinesApi::class)
class MainDispatcherRule(
    private val dispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val drainMs: Long = 10_000,
) : TestWatcher() {
    private val store = ViewModelStore()
    private val jobs = mutableListOf<Job>()
    private val scopes = mutableListOf<CoroutineScope>()
    private val hooks = mutableListOf<() -> Unit>()
    private var keys = 0

    override fun starting(description: Description) {
        Dispatchers.setMain(dispatcher)
    }

    /** [create]'s ViewModel, owned by the rule: cleared and drained when the test ends. */
    inline fun <reified T : ViewModel> model(noinline create: () -> T): T = model(T::class, create)

    fun <T : ViewModel> model(type: KClass<T>, create: () -> T): T {
        val model = ViewModelProvider.create(store, viewModelFactory { addInitializer(type) { create() } })["model${keys++}", type]
        synchronized(jobs) { jobs += model.viewModelScope.coroutineContext.job }
        return model
    }

    /** A supervisor scope the rule cancels and drains when the test ends (the app's scopes in a test). */
    fun scope(context: CoroutineContext = Dispatchers.Default): CoroutineScope =
        CoroutineScope(SupervisorJob() + context).also { synchronized(jobs) { scopes += it; jobs += it.coroutineContext.job } }

    /** Runs when the test ends, before draining: stop a session, close a socket. */
    fun onEnd(hook: () -> Unit) {
        synchronized(jobs) { hooks += hook }
    }

    override fun finished(description: Description) {
        try {
            store.clear()
            val (hooks, scopes, jobs) = synchronized(jobs) { Triple(hooks.toList(), scopes.toList(), jobs.toList()) }
            hooks.forEach { it() }
            scopes.forEach { it.cancel() }
            val drained = runBlocking { withTimeoutOrNull(drainMs) { jobs.forEach { it.join() }; true } }
            if (drained == null) {
                val left = jobs.flatMap { job -> job.children.toList().ifEmpty { listOf(job) } }.filter { it.isActive }
                throw AssertionError("${description.displayName}: still running ${drainMs}ms after the test ended: $left")
            }
        } finally {
            Dispatchers.resetMain()
        }
    }
}
