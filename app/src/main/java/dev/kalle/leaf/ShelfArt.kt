package dev.kalle.leaf

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** A cover small enough to keep around for spines, with the two colours a binder would pick from it. */
internal class CoverArt(val image: ImageBitmap, val base: Color, val accent: Color)

/** Covers decoded once at shelf size (about 420 px tall), shared by the spine, the cover face and the caption. */
internal object CoverArtCache {
    private val cache = object : LruCache<String, CoverArt>(28 * 1024 * 1024) {
        override fun sizeOf(key: String, value: CoverArt) = value.image.width * value.image.height * 4
    }
    private val missing = java.util.Collections.synchronizedSet(HashSet<String>())

    fun peek(path: String): CoverArt? = if (path.isBlank()) null else cache.get(path)
    fun isKnown(path: String) = path.isBlank() || path in missing || cache.get(path) != null

    /** Call off the main thread. */
    fun load(path: String): CoverArt? {
        if (path.isBlank() || path in missing) return null
        cache.get(path)?.let { return it }
        val art = runCatching { decode(path) }.getOrNull()
        if (art == null) missing += path else cache.put(path, art)
        return art
    }

    private fun decode(path: String): CoverArt? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        if (bounds.outHeight <= 0 || bounds.outWidth <= 0) return null
        var sample = 1
        while (bounds.outHeight / (sample * 2) >= 420) sample *= 2
        val bitmap = BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
        val (base, accent) = coverColours(bitmap)
        return CoverArt(bitmap.asImageBitmap(), base, accent)
    }

    /** The cover's main ground colour, and a livelier colour that stands apart from it. */
    private fun coverColours(bitmap: Bitmap): Pair<Color, Color> {
        val small = Bitmap.createScaledBitmap(bitmap, 24, 36, true)
        val pixels = IntArray(24 * 36)
        small.getPixels(pixels, 0, 24, 0, 0, 24, 36)
        if (small !== bitmap) small.recycle()
        class Bucket { var r = 0L; var g = 0L; var b = 0L; var n = 0 }
        val buckets = HashMap<Int, Bucket>()
        for (p in pixels) {
            val r = (p shr 16) and 0xff; val g = (p shr 8) and 0xff; val b = p and 0xff
            val key = (r shr 5 shl 6) or (g shr 5 shl 3) or (b shr 5)
            val bucket = buckets.getOrPut(key) { Bucket() }
            bucket.r += r; bucket.g += g; bucket.b += b; bucket.n++
        }
        val hsv = FloatArray(3)
        fun colour(bucket: Bucket) = Color((bucket.r / bucket.n).toInt(), (bucket.g / bucket.n).toInt(), (bucket.b / bucket.n).toInt())
        fun sat(c: Color): Pair<Float, Float> {
            android.graphics.Color.RGBToHSV((c.red * 255).toInt(), (c.green * 255).toInt(), (c.blue * 255).toInt(), hsv)
            return hsv[1] to hsv[2]
        }
        val ranked = buckets.values.map { colour(it) to it.n }
        val base = ranked.maxByOrNull { (c, n) -> val (s, v) = sat(c); n * (.75f + .5f * s * v) }?.first ?: Color.Gray
        fun distance(a: Color, b: Color) = sqrt((a.red - b.red).pow(2) + (a.green - b.green).pow(2) + (a.blue - b.blue).pow(2))
        val accent = ranked.filter { (c, _) -> distance(c, base) > .28f }
            .maxByOrNull { (c, n) -> val (s, v) = sat(c); sqrt(n.toFloat()) * (s + .15f) * (v + .2f) }?.first
            ?: lerp(base, if (base.luminance() > .45f) Color(0xFF2E241D) else Color(0xFFFBF3E6), .5f)
        return base to accent
    }
}

/** A book dressed in its own cover's colours; books without a cover keep their generated look. */
internal fun SpineLook.dressed(art: CoverArt?, dark: Boolean): SpineLook {
    if (art == null) return this
    var color = art.base
    // Keep very dark jackets visible against the tea-brown night ground.
    if (dark && color.luminance() < .05f) color = lerp(color, art.accent, .22f)
    val ink = if (color.luminance() > .42f) Color(0xFF2E241D) else Color(0xFFFBF3E6)
    val near = abs(art.accent.luminance() - color.luminance()) < .08f
    return copy(color = color, shade = lerp(color, Color.Black, .22f), ink = ink,
        mark = if (near) lerp(color, ink, .45f) else art.accent)
}

// ---------------------------------------------------------------- wood and ink

internal class Wood(val top: Color, val face: Color, val grain: Color, val edge: Color)

internal fun woodFor(dark: Boolean) = if (dark)
    Wood(top = Color(0xFF5A4231), face = Color(0xFF3E2C21), grain = Color(0xFF6B4F3C), edge = Color(0xFF281C15))
else Wood(top = Color(0xFFE6CFAE), face = Color(0xFFCDAA82), grain = Color(0xFFAE8862), edge = Color(0xFF9C7A57))

/** Ink colour for the brush marks: the icon's black ink by day, warm paper by night. */
internal fun inkFor(dark: Boolean) = if (dark) Color(0xFFE9DCCB) else Color(0xFF2A221C)

/**
 * A tapered brush stroke along a cubic curve, heavier where the brush lands and lifting off at the end,
 * like the strokes of the two birds in Leaf's icon.
 */
internal fun brushStroke(p0: Offset, c1: Offset, c2: Offset, p1: Offset, width: Float, steps: Int = 28): Path {
    val left = ArrayList<Offset>(steps + 1); val right = ArrayList<Offset>(steps + 1)
    for (i in 0..steps) {
        val t = i / steps.toFloat(); val u = 1 - t
        val point = p0 * (u * u * u) + c1 * (3 * u * u * t) + c2 * (3 * u * t * t) + p1 * (t * t * t)
        val d = (c1 - p0) * (3 * u * u) + (c2 - c1) * (6 * u * t) + (p1 - c2) * (3 * t * t)
        val length = max(.0001f, hypot(d.x, d.y))
        val normal = Offset(-d.y / length, d.x / length)
        val w = width / 2 * sin(PI * t).toFloat().coerceAtLeast(0f).pow(.55f) * (1.1f - .45f * t)
        left += point + normal * w; right += point - normal * w
    }
    return Path().apply {
        moveTo(left[0].x, left[0].y)
        left.drop(1).forEach { lineTo(it.x, it.y) }
        right.asReversed().forEach { lineTo(it.x, it.y) }
        close()
    }
}

/** One of the icon's birds in flight, [span] wide, centred on [at]. */
internal fun DrawScope.drawBird(at: Offset, span: Float, color: Color) {
    val s = span / 22f
    fun o(x: Float, y: Float) = Offset(at.x + x * s, at.y + y * s)
    drawPath(brushStroke(o(-11f, 2f), o(-8f, -4f), o(-3f, -4.5f), o(0f, 1.5f), 2.6f * s), color)
    drawPath(brushStroke(o(-.5f, 1.5f), o(2f, -6f), o(7f, -7.5f), o(11f, -3.5f), 2.8f * s), color)
}

/**
 * A floating wooden shelf board whose top surface is at [top]: a lit top edge, a grained front face,
 * a brush-stroke bracket under each end and a soft shadow on the wall. Books are drawn after this.
 */
internal fun DrawScope.drawWoodBoard(left: Float, right: Float, top: Float, wood: Wood, dark: Boolean, seed: Int = 0, brackets: Boolean = true) {
    val dp = density
    val depth = 4f * dp; val face = 9f * dp
    val faceTop = top + 1f * dp
    // The wall darkens a little just above the board, so the books sit inside a shelf rather than on a line.
    drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = if (dark) .16f else .05f)),
        startY = top - 46f * dp, endY = top), Offset(left, top - 46f * dp), Size(right - left, 46f * dp))
    // Shadow cast on the wall below.
    drawRect(Brush.verticalGradient(listOf(Color.Black.copy(alpha = if (dark) .42f else .13f), Color.Transparent),
        startY = faceTop + face, endY = faceTop + face + 16f * dp), Offset(left + 3f * dp, faceTop + face), Size(right - left - 6f * dp, 16f * dp))
    if (brackets) for (end in listOf(left + 26f * dp, right - 26f * dp)) {
        val y = faceTop + face - .5f * dp
        drawPath(brushStroke(Offset(end - 11f * dp, y), Offset(end - 6f * dp, y + 12f * dp), Offset(end + 7f * dp, y + 11f * dp),
            Offset(end + 13f * dp, y + 1f * dp), 3.4f * dp), wood.edge)
    }
    // Top surface, seen from slightly above.
    drawRoundRect(wood.top, Offset(left, top - depth + 1f * dp), Size(right - left, depth), CornerRadius(1.5f * dp))
    // Front face with a lit edge and a few drifting grain lines.
    drawRoundRect(wood.face, Offset(left, faceTop), Size(right - left, face), CornerRadius(1.5f * dp))
    drawRect(Color.White.copy(alpha = if (dark) .07f else .22f), Offset(left, faceTop), Size(right - left, .8f * dp))
    var hash = 1469598103 + seed * 16777619
    fun next(): Float { hash = hash * 1103515245 + 12345; return ((hash ushr 8) and 0xffff) / 65535f }
    repeat(3) { line ->
        val y0 = faceTop + face * (.3f + line * .22f) + (next() - .5f) * dp
        val path = Path().apply {
            moveTo(left, y0)
            var x = left
            val stepW = 38f * dp
            while (x < right) {
                val nx = min(right, x + stepW)
                quadraticTo(x + stepW / 2, y0 + (next() - .5f) * 2.4f * dp, nx, y0 + (next() - .5f) * 1.2f * dp)
                x = nx
            }
        }
        drawPath(path, wood.grain.copy(alpha = if (dark) .55f else .5f), style = Stroke(.7f * dp))
    }
    // One small knot, somewhere a carpenter would have left it.
    val knotX = left + (right - left) * (.18f + next() * .64f)
    drawOval(wood.grain.copy(alpha = .6f), Offset(knotX, faceTop + face * .38f), Size(5f * dp, 2.6f * dp), style = Stroke(.7f * dp))
    drawRect(Color.Black.copy(alpha = if (dark) .25f else .08f), Offset(left, faceTop + face - .8f * dp), Size(right - left, .8f * dp))
}

/** A plain wooden bookend standing between two runs of books. */
internal fun DrawScope.drawBookend(centerX: Float, baseline: Float, wood: Wood, dark: Boolean) {
    val dp = density
    val w = 4.5f * dp; val h = 44f * dp
    drawOval(Color.Black.copy(alpha = if (dark) .35f else .12f), Offset(centerX - w * 1.4f, baseline - 2f * dp), Size(w * 2.8f, 4f * dp))
    drawRoundRect(wood.face, Offset(centerX - w / 2, baseline - h), Size(w, h), CornerRadius(1.5f * dp, 1.5f * dp))
    drawRect(Color.White.copy(alpha = if (dark) .08f else .25f), Offset(centerX - w / 2, baseline - h), Size(w * .35f, h))
    drawRect(wood.top, Offset(centerX - w / 2, baseline - h), Size(w, 1.4f * dp))
}
