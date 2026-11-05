package app.plaingallery.core.data

import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SerialQueueTest {
    @Test fun runsInSubmissionOrderOneAtATime() = runTest {
        val queue = SerialQueue(backgroundScope)
        val log = mutableListOf<String>()
        // A slow Keep followed at once by its Undo: the Undo must not overtake it.
        queue.submit {
            log += "keep start"
            delay(1_000)
            log += "keep end"
        }
        val undo = queue.submit { log += "undo" }
        undo.join()
        assertEquals(listOf("keep start", "keep end", "undo"), log)
    }

    @Test fun aFailureDoesNotStopLaterWrites() = runTest {
        val errors = mutableListOf<Exception>()
        val queue = SerialQueue(backgroundScope) { errors += it }
        val failed = queue.submit { error("disk full") }
        var ran = false
        queue.submit { ran = true }.join()
        assertTrue(ran)
        assertTrue(failed.isCancelled)
        assertEquals(1, errors.size)
    }
}
