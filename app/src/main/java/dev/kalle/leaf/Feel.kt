package dev.kalle.leaf

import android.content.Context
import android.os.Build
import android.os.SystemClock
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.HapticFeedbackConstants
import android.view.View
import kotlin.math.pow
import kotlin.math.roundToInt

/** How a page leaves: from no motion at all to a full corner peel. */
enum class TurnStyle(val label: String, val blurb: String) {
    INSTANT("Instant", "The page simply changes."),
    SLIDE("Slide", "A flat sheet slides away, like paper on a desk."),
    HINGE("Hinge", "The page swings over its spine in 3D."),
    FOLD("Side fold", "The edge rolls over in a soft curl."),
    CURL("Corner curl", "Lift a corner and peel. Follows your finger.");
}

/** App-wide reading feel. Separate from per-book styles: it's about your hands, not the book. */
data class ReadingFeel(val turn: TurnStyle = TurnStyle.CURL, val speed: Float = .5f, val haptics: Boolean = true,
    val fullscreen: Boolean = true) {
    /** Duration of a full turn after release, in ms. 0 = lingering, 1 = espresso. */
    val turnMillis: Long get() = (900.0 * (170.0 / 900.0).pow(speed.coerceIn(0f, 1f).toDouble())).roundToInt().toLong()
    val speedName: String get() = when {
        speed < .2f -> "Lazy Sunday"; speed < .4f -> "Unhurried"; speed < .62f -> "Just right"
        speed < .82f -> "Brisk"; else -> "Espresso"
    }
}

/** Very small taps of feedback. Respects the in-app switch and Android's touch-feedback setting. */
class Haptics(context: Context, private val enabled: () -> Boolean) {
    enum class Kind { TURN, DETENT, OPEN, TOGGLE, BUMP }
    private val vibrator: Vibrator? = runCatching {
        if (Build.VERSION.SDK_INT >= 31) context.getSystemService(VibratorManager::class.java)?.defaultVibrator
        else @Suppress("DEPRECATION") context.getSystemService(Vibrator::class.java)
    }.getOrNull()?.takeIf { it.hasVibrator() }
    private val primitives = Build.VERSION.SDK_INT >= 31 && vibrator?.areAllPrimitivesSupported(
        VibrationEffect.Composition.PRIMITIVE_LOW_TICK, VibrationEffect.Composition.PRIMITIVE_TICK) == true
    private var last = 0L

    fun play(view: View?, kind: Kind) {
        if (!enabled()) return
        val now = SystemClock.uptimeMillis()
        // Sliding past many books quickly should purr, not rattle.
        if (kind == Kind.DETENT && now - last < 38) return
        last = now
        if (primitives && vibrator != null && Build.VERSION.SDK_INT >= 31) {
            val c = VibrationEffect.startComposition()
            when (kind) {
                Kind.TURN -> c.addPrimitive(VibrationEffect.Composition.PRIMITIVE_LOW_TICK, .55f)
                Kind.DETENT -> c.addPrimitive(VibrationEffect.Composition.PRIMITIVE_LOW_TICK, .32f)
                Kind.OPEN -> c.addPrimitive(VibrationEffect.Composition.PRIMITIVE_TICK, .22f)
                Kind.TOGGLE -> c.addPrimitive(VibrationEffect.Composition.PRIMITIVE_TICK, .3f)
                Kind.BUMP -> c.addPrimitive(VibrationEffect.Composition.PRIMITIVE_LOW_TICK, .5f)
                    .addPrimitive(VibrationEffect.Composition.PRIMITIVE_LOW_TICK, .35f, 70)
            }
            val effect = c.compose()
            if (Build.VERSION.SDK_INT >= 33) vibrator.vibrate(effect, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_TOUCH))
            else vibrator.vibrate(effect)
            return
        }
        view?.performHapticFeedback(when (kind) {
            Kind.TURN, Kind.DETENT, Kind.BUMP -> HapticFeedbackConstants.CLOCK_TICK
            Kind.OPEN, Kind.TOGGLE -> HapticFeedbackConstants.KEYBOARD_TAP
        })
    }
}
