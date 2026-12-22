package dev.sush.phosphor.render

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import dev.sush.phosphor.render.RenderKit.Companion.fraction
import dev.sush.phosphor.render.RenderKit.Companion.mix
import dev.sush.phosphor.render.RenderKit.Companion.smooth
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * A deck of cumulus in perspective, lit from beyond the horizon. Height, self-shadow and crevice
 * darkness are baked once into two tiling maps. Each frame only walks every screen column from
 * near to far over the moving maps, so crests really hide what lies behind them.
 */
internal class OrbitCloudSea {
    private val buffer = ReliefBuffer()
    private var maps: Maps? = null
    private val shadow = FloatArray(3)
    private val lit = FloatArray(3)
    private val haze = FloatArray(3)
    private val near = FloatArray(3)
    private val color = FloatArray(3)
    private var light = 0f
    private var sky = 0f

    /** Where the deck sits on screen and how it is lit, in artwork units. */
    class View {
        var horizon = 0f
        var bottom = 0f
        var focal = 600f
        var relief = 1f
        var cameraX = 0f
        var travel = 0f
        /** Screen x of the light on the horizon, and its strength 0..1. */
        var lightX = 500f
        var light = 1f
    }

    fun draw(canvas: Canvas, f: Frame, view: View, paint: Paint) {
        val data = maps ?: Maps().also { maps = it }
        val columns = (140 + 200 * f.detail).toInt()
        val unit = 1000f / columns
        val top = view.horizon - view.focal * HEADROOM
        val rows = ceil((view.bottom - top) / unit).toInt().coerceAtLeast(8)
        buffer.ensure(columns, rows)
        buffer.pixels.fill(0)
        unpack(mix(f.c0, f.c1, 0.42f), shadow)
        unpack(mix(f.c1, Color.WHITE, 0.66f), lit)
        unpack(mix(f.c1, Color.WHITE, 0.55f), haze)
        unpack(mix(f.c2, Color.WHITE, 0.62f), near)
        for (column in 0 until columns) march(data, view, column, unit, top, rows)
        buffer.commit()
        buffer.draw(canvas, 0f, top, columns * unit, top + rows * unit, paint)
    }

    private fun march(data: Maps, view: View, column: Int, unit: Float, top: Float, rows: Int) {
        val pixels = buffer.pixels
        val width = buffer.width
        val screenX = (column + 0.5f) * unit
        val slope = (screenX - 500f) / view.focal
        val horizon = (view.horizon - top) / unit
        val scale = view.focal / unit
        // Light falls off sideways from the burning point on the horizon and warms close to it.
        val aside = (screenX - view.lightX) / 1000f
        val glare = exp(-aside * aside * 9f)
        val key = (0.80f + 2.2f * glare) * view.light
        val warmth = glare * 0.45f
        var limit = rows
        var crest = rows.toFloat()
        var seen = true
        var lastR = 0f; var lastG = 0f; var lastB = 0f
        var lastZ = 0f
        var z = view.focal * 0.45f / (view.bottom - view.horizon)
        while (z < FAR && limit > 0) {
            // Nothing at this distance is tall enough to show above the last crest, so jump ahead.
            val clear = scale * (EYE - PEAK * view.relief) / (crest - horizon)
            if (crest > horizon && clear > z * STEP) { z = clear; seen = false; continue }
            // Tall towers may lean over the horizon far away but never swallow the camera.
            val ceiling = EYE - 0.52f + 0.085f * z
            var h = data.height(view.cameraX + slope * z, z + view.travel, z) * view.relief
            if (h > ceiling) h = ceiling + (h - ceiling) * 0.2f
            val y = horizon + scale * (EYE - h) / z
            if (y < crest) {
                data.light(this)
                val fog = 1f - exp(-z * z * 0.0022f)
                val sun = light * key
                val body = (0.05f + 1.15f * sky * sky) * (0.55f + 0.45f * smooth(z * 0.22f))
                shadeInto(body, sun, warmth, fog, glare * view.light)
                val r = color[0]; val g = color[1]; val b = color[2]
                val from = max(0, ceil(y).toInt())
                if (!seen) rimlight(column, limit, rows, (z - lastZ) / z, key)
                if (from < limit) {
                    val span = crest - y
                    for (row in from until limit) {
                        // The nearer crest covers part of the first pixel above it.
                        val u = if (seen) { if (span > 1f) ((crest - row) / span).coerceIn(0f, 1f) else 1f }
                            else if (row == limit - 1) 1f - (limit - crest).coerceIn(0f, 1f) else 1f
                        pixels[row * width + column] = pack(lastR + (r - lastR) * u, lastG + (g - lastG) * u, lastB + (b - lastB) * u, 255)
                    }
                    limit = from
                }
                lastR = r; lastG = g; lastB = b
                crest = y
                seen = true
                lastZ = z
            } else {
                seen = false
            }
            z *= STEP
        }
        // Beyond the last crest the deck is only haze, thinning out at the horizon itself.
        if (limit <= 0 || limit >= rows) return
        for (i in 0..2) color[i] = haze[i] * (HAZE + HAZE_GLARE * glare) * view.light
        val stop = floor(horizon).toInt().coerceIn(0, limit)
        for (row in stop until limit) {
            val a = if (horizon < crest) smooth((row + 1f - horizon) / 3f) else 1f
            pixels[row * width + column] = pack(color[0], color[1], color[2], (a * 255f).toInt())
        }
        if (stop == limit) pixels[(limit - 1) * width + column] = pack(lastR, lastG, lastB, ((limit - crest) * 255f).toInt())
    }

    /** Thin cloud edges glow when something bright lies far behind them. */
    private fun rimlight(column: Int, limit: Int, rows: Int, gap: Float, key: Float) {
        if (limit >= rows) return
        val pixels = buffer.pixels
        val width = buffer.width
        val strength = smooth((gap - 0.05f) * 2.6f) * key * 95f
        for (i in 0 until min(RIM, rows - limit)) {
            val at = (limit + i) * width + column
            val c = pixels[at]
            val fall = strength * RIM_FALL[i]
            val pr = (c ushr 16 and 255) + fall * lit[0] / 255f
            val pg = (c ushr 8 and 255) + fall * lit[1] / 255f
            val pb = (c and 255) + fall * lit[2] / 255f
            pixels[at] = pack(pr, pg, pb, 255)
        }
    }

    private fun shadeInto(body: Float, sun: Float, warmth: Float, fog: Float, glare: Float) {
        for (i in 0..2) {
            val tone = lit[i] + (near[i] - lit[i]) * warmth
            val c = shadow[i] * body + tone * sun
            val mist = haze[i] * (HAZE + HAZE_GLARE * glare)
            color[i] = c + (mist - c) * fog
        }
    }

    /** Rolls highlights off by the strongest channel, so bright blue does not drift toward yellow. */
    private fun pack(r: Float, g: Float, b: Float, alpha: Int): Int {
        val peak = max(r, max(g, b))
        val s = if (peak > 176f) Light3.shoulder(peak) / peak else 1f
        return (alpha.coerceIn(0, 255) shl 24) or ((r * s).toInt() shl 16) or ((g * s).toInt() shl 8) or (b * s).toInt()
    }

    private fun unpack(color: Int, into: FloatArray) {
        into[0] = Color.red(color).toFloat(); into[1] = Color.green(color).toFloat(); into[2] = Color.blue(color).toFloat()
    }

    fun release() {
        maps = null
        buffer.release()
    }

    private class Maps {
        private val broad = CloudMap(9, 0.30f, 11)
        private val fine = CloudMap(8, 0.45f, 53)

        private var puff = 0f
        private var keep = 0f

        fun height(x: Float, z: Float, distance: Float): Float {
            // The same map far larger raises whole regions into towers and sinks others.
            val swell = broad.height(x / (BROAD * 3.7f) + 0.31f, z / (BROAD * 3.7f) + 0.12f)
            // Far billows are narrower than a screen column, so settle them toward their mean.
            val far = distance * 0.055f
            val h = 0.45f + (broad.height(x / BROAD, z / BROAD) - 0.45f) / (1f + far * far * far * far)
            // Small puffs fade out before they fall below the step length and start to shimmer.
            keep = 1f / (1f + distance * distance * 0.035f)
            puff = fine.height(x / FINE, z / FINE) - 0.5f
            return h * (0.26f + 0.80f * swell) + 1.05f * swell * swell / (1f + far * far) + puff * 0.26f * (0.35f + h) * keep
        }

        /** Light at the point last passed to [height]. */
        fun light(out: OrbitCloudSea) {
            broad.shade(); fine.shade()
            out.light = broad.light * (1f + (fine.light * 2.1f - 1f) * (0.25f + 0.75f * keep))
            out.sky = broad.sky * (1f + (fine.sky * 1.5f - 1f) * (0.3f + 0.7f * keep))
        }
    }

    /** One tile of heaped spheres with its light from the far side baked in. */
    private class CloudMap(cells: Int, slope: Float, seed: Int) {
        private val heights = FloatArray(SIZE * SIZE)
        private val lights = FloatArray(SIZE * SIZE)
        private val skies = FloatArray(SIZE * SIZE)
        private var a = 0; private var b = 0; private var l = 0; private var r = 0
        private var fx = 0f; private var fy = 0f
        var light = 0f; private set
        var sky = 0f; private set

        init {
            heap(cells, 1f, seed)
            heap(cells * 2 + 1, 0.42f, seed + 7)
            heap(cells * 5, 0.17f, seed + 19)
            var low = Float.MAX_VALUE; var high = -Float.MAX_VALUE
            for (v in heights) { low = min(low, v); high = max(high, v) }
            for (i in heights.indices) heights[i] = (heights[i] - low) / (high - low)
            bakeLight(slope)
        }

        /** Add the upper surface of randomly sized spheres, one per grid cell, wrapping at the edges. */
        private fun heap(cells: Int, amount: Float, seed: Int) {
            val cell = SIZE.toFloat() / cells
            val surface = FloatArray(SIZE * SIZE)
            for (cy in 0 until cells) for (cx in 0 until cells) {
                val s = seed * 7919 + cy * 131 + cx
                val x = (cx + fraction(s)) * cell
                val y = (cy + fraction(s + 5000)) * cell
                val radius = cell * (0.62f + 0.62f * fraction(s + 9000))
                val lift = 0.45f + 0.55f * fraction(s + 13000)
                val r = radius.toInt() + 1
                for (dy in -r..r) for (dx in -r..r) {
                    val px = floor(x).toInt() + dx; val py = floor(y).toInt() + dy
                    val ex = px - x; val ey = py - y
                    val d = 1f - (ex * ex + ey * ey) / (radius * radius)
                    if (d <= 0f) continue
                    val at = (py and MASK) * SIZE + (px and MASK)
                    surface[at] = max(surface[at], sqrt(d) * lift)
                }
            }
            for (i in surface.indices) heights[i] += surface[i] * amount
        }

        private fun bakeLight(slope: Float) {
            // Rows grow away from the viewer, toward the light. Sweep back from the far side.
            val relief = SIZE * 0.10f
            for (x in 0 until SIZE) {
                var shade = 0f
                for (pass in 0..1) for (z in SIZE - 1 downTo 0) {
                    val at = z * SIZE + x
                    val h = heights[at] * relief
                    shade = max(shade - slope, h)
                    if (pass == 0) continue
                    val next = heights[(z + 1 and MASK) * SIZE + x] * relief
                    val prev = heights[(z - 1 and MASK) * SIZE + x] * relief
                    val left = heights[z * SIZE + (x - 1 and MASK)] * relief
                    val right = heights[z * SIZE + (x + 1 and MASK)] * relief
                    val nz = (prev - next) * 0.5f; val nx = (left - right) * 0.5f
                    val n = 1f / sqrt(nx * nx + nz * nz + 1f)
                    val facing = max(0f, (nz * 0.82f + 0.50f) * n)
                    val open = 1f - smooth((shade - h) / (relief * 0.09f))
                    val cavity = smooth(0.12f + heights[at] * 1.15f)
                    lights[at] = facing * (0.12f + 0.88f * open) * cavity
                    skies[at] = cavity * (0.35f + 0.65f * n)
                }
            }
        }

        /** Bilinear height. The position is kept for [shade], which only visible samples need. */
        fun height(u: Float, v: Float): Float {
            val x = u * SIZE; val y = v * SIZE
            val left = floor(x).toInt(); val top = floor(y).toInt()
            fx = x - left; fy = y - top
            a = (top and MASK) * SIZE; b = (top + 1 and MASK) * SIZE
            l = left and MASK; r = left + 1 and MASK
            return blend(heights)
        }

        fun shade() { light = blend(lights); sky = blend(skies) }

        private fun blend(from: FloatArray): Float {
            val near = from[a + l] + (from[a + r] - from[a + l]) * fx
            val far = from[b + l] + (from[b + r] - from[b + l]) * fx
            return near + (far - near) * fy
        }
    }

    private companion object {
        const val SIZE = 256
        const val MASK = SIZE - 1
        /** World size of the two tiles, and the eye's height above the deck. */
        const val BROAD = 9.7f
        const val FINE = 2.3f
        const val EYE = 1.75f
        /** No crest is higher than this at normal relief. */
        const val PEAK = 1.55f
        const val FAR = 38f
        const val STEP = 1.014f
        const val HEADROOM = 0.16f
        const val HAZE = 0.88f
        const val HAZE_GLARE = 0.85f
        const val RIM = 5
        val RIM_FALL = floatArrayOf(1f, 0.72f, 0.42f, 0.22f, 0.10f)
    }
}
