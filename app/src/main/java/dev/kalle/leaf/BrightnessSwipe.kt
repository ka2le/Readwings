package dev.kalle.leaf

import kotlin.math.abs

/** Relative brightness with acceleration, measured in screen heights per second. */
internal class BrightnessSwipe(y: Float, time: Long, height: Int, initialBrightness: Float) {
    private val screenHeight = height.coerceAtLeast(1).toFloat()
    private var lastY = y
    private var lastTime = time
    var brightness = initialBrightness
        private set

    fun sample(y: Float, time: Long) {
        val elapsed = time - lastTime
        // Keep the displacement for the next timed sample if timestamps coincide.
        if (elapsed <= 0) return
        val distance = (lastY - y) / screenHeight
        val speed = (abs(distance) * 1000f / elapsed).coerceAtMost(1f)
        // A slow quarter-screen sweep makes tiny adjustments; a quick one spans the range.
        val sensitivity = .04f + 5.96f * speed * speed
        // Clamp each historical sample too, so reversing at a limit responds immediately.
        brightness = (brightness + distance * sensitivity).coerceIn(.01f, 1f)
        lastY = y
        lastTime = time
    }
}
