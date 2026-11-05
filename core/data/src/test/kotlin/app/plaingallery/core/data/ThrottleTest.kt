package app.plaingallery.core.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ThrottleTest {
    private var time = 1_000L
    private val throttle = Throttle(20_000) { time }

    @Test fun firstCallPassesThenWaitsForTheInterval() {
        assertTrue(throttle.tryAcquire())
        time += 4_000
        assertFalse(throttle.tryAcquire())
        time += 16_000
        assertTrue(throttle.tryAcquire())
        assertFalse(throttle.tryAcquire())
    }

    @Test fun resetRestartsTheInterval() {
        throttle.reset()
        assertFalse(throttle.tryAcquire())
        time += 20_000
        assertTrue(throttle.tryAcquire())
    }
}
