package dev.sush.phosphor.render

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import dev.sush.phosphor.render.RenderKit.Companion.fraction
import dev.sush.phosphor.render.RenderKit.Companion.mix
import dev.sush.phosphor.render.RenderKit.Companion.smooth
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Two pleated bands of square pixels, one crossing over the other. Each band is a sheet bent
 * along an elastic curve, so its folds really overlap; every pixel is a tile lying in the sheet.
 * Coordinates are artwork units with z away from the viewer. The sheets never move: only glints
 * run on the clock, and the camera and light follow the parallax offsets.
 */
internal class TexturePixelWeave {
    private val ink = Paint()
    private val flare = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
    private val add = PorterDuffXfermode(PorterDuff.Mode.ADD)
    private var bands = emptyArray<Band>()
    private var pitch = 0f
    private var height = 0f
    private var seed = 0

    // One batch of tiles: a dark backing cell, a face and a feathered edge each.
    private var verts = FloatArray(0)
    private var colors = IntArray(0)
    private var indices = ShortArray(0)
    private val ramp = IntArray(RAMP)
    private var rampKey = 0L

    fun draw(canvas: Canvas, f: Frame) {
        val spacing = 14.5f * 2f.pow(1.4f * f.composition) * (f.h / 1100f).coerceIn(0.66f, 1f)
        if (spacing != pitch || height != f.h || seed != f.seed || bands.isEmpty()) build(spacing, f)
        val key = (f.c0.toLong() * 31 + f.c1) * 31 + f.c2
        if (key != rampKey) {
            rampKey = key
            for (i in ramp.indices) {
                val u = i / (RAMP - 1f)
                ramp[i] = if (u < 0.62f) mix(f.c0, f.c1, 0.05f + 1.45f * u) else mix(mix(f.c1, f.c2, (u - 0.62f) * 4f), Color.WHITE, (u - 0.87f) * 1.6f)
            }
        }
        val reveal = smooth(f.reveal)
        for (band in bands) {
            light(band, f, reveal)
            if (canvas.supportsVertices()) tiles(canvas, band, f) else squares(canvas, band, f)
            glints(canvas, band, f, reveal)
        }
    }

    /** The light leans with the parallax, so highlights slide across the folds as the phone tilts. */
    private fun light(band: Band, f: Frame, reveal: Float) {
        var lx = -0.74f + 0.3f * f.offsetX; var ly = -0.2f + 0.2f * f.offsetY; var lz = -0.62f
        val n = 1f / sqrt(lx * lx + ly * ly + lz * lz)
        lx *= n; ly *= n; lz *= n
        val m = 1f / sqrt(lx * lx + ly * ly + (lz - 1f) * (lz - 1f))
        val hx = lx * m; val hy = ly * m; val hz = (lz - 1f) * m
        for (i in 0 until band.count) {
            // Both sides of the sheet show; the side turned away from the viewer is duller.
            val back = band.nz[i] > 0f
            val s = if (back) -1f else 1f
            val nx = band.nx[i] * s; val ny = band.ny[i] * s; val nz = band.nz[i] * s
            val d = max(0f, nx * lx + ny * ly + nz * lz)
            val h = max(0f, nx * hx + ny * hy + nz * hz)
            val h4 = h * h * h * h; val h16 = h4 * h4 * h4 * h4
            val lit = band.open[i] * (0.03f + 0.60f * d * d + 0.45f * h16 * h16) * (if (back) 0.6f else 1f)
            band.light[i] = (lit * band.grain[i] * reveal).coerceIn(0f, 1f)
        }
    }

    private fun tiles(canvas: Canvas, band: Band, f: Frame) {
        if (verts.isEmpty()) {
            verts = FloatArray(BATCH * 24)
            colors = IntArray(BATCH * 12)
            indices = ShortArray(BATCH * 36)
            var n = 0
            fun quad(a: Int, b: Int, c: Int, d: Int) {
                indices[n++] = a.toShort(); indices[n++] = b.toShort(); indices[n++] = c.toShort()
                indices[n++] = a.toShort(); indices[n++] = c.toShort(); indices[n++] = d.toShort()
            }
            for (i in 0 until BATCH) {
                val o = i * 12
                quad(o, o + 1, o + 2, o + 3)
                quad(o + 4, o + 5, o + 6, o + 7)
                for (e in 0..3) quad(o + 8 + e, o + 8 + (e + 1) % 4, o + 4 + (e + 1) % 4, o + 4 + e)
            }
        }
        var tile = 0
        for (i in 0 until band.count) {
            val s = VIEW / (VIEW + band.z[i])
            val x = 500f + (band.x[i] - 500f) * s + f.shiftX(0.55f - band.z[i] * DRIFT)
            val y = height * 0.5f + (band.y[i] - height * 0.5f) * s + f.shiftY(0.55f - band.z[i] * DRIFT)
            val level = band.light[i]
            val ux = band.ux[i] * s; val uy = band.uy[i] * s; val vx = band.vx[i] * s; val vy = band.vy[i] * s
            val o = tile * 24
            val cell = pitch * 0.53f
            val face = pitch * (0.24f + 0.2f * smooth(level * 2.2f))
            // Feather about one pixel in screen space; a mesh has no antialiasing of its own.
            val lu = 1.1f / max(0.12f, sqrt(ux * ux + uy * uy)); val lv = 1.1f / max(0.12f, sqrt(vx * vx + vy * vy))
            // Backing cells overlap by the same amount, so nothing behind shows through a steep fold.
            corners(o, x, y, ux * (cell + lu), uy * (cell + lu), vx * cell, vy * cell)
            corners(o + 8, x, y, ux * face, uy * face, vx * face, vy * face)
            corners(o + 16, x, y, ux * (face + lu), uy * (face + lu), vx * (face + lv), vy * (face + lv))
            val c = tile * 12
            val shade = ramp[(level * 0.2f * (RAMP - 1)).toInt()]
            for (q in 0..3) colors[c + q] = shade
            for (q in 0..3) {
                // A bevel: the corner nearest the light catches it, the opposite one falls away.
                val du = if (q == 1 || q == 2) 1f else -1f; val dv = if (q >= 2) 1f else -1f
                val toward = -(du * (0.8f * ux + 0.5f * uy) + dv * (0.8f * vx + 0.5f * vy)) * 0.7f
                val tone = ramp[((level * (1f + 0.42f * toward) + 0.012f) * (RAMP - 1)).toInt().coerceIn(0, RAMP - 1)]
                colors[c + 4 + q] = tone
                colors[c + 8 + q] = tone and 0xFFFFFF
            }
            if (++tile == BATCH || i == band.count - 1) {
                canvas.drawVertices(Canvas.VertexMode.TRIANGLES, tile * 24, verts, 0, null, 0, colors, 0, indices, 0, tile * 36, ink)
                tile = 0
            }
        }
    }

    private fun corners(o: Int, x: Float, y: Float, ux: Float, uy: Float, vx: Float, vy: Float) {
        verts[o] = x - ux - vx; verts[o + 1] = y - uy - vy
        verts[o + 2] = x + ux - vx; verts[o + 3] = y + uy - vy
        verts[o + 4] = x + ux + vx; verts[o + 5] = y + uy + vy
        verts[o + 6] = x - ux + vx; verts[o + 7] = y - uy + vy
    }

    /** Android 8.1 and 9 hardware canvases have no meshes, so paint upright squares there. */
    private fun squares(canvas: Canvas, band: Band, f: Frame) {
        for (i in 0 until band.count) {
            val s = VIEW / (VIEW + band.z[i])
            val x = 500f + (band.x[i] - 500f) * s + f.shiftX(0.55f - band.z[i] * DRIFT)
            val y = height * 0.5f + (band.y[i] - height * 0.5f) * s + f.shiftY(0.55f - band.z[i] * DRIFT)
            val r = pitch * (0.24f + 0.2f * band.light[i])
            ink.color = ramp[(band.light[i] * (RAMP - 1)).toInt()]
            canvas.drawRect(x - r, y - r, x + r, y + r, ink)
        }
        ink.color = Color.BLACK
    }

    /** A few pixels flash as if a facet had turned to the light, with a small cross flare. */
    private fun glints(canvas: Canvas, band: Band, f: Frame, reveal: Float) {
        flare.xfermode = add
        for (g in band.glints.indices) {
            val i = band.glints[g]
            val cycles = f.t * (0.05f + 0.07f * fraction(g * 7 + 3)) + fraction(g * 11 + 5)
            val phase = (cycles - floor(cycles)) * 5f
            if (phase >= 1f) continue
            val pulse = smooth(1f - abs(2f * phase - 1f)) * (0.35f + 0.65f * f.amount) * reveal
            if (pulse < 0.02f) continue
            val s = VIEW / (VIEW + band.z[i])
            val x = 500f + (band.x[i] - 500f) * s + f.shiftX(0.55f - band.z[i] * DRIFT)
            val y = height * 0.5f + (band.y[i] - height * 0.5f) * s + f.shiftY(0.55f - band.z[i] * DRIFT)
            val size = 0.6f + 0.8f * fraction(g * 13 + 1)
            flare.color = mix(f.c2, Color.WHITE, 0.4f)
            for (pass in 0..2) {
                val reach = (9f + 17f * pass) * size * (0.5f + 0.5f * pulse)
                flare.strokeWidth = 4.6f - 1.7f * pass
                flare.alpha = ((if (pass == 0) 235f else 105f - 25f * pass) * pulse).toInt()
                canvas.drawLine(x - reach, y, x + reach, y, flare)
                canvas.drawLine(x, y - reach, x, y + reach, flare)
            }
        }
        flare.xfermode = null
    }

    private fun build(spacing: Float, f: Frame) {
        pitch = spacing
        height = f.h
        seed = f.seed
        val h = f.h
        val wide = (h / 1000f).coerceIn(0.4f, 1f)
        val steep = 0.32f * (1f - wide)
        val lean = 90f * f.variation(31)
        val back = Band(-220f, h * (0.35f - steep) + lean * wide, 1220f, h * (0.81f + steep) - lean * wide, 430f * wide, 170f, 380f * wide, 0.7f + f.variation(41) * 4f, 1.72f)
        val front = Band(-320f, h * (0.82f + steep) - lean * wide, 1220f, h * (0.42f - steep) + lean * wide, 420f * wide, -190f, 450f * wide, 2.4f + f.variation(43) * 4f, 1.95f)
        back.fold(pitch, h, front)
        front.fold(pitch, h, null)
        bands = arrayOf(back, front)
    }

    fun release() {
        bands = emptyArray()
        verts = FloatArray(0)
        colors = IntArray(0)
        indices = ShortArray(0)
    }

    /** A band runs between two points; [bend] is the steepest angle of its pleats in radians. */
    private class Band(val x0: Float, val y0: Float, x1: Float, y1: Float, val width: Float, val depth: Float,
        val pleat: Float, val phase: Float, val bend: Float) {
        private val length = sqrt((x1 - x0) * (x1 - x0) + (y1 - y0) * (y1 - y0))
        private val tx = (x1 - x0) / length
        private val ty = (y1 - y0) / length
        var count = 0
        var x = FloatArray(0); var y = FloatArray(0); var z = FloatArray(0)
        var ux = FloatArray(0); var uy = FloatArray(0); var vx = FloatArray(0); var vy = FloatArray(0)
        var nx = FloatArray(0); var ny = FloatArray(0); var nz = FloatArray(0)
        var open = FloatArray(0); var grain = FloatArray(0); var light = FloatArray(0)
        var glints = IntArray(0)

        private fun angle(u: Float, v: Float): Float {
            val calm = 0.7f + 0.3f * sin(u * 0.0021f + phase * 1.7f)
            return bend * calm * sin(TAU * u / pleat + phase + v * 0.0034f)
        }

        fun fold(pitch: Float, h: Float, above: Band?) {
            // Pleats take up length, so the sheet is longer than the gap it crosses.
            val columns = ceil(length * 1.9f / pitch).toInt()
            val rows = ceil(width / pitch).toInt()
            val size = columns * rows
            val px = FloatArray(size); val py = FloatArray(size); val pz = FloatArray(size)
            for (r in 0 until rows) {
                val v = (r - (rows - 1) * 0.5f) * pitch
                val mid = columns / 2
                for (side in 0..1) {
                    var a = length * 0.5f; var dip = 0f
                    val step = if (side == 0) 1 else -1
                    var c = if (side == 0) mid else mid - 1
                    while (c in 0 until columns) {
                        val at = r * columns + c
                        val t = angle((c - mid + (if (side == 0) 0f else 1f) - 0.5f * step) * pitch, v)
                        if (side == 1 || c > mid) { a += cos(t) * pitch * step; dip += sin(t) * pitch * step }
                        val edge = v + 26f * sin(a * 0.0042f + phase)
                        px[at] = x0 + tx * a - ty * edge
                        py[at] = y0 + ty * a + tx * edge
                        pz[at] = depth + dip + v * 0.16f

                        c += step
                    }
                }
            }
            val keep = (0 until size).filter {
                val s = VIEW / (VIEW + pz[it])
                val sx = 500f + (px[it] - 500f) * s; val sy = h * 0.5f + (py[it] - h * 0.5f) * s
                sx > -110f && sx < 1110f && sy > -90f && sy < h + 90f && it % columns > 0 && it % columns < columns - 1
            }.sortedByDescending { pz[it] }
            count = keep.size
            x = FloatArray(count) { px[keep[it]] }; y = FloatArray(count) { py[keep[it]] }; z = FloatArray(count) { pz[keep[it]] }
            ux = FloatArray(count); uy = FloatArray(count); vx = FloatArray(count); vy = FloatArray(count)
            nx = FloatArray(count); ny = FloatArray(count); nz = FloatArray(count)
            open = FloatArray(count); grain = FloatArray(count); light = FloatArray(count)
            val bright = ArrayList<Int>()
            for (i in 0 until count) {
                val at = keep[i]
                val row = at / columns
                val up = if (row > 0) at - columns else at
                val down = if (row < rows - 1) at + columns else at
                val span = if (up == at || down == at) 1f else 2f
                val ax = (px[at + 1] - px[at - 1]) / (2f * pitch); val ay = (py[at + 1] - py[at - 1]) / (2f * pitch); val az = (pz[at + 1] - pz[at - 1]) / (2f * pitch)
                val bx = (px[down] - px[up]) / (span * pitch); val by = (py[down] - py[up]) / (span * pitch); val bz = (pz[down] - pz[up]) / (span * pitch)
                ux[i] = ax; uy[i] = ay; vx[i] = bx; vy[i] = by
                val cx = by * az - bz * ay; val cy = bz * ax - bx * az; val cz = bx * ay - by * ax
                val n = 1f / max(1e-4f, sqrt(cx * cx + cy * cy + cz * cz))
                nx[i] = cx * n; ny[i] = cy * n; nz[i] = cz * n
                // The bottoms of the pleats see little light.
                val sunk = ((z[i] - depth) / (pleat * 0.3f)).coerceIn(-1f, 1f)
                var clear = 0.62f - 0.42f * sunk
                if (above != null) clear *= 1f - above.shade(x[i], y[i], z[i])
                // The bands fade into the dark at both ends and toward the clock.
                clear *= 0.35f + 0.65f * smooth(1.25f - abs(x[i] - 500f) / 560f)
                clear *= smooth((y[i] / h - 0.24f) / 0.14f) * smooth((0.9f - y[i] / h) / 0.12f)
                open[i] = clear.coerceIn(0f, 1.1f) * 1.25f
                val column = at % columns
                grain[i] = (if ((column - row) and 3 == 0) 0.74f else 1f) * (0.88f + 0.12f * fraction(at * 31 + 7))
                // Glints belong on the lit side of a crest.
                val crest = sunk < -0.25f && clear > 0.5f && nz[i] < 0f && -0.74f * nx[i] - 0.2f * ny[i] - 0.62f * nz[i] > 0.72f
                if (crest && fraction(at * 17 + 71) < 0.06f) bright.add(i)
            }
            glints = IntArray(minOf(26, bright.size)) { bright[it * bright.size / minOf(26, bright.size)] }
        }

        /** How deeply a point behind this band lies in its shadow, 0..1. */
        fun shade(qx: Float, qy: Float, qz: Float): Float {
            val gap = max(0f, qz - depth)
            fun cover(sx: Float, sy: Float, soft: Float): Float {
                val across = abs(-(sx - x0) * ty + (sy - y0) * tx)
                return smooth((width * 0.5f - across) / soft + 0.5f)
            }
            // Offset toward the light for the cast shadow, straight overhead for the contact shadow.
            return max(0.9f * cover(qx - 0.75f * gap, qy - 0.32f * gap, 90f), 0.75f * cover(qx, qy, 130f))
        }
    }

    private companion object {
        const val VIEW = 1500f
        const val DRIFT = 0.0016f
        const val BATCH = 2048
        const val RAMP = 128
        const val TAU = 6.2831855f
    }
}
