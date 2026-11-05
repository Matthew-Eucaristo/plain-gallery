package app.plaingallery.core.data

import android.os.SystemClock

/**
 * Lets something happen at most once per [intervalMs]. Indexers use it to publish results: every publish
 * rebuilds the [app.plaingallery.core.model.Library] snapshot all screens read, so doing it every few
 * photos kept the whole app busy.
 */
internal class Throttle(private val intervalMs: Long, private val now: () -> Long = SystemClock::elapsedRealtime) {
    private var last: Long? = null

    /** True (and restarts the interval) if the last time was at least [intervalMs] ago, or never. */
    fun tryAcquire(): Boolean {
        val time = now()
        val previous = last
        if (previous != null && time - previous < intervalMs) return false
        last = time
        return true
    }

    /** Something was published anyway (a user edit, the end of a run): start the interval from now. */
    fun reset() {
        last = now()
    }
}
