package dev.sush.phosphor.render

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import dev.sush.phosphor.render.RenderKit.Companion.mix
import dev.sush.phosphor.render.RenderKit.Companion.smooth
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * A few huge folds of satin around one soft light in the middle of the frame. Each fold is a
 * height field that rolls over at its leading edge, so its rim faces the light and its core
 * falls into shadow behind the clock and dock.
 */
internal class TextureSilk(private val k: RenderKit, private val halftone: Halftone) {
    /**
     * [edge] is the leading silhouette and [back] where the cloth ends, as cubic curves in
     * frame fractions. [gap] is how far the fold floats above the one below at each end.
     */
    private class Fold(val depth: Float, val roll: Float, val wave: Float, val gap0: Float, val gap1: Float,
                       val gloss: Float, val tone: Float, val edge: FloatArray, val back: FloatArray)

    private val folds = arrayOf(
        Fold(0.35f, 60f, 62f, 0f, 0f, 12f, 0.70f,
            floatArrayOf(-0.12f, 0.30f, 0.45f, 0.24f, 0.62f, -0.06f, 1.12f, -0.22f),
            floatArrayOf(-0.12f, 0.74f, 0.3f, 0.80f, 0.62f, 0.94f, 0.92f, 0.94f)),
        Fold(0.7f, 300f, 60f, 260f, 120f, 15f, 0.88f,
            floatArrayOf(1.02f, 0.10f, 0.62f, 0.40f, 0.30f, 0.52f, 0.86f, 1.02f),
            floatArrayOf(2.0f, 0.10f, 1.9f, 0.40f, 1.8f, 0.62f, 1.9f, 1.0f)),
        Fold(1.05f, 420f, 40f, 300f, 170f, 17f, 0.94f,
            floatArrayOf(-0.12f, 0.525f, 0.42f, 0.535f, 0.98f, 0.35f, 0.70f, -0.06f),
            floatArrayOf(-0.5f, 0.05f, -0.1f, 0.02f, 0.0f, 0.0f, 0.0f, -0.2f)),
        Fold(1.4f, 380f, 50f, 150f, 330f, 34f, 0.94f,
            floatArrayOf(-0.10f, 0.63f, 0.36f, 0.62f, 0.50f, 0.86f, 1.12f, 0.885f),
            floatArrayOf(-0.10f, 1.3f, 0.2f, 1.4f, 0.4f, 1.4f, 1.1f, 1.3f)),
    )
    private val cloth = SilkMesh(COLS, ROWS)
    private val shadow = SilkMesh(COLS, 7)
    private val ramp = IntArray(256)
    private var rampKey = 0L
    private val curve = FloatArray(16)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val solid = PorterDuffXfermode(PorterDuff.Mode.SRC)

    /** Plum shadows, mulberry cloth, and a highlight that bleaches toward the warm accent. */
    private fun prepareRamp(f: Frame) {
        val key = (f.c0.toLong() * 31 + f.c1) * 31 + f.c2
        if (key == rampKey) return
        rampKey = key
        val stops = intArrayOf(mix(f.c0, Color.BLACK, 0.72f), mix(f.c0, f.c1, 0.13f), mix(f.c0, f.c1, 0.44f),
            mix(f.c0, f.c1, 0.72f), mix(mix(f.c1, f.c2, 0.22f), Color.WHITE, 0.42f), mix(f.c2, Color.WHITE, 0.86f))
        val at = floatArrayOf(0f, 0.14f, 0.36f, 0.64f, 0.82f, 1f)
        var s = 0
        for (i in ramp.indices) {
            val v = i / 255f
            while (s < at.size - 2 && v > at[s + 1]) s++
            ramp[i] = mix(stops[s], stops[s + 1], (v - at[s]) / (at[s + 1] - at[s]))
        }
    }

    fun draw(canvas: Canvas, f: Frame) {
        prepareRamp(f)
        halftone.ensure()
        for (i in folds.indices) fold(canvas, f, folds[i], i)
        // Dark dots over the finished light: they show in the midtones and vanish in the cores.
        paint.shader = halftone.shader
        paint.color = Color.argb(64, 0, 0, 0)
        canvas.drawRect(0f, 0f, 1000f, f.h, paint)
        k.reset(paint)
    }

    private fun fold(canvas: Canvas, f: Frame, fold: Fold, index: Int) {
        val h = f.h
        val t = f.t * f.amount
        val unit = sqrt(1000f * h) / 1472f
        val relief = 1f + f.composition * 1.4f
        val roll = fold.roll * unit
        val wave = fold.wave * unit * relief * (1f + f.variation(410 + index))
        // The folds breathe a little, as if the cloth were still settling.
        for (c in 0 until 16) {
            val source = if (c < 8) fold.edge[c] else fold.back[c - 8]
            val drift = if (c < 8) 0.016f * sin(t * 0.36f + c * 1.9f + index * 1.3f) * f.amount +
                f.variation(431 + index * 16 + c) * 0.11f else 0f
            curve[c] = (source + drift) * if (c and 1 == 0) 1000f else h
        }
        val s = cloth.surface
        for (i in 0 until COLS) {
            val u = i / (COLS - 1f)
            val ex = bezier(0, u); val ey = bezier(1, u)
            val dx = bezier(8, u) - ex; val dy = bezier(9, u) - ey
            val length = sqrt(dx * dx + dy * dy)
            for (j in 1 until ROWS) {
                val v = (j - 1) / (ROWS - 2f)
                val d = length * v * v
                val r = min(d / roll, 1f)
                val flat = smooth(d / roll)
                val z = roll * sqrt(1f - (1f - r) * (1f - r)) * (0.4f + 0.6f * relief) +
                    wave * flat * (sin(d / (190f * unit) - u * 3.4f + t * 0.42f + index * 1.7f) +
                        0.5f * sin(u * 7.3f + d / (330f * unit) - t * 0.31f + index))
                s.set(i, j, ex + dx * v * v, -(ey + dy * v * v), -z)
            }
            // The silhouette falls straight away from the viewer.
            s.set(i, 0, ex, -ey, roll * 0.12f)
            val n = 1.7f / length.coerceAtLeast(1f)
            s.screen[i * 2] = ex - dx * n + f.shiftX(fold.depth)
            s.screen[i * 2 + 1] = ey - dy * n + f.shiftY(fold.depth)
        }
        cloth.faceViewer()
        val lx = 545f + 150f * sin(t * 0.31f) * f.amount - f.offsetX * 170f + f.variation(405) * 260f
        val ly = -h * (0.555f + 0.045f * sin(t * 0.23f + 1f) * f.amount) + f.offsetY * 130f
        val lz = -430f * unit
        val reach = 760f * unit
        val wake = 0.12f + 0.88f * smooth(f.reveal)
        for (j in 1 until ROWS) for (i in 0 until COLS) {
            val at = j * COLS + i
            val x = s.px[at]; val y = s.py[at]; val z = s.pz[at]
            var vx = lx - x; var vy = ly - y; var vz = lz - z
            val dist = sqrt(vx * vx + vy * vy + vz * vz).coerceAtLeast(1f)
            vx /= dist; vy /= dist; vz /= dist
            val nx = s.nx[at]; val ny = s.ny[at]; val nz = s.nz[at]
            val lit = nx * vx + ny * vy + nz * vz
            val near = 1f / (1f + (dist / reach) * (dist / reach))
            // Threads run along the fold. Satin mirrors tightly across them and broadly along them.
            val a = if (i == 0) at else at - 1
            val b = if (i == COLS - 1) at else at + 1
            var tx = s.px[b] - s.px[a]; var ty = s.py[b] - s.py[a]; var tz = s.pz[b] - s.pz[a]
            val tn = 1f / sqrt(tx * tx + ty * ty + tz * tz).coerceAtLeast(1e-4f)
            tx *= tn; ty *= tn; tz *= tn
            val hm = 1f / sqrt(vx * vx + vy * vy + (vz - 1f) * (vz - 1f)).coerceAtLeast(1e-4f)
            val hx = vx * hm; val hy = vy * hm; val hz = (vz - 1f) * hm
            val along = hx * tx + hy * ty + hz * tz
            val across = hx * (ny * tz - nz * ty) + hy * (nz * tx - nx * tz) + hz * (nx * ty - ny * tx)
            val sheen = if (lit > 0f) exp(-along * along * 4.6f - across * across * fold.gloss) * smooth(lit * 4f) else 0f
            val grazing = 1f - abs(nz)
            val rim = grazing.pow(2.7f) * smooth(0.35f + lit)
            val e = (0.035f + (lit.coerceAtLeast(0f) * 0.42f + sheen * 0.34f) * near * 1.55f + rim * 1.5f * near) * fold.tone * wake
            val tone = 1f - exp(-e * 1.55f)
            s.colors[at] = ramp[(tone * 268f).toInt().coerceIn(0, 255)]
            val lift = fold.depth - z / (900f * unit)
            s.screen[at * 2] = x + f.shiftX(lift)
            s.screen[at * 2 + 1] = -y + f.shiftY(lift)
        }
        for (i in 0 until COLS) s.colors[i] = s.colors[COLS + i] and 0xffffff
        if (fold.gap1 > 0f) contactShadow(canvas, fold, relief)
        paint.shader = null
        paint.color = Color.WHITE
        cloth.draw(canvas, paint, to = 1)
        // Past the feathered outline the cloth is opaque, so skip blending over the large area.
        paint.xfermode = solid
        cloth.draw(canvas, paint, from = 1)
        paint.xfermode = null
    }

    /** Darken the cloth below: tight where the fold rests on it, wide where it lifts off. */
    private fun contactShadow(canvas: Canvas, fold: Fold, relief: Float) {
        val from = cloth.surface
        val to = shadow.surface
        for (i in 0 until COLS) {
            val u = i / (COLS - 1f)
            val x = from.screen[(COLS + i) * 2]; val y = from.screen[(COLS + i) * 2 + 1]
            var ox = x - from.screen[(COLS * 6 + i) * 2]; var oy = y - from.screen[(COLS * 6 + i) * 2 + 1]
            val n = 1f / sqrt(ox * ox + oy * oy).coerceAtLeast(0.01f)
            ox *= n; oy *= n
            val width = (fold.gap0 + (fold.gap1 - fold.gap0) * smooth(u)) * (0.75f + 0.25f * relief)
            for (j in 0 until to.rows) {
                val v = j / (to.rows - 1f)
                val at = j * COLS + i
                to.screen[at * 2] = x + ox * width * v * v - ox * 3f
                to.screen[at * 2 + 1] = y + oy * width * v * v - oy * 3f
                to.colors[at] = (225f * (1f - v) * (1f - v)).toInt() shl 24
            }
        }
        paint.shader = null
        paint.color = Color.WHITE
        shadow.draw(canvas, paint)
    }

    private fun bezier(at: Int, u: Float): Float {
        val w = 1f - u
        return w * w * w * curve[at] + 3f * w * w * u * curve[at + 2] + 3f * w * u * u * curve[at + 4] + u * u * u * curve[at + 6]
    }

    fun release() { rampKey = 0L }

    private companion object { const val COLS = 60; const val ROWS = 42 }
}
