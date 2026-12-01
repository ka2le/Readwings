package dev.kalle.leaf

import android.content.Context
import android.provider.Settings

object PhoneBrightness {
    fun allowed(context: Context) = Settings.System.canWrite(context)
    fun apply(context: Context, brightness: Float): Boolean {
        if (!allowed(context)) return false
        return runCatching {
            // Manual mode prevents adaptive brightness immediately undoing the reader's setting.
            check(Settings.System.putInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL))
            check(Settings.System.putInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS,
                (brightness.coerceIn(.01f, 1f) * 255).toInt().coerceIn(1, 255)))
            true
        }.getOrDefault(false)
    }
}
