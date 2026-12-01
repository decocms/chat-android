package cx.deco.android.features.home

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * "Resolver" with "Desfazer" (inbox.resolve): the item leaves the list now and
 * is sent after [windowMs] unless undone. A second resolve inside the window
 * sends the first one at once. iOS: `HomeModel.resolve / undoResolve`.
 */
class UndoableResolve(
    private val scope: CoroutineScope,
    private val windowMs: Long = 5_000,
    /** Where sends run: may outlive [scope], so leaving the screen still sends. */
    private val commitScope: CoroutineScope = scope,
    private val commit: suspend (InboxItem) -> Unit,
) {
    private val _pending = MutableStateFlow<InboxItem?>(null)
    /** The item just resolved, while it can still be undone. */
    val pending: StateFlow<InboxItem?> = _pending.asStateFlow()

    private var job: Job? = null

    fun resolve(item: InboxItem) {
        flush()
        _pending.value = item
        job = scope.launch {
            delay(windowMs)
            job = null
            send(item)
        }
    }

    fun undo() {
        job?.cancel()
        job = null
        _pending.value = null
    }

    /** Sends what is pending now (a second resolve, or leaving the screen). */
    fun flush() {
        val item = _pending.value ?: return
        val running = job ?: return
        running.cancel()
        job = null
        commitScope.launch { send(item) }
    }

    private suspend fun send(item: InboxItem) {
        try {
            commit(item)
        } finally {
            if (_pending.value?.id == item.id) _pending.value = null
        }
    }
}
