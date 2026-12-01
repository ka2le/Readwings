package dev.kalle.leaf

import org.junit.Assert.*
import org.junit.Test

class BrightnessSwipeTest {
    private fun sweep(duration: Long, steps: Int = 10, height: Int = 1000): Float {
        val swipe = BrightnessSwipe(height * .75f, 0, height, .01f)
        for (i in 1..steps) swipe.sample(height * (.75f - .25f * i / steps), duration * i / steps)
        return swipe.brightness - .01f
    }

    @Test fun sameDistanceAllowsFineDarkAdjustmentsOrTheEntireRange() {
        val slow = sweep(5000)
        assertTrue("Slow sweep should adjust less than two percentage points", slow in .001f.. .02f)
        assertTrue("Fast sweep should cover the full brightness range", sweep(200) >= .99f)
        assertTrue(sweep(500) > slow)
        assertTrue(sweep(200) > sweep(500))
    }

    @Test fun sensitivityIsIndependentOfScreenResolutionAndSampleCount() {
        assertEquals(sweep(500, 10), sweep(500, 50), .00001f)
        assertEquals(sweep(500, height = 1000), sweep(500, height = 2400), .00001f)
    }

    @Test fun reversingAtTheLimitRespondsImmediatelyWithoutAccumulatedOvershoot() {
        val swipe = BrightnessSwipe(750f, 0, 1000, .01f)
        swipe.sample(500f, 200)
        val bright = swipe.brightness
        assertEquals(1f, bright, 0f)
        swipe.sample(510f, 400)
        val dimmed = swipe.brightness
        assertTrue(dimmed < bright)
        assertTrue(bright - dimmed < .002f)
    }

    @Test fun pauseDoesNotDriftAndResumingSlowlyDoesNotReuseFastVelocity() {
        val swipe = BrightnessSwipe(750f, 0, 1000, .01f)
        swipe.sample(500f, 200)
        val bright = swipe.brightness
        swipe.sample(500f, 2200)
        assertEquals(bright, swipe.brightness, 0f)
        swipe.sample(510f, 2400)
        assertTrue(bright - swipe.brightness in .00001f.. .002f)
    }

    @Test fun directionsAreSymmetricAndDuplicateTimestampsStayFinite() {
        val swipe = BrightnessSwipe(250f, 0, 1000, 1f)
        swipe.sample(300f, 0)
        swipe.sample(500f, 200)
        assertEquals(-sweep(200), swipe.brightness - 1f, .00001f)
    }
}
