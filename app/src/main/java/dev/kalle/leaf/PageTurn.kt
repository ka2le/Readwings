package dev.kalle.leaf

import android.content.Context
import android.graphics.*
import android.view.View
import kotlin.math.*

/**
 * One frame of a page turn. [progress] runs from 0 (the old page) to 1 (the new page).
 * A forward turn lifts the old sheet off the new one; a backward turn is the same motion
 * played in reverse with the previous sheet coming back down, as in a real book.
 */
internal class TurnFrame {
    var style = TurnStyle.CURL
    var direction = 1
    var progress = 0f
    /** Vertical finger offset in px; the corner curl follows it. */
    var bend = 0f
    var topCorner = false
    /** Snapshot of the page that was showing when the turn began. */
    var from: Bitmap? = null
    /** Snapshot of the arriving page, when one exists. */
    var to: Bitmap? = null
    /** The view underneath already shows the arriving page, so flat areas of it can stay transparent. */
    var liveNew = false
    var paper = Color.WHITE
    var back = Color.WHITE
    var dark = false
    var density = 1f
}

internal object TurnRenderer {
    private val bitmapPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val flapPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val matrix = Matrix()
    private val src = Rect()
    private val dst = RectF()
    private val path = Path()
    private val path2 = Path()

    fun draw(c: Canvas, w: Float, h: Float, f: TurnFrame) {
        if (w < 2 || h < 2) return
        val g = (if (f.direction > 0) f.progress else 1f - f.progress).coerceIn(0f, 1f)
        when {
            f.style == TurnStyle.INSTANT -> underneath(c, w, h, f, null)
            g <= .0008f -> sheetFlat(c, w, h, f, null)
            g >= .9992f -> underneath(c, w, h, f, null)
            else -> when (f.style) {
                TurnStyle.SLIDE -> slide(c, w, h, f, g)
                TurnStyle.HINGE -> hinge(c, w, h, f, g)
                TurnStyle.FOLD -> fold(c, w, h, f, g)
                else -> curl(c, w, h, f, g)
            }
        }
    }

    // ---- what fills each region ---------------------------------------------------------

    private fun bitmap(c: Canvas, b: Bitmap, w: Float, h: Float, paint: Paint = bitmapPaint) {
        if (b.isRecycled) return
        dst.set(0f, 0f, w, h); c.drawBitmap(b, null, dst, paint)
    }
    private fun paperFill(c: Canvas, color: Int, w: Float, h: Float) { fill.shader = null; fill.color = color; c.drawRect(0f, 0f, w, h, fill) }

    private inline fun clipped(c: Canvas, clip: Path?, block: () -> Unit) {
        c.save(); if (clip != null) c.clipPath(clip); block(); c.restore()
    }
    /** The arriving page lying flat in its final place. */
    private fun newFlat(c: Canvas, w: Float, h: Float, f: TurnFrame, clip: Path?) {
        if (f.liveNew) return
        clipped(c, clip) { f.to?.let { bitmap(c, it, w, h) } ?: paperFill(c, f.paper, w, h) }
    }
    private fun oldFlat(c: Canvas, w: Float, h: Float, f: TurnFrame, clip: Path?) =
        clipped(c, clip) { f.from?.let { bitmap(c, it, w, h) } ?: paperFill(c, f.paper, w, h) }
    /** The unlifted part of the turning sheet. */
    private fun sheetFlat(c: Canvas, w: Float, h: Float, f: TurnFrame, clip: Path?) =
        if (f.direction > 0) oldFlat(c, w, h, f, clip) else newFlat(c, w, h, f, clip)
    /** The page the turning sheet lies on. */
    private fun underneath(c: Canvas, w: Float, h: Float, f: TurnFrame, clip: Path?) =
        if (f.direction > 0) newFlat(c, w, h, f, clip) else oldFlat(c, w, h, f, clip)
    /** Bitmap of the turning sheet's printed side, for transformed drawing. */
    private fun sheet(f: TurnFrame): Bitmap? = (if (f.direction > 0) f.from else f.to)?.takeUnless { it.isRecycled }

    private fun rectPath(p: Path, l: Float, t: Float, r: Float, b: Float): Path { p.reset(); p.addRect(l, t, r, b, Path.Direction.CW); return p }

    // ---- Slide: a flat sheet on a desk -------------------------------------------------------

    private fun slide(c: Canvas, w: Float, h: Float, f: TurnFrame, g: Float) {
        val x = -w * g
        underneath(c, w, h, f, rectPath(path, x + w, 0f, w, h))
        c.save(); c.translate(x, 0f)
        val s = sheet(f)
        when {
            f.direction > 0 && s != null -> bitmap(c, s, w, h)
            s != null -> bitmap(c, s, w, h)
            else -> paperFill(c, f.paper, w, h)
        }
        c.restore()
    }

    // ---- Hinge: the page swings over its spine ------------------------------------------------

    private val poly = FloatArray(8)
    private val quad = FloatArray(8)
    private fun hinge(c: Canvas, w: Float, h: Float, f: TurnFrame, g: Float) {
        val a = Math.toRadians(90.0 * g)
        val d = 2.4f * max(w, h)
        val cx = w / 2; val cy = h / 2
        val x = (w * cos(a)).toFloat(); val z = (-w * sin(a)).toFloat()
        val s = d / (d + z)
        val ex = cx + (x - cx) * s
        val top = cy + (0 - cy) * s; val bottom = cy + (h - cy) * s
        underneath(c, w, h, f, rectPath(path, max(0f, min(ex, w)), 0f, w, h))
        poly[0] = 0f; poly[1] = 0f; poly[2] = w; poly[3] = 0f; poly[4] = w; poly[5] = h; poly[6] = 0f; poly[7] = h
        quad[0] = 0f; quad[1] = 0f; quad[2] = ex; quad[3] = top; quad[4] = ex; quad[5] = bottom; quad[6] = 0f; quad[7] = h
        if (ex < 1f) return
        matrix.reset(); matrix.setPolyToPoly(poly, 0, quad, 0, 4)
        c.save(); c.concat(matrix)
        sheet(f)?.let { bitmap(c, it, w, h) } ?: paperFill(c, f.paper, w, h)
        c.restore()
    }

    // ---- Side fold: the sheet rolls over a soft cylinder --------------------------------------

    private fun fold(c: Canvas, w: Float, h: Float, f: TurnFrame, g: Float) {
        val pi = PI.toFloat()
        val r = w * (.05f + .07f * sin(pi * g))
        val endR = w * .05f
        val xf = w + (-endR - 2f - w) * g
        val lifted = w - xf
        if (xf > 0) sheetFlat(c, w, h, f, rectPath(path, 0f, 0f, xf, h))
        underneath(c, w, h, f, rectPath(path, max(0f, xf), 0f, w, h))
        val sheetBmp = sheet(f)
        val maxTheta = min(lifted / r, pi)
        val steps = 40
        // Front strips (curving away) first, then back strips on top.
        for (pass in 0..1) for (i in 0 until steps) {
            val t0 = maxTheta * i / steps; val t1 = maxTheta * (i + 1) / steps
            val tm = (t0 + t1) / 2
            val front = cos(tm) > 0
            if ((pass == 0) != front) continue
            val x0 = xf + r * sin(t0); val x1 = xf + r * sin(t1)
            val left = min(x0, x1); val right = max(x0, x1) + .8f
            if (right < 0 || left > w) continue
            val u0 = xf + r * t0; val u1 = xf + r * t1
            if (front) {
                if (sheetBmp != null) {
                    val sx0 = (u0 / w * sheetBmp.width).toInt().coerceIn(0, sheetBmp.width - 1)
                    val sx1 = (u1 / w * sheetBmp.width).toInt().coerceIn(sx0 + 1, sheetBmp.width)
                    src.set(sx0, 0, sx1, sheetBmp.height); dst.set(left, 0f, right, h)
                    c.drawBitmap(sheetBmp, src, dst, bitmapPaint)
                } else { fill.shader = null; fill.color = f.paper; c.drawRect(left, 0f, right, h, fill) }
            } else {
                // Opaque, unprinted paper: only the fold geometry covers the text below.
                fill.shader = null; fill.color = f.back; c.drawRect(left, 0f, right, h, fill)
            }
        }
        if (lifted > pi * r) {
            val flapLeft = xf - (lifted - pi * r)
            val l = max(0f, flapLeft)
            if (xf > 0 && l < xf) {
                fill.shader = null; fill.color = f.back; c.drawRect(l, 0f, xf, h, fill)
            }
        }
    }

    // ---- Corner curl: lift a corner and peel ----------------------------------------------

    private val pts = FloatArray(32)
    private val tmp = FloatArray(32)
    private val flap = FloatArray(32)

    /** Sutherland–Hodgman against one half-plane: keeps points with sign·((p−m)·n) ≥ 0. */
    private fun clipHalf(input: FloatArray, count: Int, mx: Float, my: Float, nx: Float, ny: Float, sign: Float, out: FloatArray): Int {
        var n = 0
        for (i in 0 until count) {
            val ax = input[2 * i]; val ay = input[2 * i + 1]
            val j = (i + 1) % count
            val bx = input[2 * j]; val by = input[2 * j + 1]
            val da = sign * ((ax - mx) * nx + (ay - my) * ny)
            val db = sign * ((bx - mx) * nx + (by - my) * ny)
            if (da >= 0) { out[2 * n] = ax; out[2 * n + 1] = ay; n++ }
            if ((da >= 0) != (db >= 0)) {
                val t = da / (da - db)
                out[2 * n] = ax + (bx - ax) * t; out[2 * n + 1] = ay + (by - ay) * t; n++
            }
        }
        return n
    }
    private fun polyPath(p: Path, a: FloatArray, n: Int): Path {
        p.reset(); if (n < 3) return p
        p.moveTo(a[0], a[1]); for (i in 1 until n) p.lineTo(a[2 * i], a[2 * i + 1]); p.close(); return p
    }

    private fun curl(c: Canvas, w: Float, h: Float, f: TurnFrame, g: Float) {
        val cy = if (f.topCorner) 0f else h
        val lift = h * .2f * sin(PI.toFloat() * g).pow(.85f)
        var px = w - g * (2 * w + 4)
        var py = (if (f.topCorner) lift else h - lift) + f.bend * (1 - g)
        py = py.coerceIn(-.25f * h, 1.25f * h)
        // The sheet is bound at the spine: its corner can't travel farther than a page width from it.
        val sx = px; val sy = py - cy
        val reach = hypot(sx, sy)
        if (reach > w) { px = sx * w / reach; py = cy + sy * w / reach }
        val dx = w - px; val dy = cy - py
        val len = hypot(dx, dy)
        if (len < .5f) { sheetFlat(c, w, h, f, null); return }
        val nx = dx / len; val ny = dy / len
        val mx = (w + px) / 2; val my = (cy + py) / 2
        pts[0] = 0f; pts[1] = 0f; pts[2] = w; pts[3] = 0f; pts[4] = w; pts[5] = h; pts[6] = 0f; pts[7] = h
        val keptN = clipHalf(pts, 4, mx, my, nx, ny, -1f, tmp)
        val kept = polyPath(path, tmp, keptN)
        val liftedN = clipHalf(pts, 4, mx, my, nx, ny, 1f, flap)
        val liftedPath = polyPath(path2, flap, liftedN)
        sheetFlat(c, w, h, f, kept)
        underneath(c, w, h, f, liftedPath)
        // Reflect the lifted area across the fold: that's the flap, back side up.
        val a = 1 - 2 * nx * nx; val b = -2 * nx * ny; val d = 1 - 2 * ny * ny
        val dot = mx * nx + my * ny
        val tx = 2 * dot * nx; val ty = 2 * dot * ny
        for (i in 0 until liftedN) {
            val x = flap[2 * i]; val y = flap[2 * i + 1]
            pts[2 * i] = a * x + b * y + tx; pts[2 * i + 1] = b * x + d * y + ty
        }
        val flapPath = polyPath(path2, pts, liftedN)
        c.save(); c.clipRect(0f, 0f, w, h)
        flapPaint.color = f.back
        c.drawPath(flapPath, flapPaint)
        c.restore()
    }
}

/** The overlay that shows a turn above the live reader. Removed whenever no turn is happening. */
internal class PageTurnView(context: Context, val frame: TurnFrame) : View(context) {
    init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }
    override fun onDraw(canvas: Canvas) = TurnRenderer.draw(canvas, width.toFloat(), height.toFloat(), frame)
}
