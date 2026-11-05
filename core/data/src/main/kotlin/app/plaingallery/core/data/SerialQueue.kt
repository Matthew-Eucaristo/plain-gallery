package app.plaingallery.core.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableJob
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch

/**
 * Runs writes one at a time, in the order they were submitted, in [scope] (so they outlive the screen that
 * asked). [submit] does not suspend, so the order is the order of the calls, e.g. a Keep and its Undo.
 * A failed write is reported to [onError] and does not stop the ones after it.
 */
internal class SerialQueue(scope: CoroutineScope, private val onError: (Exception) -> Unit = {}) {
    private class Work(val block: suspend () -> Unit, val done: CompletableJob)

    private val queue = Channel<Work>(Channel.UNLIMITED)

    init {
        scope.launch {
            for (work in queue) {
                try {
                    work.block()
                    work.done.complete()
                } catch (e: CancellationException) {
                    work.done.cancel(e)
                    throw e
                } catch (e: Exception) {
                    onError(e)
                    work.done.completeExceptionally(e)
                }
            }
        }
    }

    /** Queues [block]; the returned job completes when it has run. */
    fun submit(block: suspend () -> Unit): Job {
        val done = Job()
        queue.trySend(Work(block, done))
        return done
    }
}
