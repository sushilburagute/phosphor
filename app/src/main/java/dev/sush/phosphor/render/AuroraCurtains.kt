package dev.sush.phosphor.render

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import dev.sush.phosphor.render.RenderKit.Companion.mix
import dev.sush.phosphor.render.RenderKit.Companion.smooth
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * Aurora as standing sheets of light. Each sheet follows a path over the land at a fixed
 * altitude, folded back and forth like cloth, and is seen by a camera on the shore that looks
 * up. Perspective does the rest: hems sink to the horizon as they recede, rays converge
 * overhead, and a fold seen edge-on is bright because we look through more of it.
 *
 * [splat] also gathers the light in a small sky map that relights the land, water and air.
 */
internal class AuroraCurtains(private val k: RenderKit) {
    /**
     * One sheet: [path] holds x and distance pairs in units of the hem altitude, spaced about
     * evenly on screen. [fold] and [pitch] are the size and frequency of the folds. [aside]
     * shifts a copy of a sheet sideways, which gives the curtain a soft, parallel thickness.
     */
    private class Sheet(val path: FloatArray, val cols: Int, val fold: Float, val pitch: Float,
        val tall: Float, val strength: Float, val pace: Float, val phase: Float, val aside: Float = 0f) {
        var mesh: Surface3? = null
    }

    // Out of the valley, across to the west, then back overhead.
    private val main = floatArrayOf(2.3f, 8.8f, 0.9f, 6.3f, -0.35f, 4.7f, -1.25f, 3.6f, -1.12f, 2.62f, -0.33f, 2.08f,
        0.42f, 1.80f, 1.05f, 1.50f, 1.55f, 1.08f)
    private val sheets = arrayOf(
        // Behind the mountains: a low arc along the horizon.
        Sheet(floatArrayOf(-4.6f, 6.4f, -2.8f, 7.6f, -0.9f, 8.6f, 1.0f, 8.0f, 2.7f, 6.6f, 4.4f, 5.4f),
            170, 0.80f, 1.5f, 1.25f, 1.1f, 0.30f, 2.1f),
        Sheet(main, 380, 0.44f, 3.0f, 1.75f, 1.05f, 0.42f, 0.4f),
        Sheet(main, 230, 0.44f, 3.0f, 1.95f, 0.62f, 0.42f, 0.4f, 0.050f),
        Sheet(main, 230, 0.44f, 3.0f, 1.55f, 0.55f, 0.42f, 0.4f, -0.055f),
        // The nearest one climbs steeply from the west until it is overhead.
        Sheet(floatArrayOf(-2.1f, 3.3f, -1.15f, 2.15f, -0.72f, 1.55f, -0.3f, 1.16f, 0.12f, 0.86f, 0.5f, 0.62f),
            170, 0.17f, 5.0f, 1.25f, 0.55f, 0.36f, 4.0f),
    )
    private val camera = Camera3()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val hue = Array(ROWS) { FloatArray(3) }
    private val noise = SpaceNoise(4711)

    /** Light per sky cell: the lower, [Frame.c1] part of the rays and the upper, [Frame.c2] part. */
    val low = FloatArray(SKY_COLS * SKY_ROWS)
    val high = FloatArray(SKY_COLS * SKY_ROWS)
    private val line = FloatArray(max(SKY_COLS, SKY_ROWS))
    private var shore = 1f

    // Column scratch: the folded path before it is raised into a sheet.
    private val foldX = FloatArray(MAX_COLS + 1)
    private val foldZ = FloatArray(MAX_COLS + 1)
    private val along = FloatArray(MAX_COLS + 1)
    private var bx = 0f; private var bz = 0f

    /** Lens in artwork units, and the picture height of the line at eye level. */
    var focal = 1000f; private set
    var axis = 1000f; private set

    fun prepare(f: Frame, full: Boolean) {
        shore = f.h * AuroraTerrain.SHORE
        focal = (f.h * 0.52f).coerceIn(330f, 1250f)
        axis = shore - tan(LOOK_UP) * focal
        camera.set(f.shiftX(0.0012f), f.shiftY(-0.0006f), 0f, f.shiftX(0.0009f), -LOOK_UP + f.shiftY(0.0004f), focal, 500f, axis)
        low.fill(0f); high.fill(0f)
        val body = mix(f.c1, f.c2, 0.65f)
        val crown = mix(f.c2, FRINGE, 0.80f)
        for (r in 0 until ROWS) {
            val v = RISE[r]
            val c = when {
                r <= 1 -> mix(mix(f.c1, f.c2, 0.5f), FRINGE, 0.75f)
                r == 2 -> mix(f.c1, Color.WHITE, 0.34f)
                v < 0.31f -> mix(f.c1, body, v / 0.31f)
                else -> mix(body, crown, (v - 0.31f) / 0.36f)
            }
            hue[r][0] = Color.red(c).toFloat(); hue[r][1] = Color.green(c).toFloat(); hue[r][2] = Color.blue(c).toFloat()
        }
        for (i in sheets.indices) hang(f, sheets[i], i, if (full) 1 else 6)
    }

    /** Catmull-Rom through the plan of the sheet, widened so that short frames stay filled. */
    private fun plan(s: Sheet, u: Float, spread: Float, sway: Float) {
        val n = s.path.size / 2
        val at = u.coerceIn(0f, 1f) * (n - 1)
        val i = at.toInt().coerceAtMost(n - 2)
        val t = at - i
        for (axis in 0..1) {
            val a = s.path[max(i - 1, 0) * 2 + axis]; val b = s.path[i * 2 + axis]
            val c = s.path[(i + 1) * 2 + axis]; val d = s.path[minOf(i + 2, n - 1) * 2 + axis]
            val v = b + 0.5f * t * (c - a + t * (2f * a - 5f * b + 4f * c - d + t * (3f * (b - c) + d - a)))
            if (axis == 0) bx = v * spread + sway * v.coerceIn(-1f, 1f) else bz = v
        }
    }

    private fun hang(f: Frame, s: Sheet, index: Int, coarse: Int) {
        val cols = s.cols / coarse
        val mesh = s.mesh?.takeIf { it.cols == cols } ?: Surface3(cols, ROWS).also { s.mesh = it }
        val t = f.sky
        val drift = f.amount * 1.5f
        val reveal = smooth(f.reveal)
        val spread = (1127f / focal).coerceIn(0.9f, 3.4f) * (1f + 0.55f * f.composition)
        val lean = 0.7f * f.variation(520 + (s.phase * 10f).toInt())
        val fold = s.fold * (1f + 1.5f * f.composition) * (0.75f + 0.25f * f.amount)
        val pitch = s.pitch / (1f + 0.8f * f.composition)
        val phase = s.phase + 9f * f.variation(530 + (s.phase * 10f).toInt())
        var run = 0f
        plan(s, 0f, spread, lean)
        var px = bx; var pz = bz
        for (j in 0..cols) {
            val u = j / (cols - 1f)
            plan(s, u, spread, lean)
            val x = bx; val z = bz
            plan(s, u + 0.004f, spread, lean)
            var tx = bx - x; var tz = bz - z
            if (tx == 0f && tz == 0f) { tx = x - px; tz = z - pz }
            val m = 1f / sqrt(tx * tx + tz * tz).coerceAtLeast(1e-6f)
            tx *= m; tz *= m
            run += sqrt((x - px) * (x - px) + (z - pz) * (z - pz))
            px = x; pz = z
            // Folds travel along the sheet, and swell and relax as they go. The second harmonic
            // along the path makes them overhang, like cloth pushed together.
            val q = run * pitch - t * s.pace * 1.6f + phase
            val a = fold * (0.62f + 0.38f * sin(run * 0.8f + t * 0.17f + phase)) * smooth(u * 7f + 0.2f)
            // Reversing only where the sheet crosses its own path keeps every turn round.
            val over = a * (sin(q) + 0.16f * sin(q * 1.7f + t * 0.31f + 1f) + 0.03f * sin(q * 6.1f - t * 0.9f)) + s.aside
            val slip = -a * 0.64f * sin(2f * q) + 0.05f * drift * sin(t * 0.23f + run)
            foldX[j] = x - tz * over + tx * slip
            foldZ[j] = (z + tx * over + tz * slip).coerceAtLeast(0.35f)
            along[j] = run
        }
        // Each end of a sheet dissolves instead of stopping.
        var lastX = Float.NaN
        for (j in 0 until cols) {
            val u = j / (cols - 1f)
            val x = foldX[j]; val z = foldZ[j]
            val step = sqrt((foldX[j + 1] - x).let { it * it } + (foldZ[j + 1] - z).let { it * it })
            camera.project(foldX[j + 1], 1f, foldZ[j + 1], 0.05f)
            val nextX = camera.x
            camera.project(x, 1f, z, 0.05f)
            val seen = abs(nextX - camera.x).coerceAtLeast(0.01f)
            // Looking along a fold we see through its whole depth, so it burns brighter.
            val edge = (step * camera.scale / seen).coerceIn(1f, 7f).pow(0.34f)
            val r = along[j]
            val fine = noise.sample(r * 31f + t * 0.35f, t * 0.45f + index * 9f)
            val finer = noise.sample(r * 88f - t * 0.2f, t * 0.8f + index * 5f)
            val patch = noise.sample(r * 1.35f - t * 0.16f + phase, t * 0.09f + 3f)
            val broad = noise.sample(r * 5.5f + t * 0.25f, t * 0.21f + index)
            val ray = (0.18f + 1.0f * fine * fine) * (0.50f + 0.60f * finer)
            // The hem flares and dims along its length instead of running on like a wire.
            val flare = 0.25f + 1.15f * smooth(noise.sample(r * 2.6f - t * 0.33f + index, t * 0.24f + 7f) * 1.5f - 0.3f)
            val lit = smooth((patch - 0.20f) / 0.42f)
            val ends = smooth(u * 9f) * smooth((1f - u) * 7f)
            val wake = smooth((reveal * 1.6f - abs(u - 0.5f)) * 3f)
            // Air dims the far end of a sheet.
            val air = 1f / (1f + z * 0.075f)
            val power = s.strength * (0.03f + 0.97f * lit) * ends * wake * air * edge * (0.75f + 0.25f * f.amount)
            val tall = s.tall * (0.40f + 0.42f * broad + 0.34f * fine) * (0.55f + 0.45f * lit) * (0.35f + 0.65f * wake)
            val hem = 1f + 0.035f * sin(r * pitch * 0.6f + t * 0.4f)
            val wide = if (lastX.isNaN()) seen else (abs(camera.x - lastX) + seen) * 0.5f
            lastX = camera.x
            // Drop stretches too dark to see; they would only cost fill.
            val dark = power < 0.022f
            for (row in 0 until ROWS) {
                val v = RISE[row]
                val at = row * cols + j
                if (dark) { mesh.hidden[at] = true; continue }
                // Field lines lean a little, all the same way.
                val up = hem + v * tall
                if (!camera.project(x + 0.10f * v * tall, up, z, 0.05f)) { mesh.hidden[at] = true; continue }
                mesh.hidden[at] = false
                mesh.screen[at * 2] = camera.x; mesh.screen[at * 2 + 1] = camera.y
                // The hem is almost even; the rays separate as they climb.
                val split = smooth(v * 5f)
                val at0 = GLOW[row] * (1f + (flare - 1f) * (1f - split))
                // Roll bright folds off so they keep their rays instead of clipping to a slab.
                val glow = (at0 * power * (0.55f + (ray * 1.45f - 0.55f) * split)).let { it / (1f + 1.0f * it) }
                mesh.pz[at] = glow
                val c = hue[row]
                mesh.colors[at] = -0x1000000 or ((c[0] * glow).toInt().coerceAtMost(255) shl 16) or
                    ((c[1] * glow).toInt().coerceAtMost(255) shl 8) or (c[2] * glow).toInt().coerceAtMost(255)
            }
            splat(mesh, j, cols, wide)
        }
    }

    private fun splat(mesh: Surface3, j: Int, cols: Int, wide: Float) {
        val cellW = 1000f / SKY_COLS
        val cellH = shore / SKY_ROWS
        // A column wider than a cell covers several of them.
        val span = (wide / cellW).coerceIn(1f, 6f)
        val share = (wide / cellW).coerceAtMost(6f) / span
        for (row in 1 until ROWS - 1) {
            val a = row * cols + j; val b = a + cols
            if (mesh.hidden[a] || mesh.hidden[b]) continue
            val y0 = mesh.screen[a * 2 + 1]; val y1 = mesh.screen[b * 2 + 1]
            val center = (mesh.screen[a * 2] + mesh.screen[b * 2]) * 0.5f / cellW
            val from = floor(center - span * 0.5f + 0.5f).toInt().coerceAtLeast(0)
            val to = floor(center + span * 0.5f - 0.5f).toInt().coerceAtMost(SKY_COLS - 1)
            if (from > to || y0 <= 0f || y1 >= shore) continue
            val first = (y1.coerceAtLeast(0f) / cellH).toInt(); val last = (y0 / cellH).toInt().coerceAtMost(SKY_ROWS - 1)
            val tint = (RISE[row] + RISE[row + 1]) * 0.5f
            val rowShare = ((y0 - y1) / cellH).coerceIn(0.05f, 1f)
            for (r in first..last) {
                val u = ((y0 - (r + 0.5f) * cellH) / (y0 - y1).coerceAtLeast(1f)).coerceIn(0f, 1f)
                val v = (mesh.pz[a] + (mesh.pz[b] - mesh.pz[a]) * u) * share * rowShare
                for (col in from..to) {
                    low[r * SKY_COLS + col] += v * (1f - tint)
                    high[r * SKY_COLS + col] += v * tint
                }
            }
        }
    }

    fun draw(canvas: Canvas) {
        k.additive(paint, true)
        for (s in sheets) s.mesh?.draw(canvas, paint)
        k.reset(paint)
    }

    /** Box blur of a sky map into [out], used for the glow in the air. */
    fun soften(from: FloatArray, out: FloatArray, radius: Int) {
        for (r in 0 until SKY_ROWS) box(from, out, r * SKY_COLS, 1, SKY_COLS, radius)
        for (c in 0 until SKY_COLS) box(out, out, c, SKY_COLS, SKY_ROWS, radius)
    }

    private fun box(from: FloatArray, out: FloatArray, start: Int, step: Int, n: Int, radius: Int) {
        for (i in 0 until n) line[i] = from[start + i * step]
        var sum = 0f
        for (i in -radius..radius) sum += line[i.coerceIn(0, n - 1)]
        val scale = 1f / (2 * radius + 1)
        for (i in 0 until n) {
            out[start + i * step] = sum * scale
            sum += line[minOf(i + radius + 1, n - 1)] - line[max(i - radius, 0)]
        }
    }

    fun release() { for (s in sheets) s.mesh = null }

    companion object {
        const val SKY_COLS = 100
        const val SKY_ROWS = 96
        const val LOOK_UP = 25f * PI.toFloat() / 180f
        private const val MAX_COLS = 380
        /** Height above the hem as a share of the ray, and the light there. */
        private val RISE = floatArrayOf(-0.034f, -0.012f, 0.004f, 0.030f, 0.085f, 0.18f, 0.31f, 0.47f, 0.65f, 0.84f, 1f)
        private val GLOW = floatArrayOf(0f, 0.20f, 0.72f, 0.56f, 0.32f, 0.20f, 0.155f, 0.145f, 0.130f, 0.060f, 0f)
        private const val ROWS = 11
        private val FRINGE = Color.rgb(214, 70, 236)
    }
}
