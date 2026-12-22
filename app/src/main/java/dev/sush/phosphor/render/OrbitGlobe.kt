package dev.sush.phosphor.render

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import dev.sush.phosphor.render.RenderKit.Companion.alpha
import dev.sush.phosphor.render.RenderKit.Companion.fraction
import dev.sush.phosphor.render.RenderKit.Companion.mix
import dev.sush.phosphor.render.RenderKit.Companion.smooth
import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The visible cap of a turning planet. Land, clouds and city glow live in longitude and latitude
 * and are projected through the sphere for every buffer pixel, so they foreshorten toward the limb
 * and roll toward the viewer. The axis lies across the view, which keeps both poles off screen.
 */
internal class OrbitGlobe {
    private val buffer = ReliefBuffer()
    private var maps: Maps? = null
    private var span = 0f
    private var tall = 0f
    private var originX = 0f

    // Per pixel: the unit normal and its place in the maps. The geometry only depends on size.
    private var nx = FloatArray(0)
    private var ny = FloatArray(0)
    private var nz = FloatArray(0)
    private var u = FloatArray(0)
    private var v = FloatArray(0)
    private val tone = FloatArray(3)
    private val ocean = FloatArray(3)
    private val land = FloatArray(3)
    private val cloud = FloatArray(3)
    private val dusk = FloatArray(3)
    private val lamp = FloatArray(3)
    private val moon = FloatArray(3)
    private val dots = Array(LAMP_SIZES) { FloatArray(CITY_DOTS * 2) }
    private val dotCount = IntArray(LAMP_SIZES)

    class Sun { var x = 0f; var y = 0f; var z = 0f; var light = 1f }

    /** The limb's highest point is at ([cx], [cy] - [radius]). [cx] is the place without parallax. */
    fun draw(
        canvas: Canvas, k: RenderKit, f: Frame, cx: Float, cy: Float, shiftX: Float, radius: Float, spin: Float, sun: Sun,
    ) {
        val data = maps ?: Maps().also { maps = it }
        val wide = 1000f + MARGIN * 2f
        val deep = f.h * 0.5f + MARGIN * 2f
        val columns = (150 + 130 * f.detail).toInt()
        val unit = wide / columns
        val rows = (deep / unit).toInt() + 1
        val resized = buffer.ensure(columns, rows)
        if (resized || span != radius || tall != f.h || originX != cx) {
            span = radius; tall = f.h; originX = cx
            layout(columns, rows, unit, cx, radius)
        }
        palette(f)
        shade(data, spin, sun, f.detail)
        buffer.commit()
        k.additive(k.fill, true)
        val left = -MARGIN + shiftX
        val top = cy - radius - PEEK
        buffer.draw(canvas, left, top, left + columns * unit, top + rows * unit, k.fill)
        k.reset(k.fill)
        drawCities(canvas, k, data, cx + shiftX, cy, radius, spin, sun, f)
    }

    private fun layout(columns: Int, rows: Int, unit: Float, cx: Float, radius: Float) {
        val n = columns * rows
        nx = FloatArray(n); ny = FloatArray(n); nz = FloatArray(n); u = FloatArray(n); v = FloatArray(n)
        for (row in 0 until rows) for (column in 0 until columns) {
            val at = row * columns + column
            val x = (-MARGIN + (column + 0.5f) * unit - cx) / radius
            val y = (radius + PEEK - (row + 0.5f) * unit) / radius
            val d = 1f - x * x - y * y
            // Zero marks sky.
            if (d <= 0f) { nz[at] = 0f; continue }
            nx[at] = x; ny[at] = y; nz[at] = -sqrt(d)
            val a = x * AX + y * AY + nz[at] * AZ
            val b = x * BX + y * BY + nz[at] * BZ
            val c = x * CX + y * CY + nz[at] * CZ
            u[at] = atan2(c, b) / TURN * WIDTH
            v[at] = (asin(a.coerceIn(-1f, 1f)) / LATITUDE * 0.5f + 0.5f) * (HEIGHT - 2)
        }
    }

    private fun palette(f: Frame) {
        unpack(mix(mix(f.c0, f.c1, 0.42f), Color.BLACK, 0.12f), ocean)
        unpack(mix(mix(f.c1, f.c2, 0.62f), Color.BLACK, 0.42f), land)
        unpack(mix(f.c1, Color.WHITE, 0.78f), cloud)
        unpack(f.c2, dusk)
        unpack(mix(f.c2, Color.WHITE, 0.18f), lamp)
        unpack(mix(f.c1, Color.WHITE, 0.2f), moon)
    }

    private fun shade(data: Maps, spin: Float, sun: Sun, detail: Float) {
        val pixels = buffer.pixels
        val turn = spin / TURN * WIDTH
        // Light comes over the limb, so cloud tops shade the side that faces the viewer.
        val towardV = sun.x * 2.4f
        for (at in pixels.indices) {
            val z = nz[at]
            if (z == 0f) { pixels[at] = BLACK; continue }
            val lit = nx[at] * sun.x + ny[at] * sun.y + z * sun.z
            val pu = u[at] - turn; val pv = v[at]
            // Clouds pack below pixel size near the limb, so ease them toward an even veil.
            val clear = smooth(-z * 3.2f)
            val density = 0.42f + (data.read(data.clouds, pu, pv) - 0.42f) * clear
            val night = smooth((0.05f - lit) * 7f)
            // Moonlight keeps a trace of form on the dark side.
            val glow = data.read(data.glow, pu, pv) * night * (1f - 0.7f * density) * (0.4f - 0.6f * z)
            val trace = 0.075f * density * (0.4f - 0.6f * z)
            for (i in 0..2) tone[i] = moon[i] * trace + lamp[i] * glow * 0.55f
            if (lit > -0.14f) {
                val behind = 0.42f + (data.read(data.clouds, pu - 2.6f, pv + towardV) - 0.42f) * clear
                val shadow = data.read(data.clouds, pu - 5f, pv + towardV * 2f)
                val ground = data.read(data.ground, pu, pv)
                val day = smooth((lit + 0.02f) * 3.4f)
                // Grazing light turns red through the thick air at the terminator.
                val low = exp(-(lit - 0.03f) * (lit - 0.03f) * 95f)
                val relief = (0.62f + (density - behind) * 2.5f * clear).coerceIn(0.12f, 1.7f)
                val coast = smooth((ground - 0.52f) * 14f)
                val under = (1f - 0.62f * shadow) * day
                val thick = density * density * (3f - 2f * density)
                for (i in 0..2) {
                    val base = (ocean[i] + (land[i] - ocean[i]) * coast) * under
                    val top = (cloud[i] * day * 0.80f + dusk[i] * low * 0.95f) * relief
                    tone[i] += base + (top - base) * thick + dusk[i] * low * 0.13f
                }
            }
            // The limb itself belongs to the atmosphere, so the sphere's pixel edge never shows.
            val edge = smooth(-z * 9f - 0.35f) * sun.light
            pixels[at] = BLACK or (Light3.shoulder(tone[0] * edge) shl 16) or
                (Light3.shoulder(tone[1] * edge) shl 8) or Light3.shoulder(tone[2] * edge)
        }
    }

    /** Street lights are points on the sphere: they crowd together and dim toward the limb. */
    private fun drawCities(canvas: Canvas, k: RenderKit, data: Maps, cx: Float, cy: Float, radius: Float, spin: Float, sun: Sun, f: Frame) {
        dotCount.fill(0)
        val cosine = cos(spin); val sine = sin(spin)
        val count = (CITY_DOTS * (0.4f + 0.6f * f.detail)).toInt()
        for (i in 0 until count) {
            val a = data.cityA[i]
            val b = data.cityB[i] * cosine - data.cityC[i] * sine
            val c = data.cityB[i] * sine + data.cityC[i] * cosine
            val z = a * AZ + b * BZ + c * CZ
            if (z > -0.12f) continue
            val x = a * AX + b * BX + c * CX
            val y = a * AY + b * BY + c * CY
            if (x * sun.x + y * sun.y + z * sun.z > -0.03f) continue
            val bin = min(LAMP_SIZES - 1, (data.cityLight[i] * (0.35f - 0.9f * z) * LAMP_SIZES).toInt())
            val at = dotCount[bin]
            dots[bin][at] = cx + x * radius; dots[bin][at + 1] = cy - y * radius
            dotCount[bin] = at + 2
        }
        val paint = k.dots
        k.additive(paint, true)
        for (bin in 0 until LAMP_SIZES) {
            paint.color = alpha(mix(f.c2, Color.WHITE, 0.12f + 0.16f * bin), ((88 + 44 * bin) * sun.light).toInt())
            paint.strokeWidth = 1.5f + 0.5f * bin
            canvas.drawPoints(dots[bin], 0, dotCount[bin], paint)
        }
        k.reset(paint)
    }

    private fun unpack(color: Int, into: FloatArray) {
        into[0] = Color.red(color).toFloat(); into[1] = Color.green(color).toFloat(); into[2] = Color.blue(color).toFloat()
    }

    fun release() {
        maps = null
        buffer.release()
        nx = FloatArray(0); ny = nx; nz = nx; u = nx; v = nx
    }

    private class Maps {
        val clouds = FloatArray(WIDTH * HEIGHT)
        val ground = FloatArray(WIDTH * HEIGHT)
        val glow = FloatArray(WIDTH * HEIGHT)
        val cityA = FloatArray(CITY_DOTS)
        val cityB = FloatArray(CITY_DOTS)
        val cityC = FloatArray(CITY_DOTS)
        val cityLight = FloatArray(CITY_DOTS)

        init {
            val weather = SpaceNoise(819)
            val soil = SpaceNoise(3301)
            for (row in 0 until HEIGHT) for (column in 0 until WIDTH) {
                val x = column / UNIT; val y = row / UNIT
                val at = row * WIDTH + column
                // Longitude wraps, so the last stretch dissolves into the first.
                val over = smooth((column - WIDTH * 0.9f) / (WIDTH * 0.1f))
                var c = sky(weather, x, y); var g = soil.fractal(x * 0.9f, y * 0.9f)
                if (over > 0f) {
                    c += (sky(weather, x - WIDTH / UNIT, y) - c) * over
                    g += (soil.fractal((x - WIDTH / UNIT) * 0.9f, y * 0.9f) - g) * over
                }
                clouds[at] = c; ground[at] = g
            }
            settle()
        }

        /** Cloud cover sheared into streets and wound up around a few storms. */
        private fun sky(noise: SpaceNoise, x0: Float, y0: Float): Float {
            var x = x0; var y = y0
            var eye = 0f
            for (i in 0 until STORMS) {
                val dx = x - (1.4f + i * 2.1f); val dy = y - (0.9f + 2.9f * fraction(i * 71 + 9))
                val d = dx * dx + dy * dy
                if (d > 2f) continue
                val reach = exp(-d * 3.4f)
                val twist = 3.4f * reach * if (i % 2 == 0) 1f else -1f
                val c = cos(twist); val s = sin(twist)
                x += dx * c - dy * s - dx; y += dx * s + dy * c - dy
                eye += reach
            }
            val bendX = noise.fractal(x * 1.1f + 40f, y * 1.3f + 9f) - 0.5f
            val bendY = noise.fractal(x * 1.2f - 11f, y * 1.2f + 27f) - 0.5f
            // Turn the lattice so its grid never lines up with the horizon.
            val px = x * 0.83f - y * 0.56f + bendX * 1.15f; val py = x * 0.56f + y * 0.83f + bendY * 1.15f
            val body = noise.fractal(px * 2.3f, py * 2.9f)
            val cells = noise.fractal(px * 9.7f + bendY * 2f, py * 11.3f + 31f)
            return smooth((body * 0.60f + cells * 0.40f + eye * 0.05f - 0.43f) * 4.2f)
        }

        /** Towns on dry land, strung together by roads. */
        private fun settle() {
            var n = 0
            var town = 0
            var lastX = 0f; var lastY = 0f
            while (n < CITY_DOTS && town < 9000) {
                val s = town++ * 613 + 17
                val px = fraction(s) * WIDTH; val py = (0.05f + 0.90f * fraction(s + 1)) * HEIGHT
                if (read(ground, px, py) < 0.465f) continue
                val size = 1.5f + 15f * fraction(s + 2) * fraction(s + 3) * fraction(s + 4)
                val people = (6 + size * size * 0.9f).toInt()
                for (i in 0 until people) {
                    val a = fraction(s + 100 + i * 3) * TURN
                    val d = size * fraction(s + 101 + i * 3) * (0.2f + 0.8f * fraction(s + 102 + i * 3))
                    n = light(n, px + d * cos(a), py + d * sin(a), 0.2f + 0.8f * fraction(s + 700 + i) * (1.1f - d / size))
                }
                val dx = px - lastX; val dy = py - lastY
                val gap = sqrt(dx * dx + dy * dy)
                if (gap < 190f) for (i in 0 until (gap / 3.2f).toInt()) {
                    val q = i * 3.2f / gap
                    val sway = 5f * sin(q * 5f + s)
                    n = light(n, lastX + dx * q + sway, lastY + dy * q - sway, 0.22f + 0.34f * fraction(s + 900 + i))
                }
                lastX = px; lastY = py
                halo(px, py, 1.5f + size * 0.7f)
            }
        }

        private fun light(n: Int, x: Float, y: Float, level: Float): Int {
            if (n >= CITY_DOTS) return n
            val lat = (y / (HEIGHT - 2) - 0.5f) * 2f * LATITUDE
            val lon = x / WIDTH * TURN
            cityA[n] = sin(lat); cityB[n] = cos(lat) * cos(lon); cityC[n] = cos(lat) * sin(lon)
            cityLight[n] = level
            return n + 1
        }

        private fun halo(x: Float, y: Float, size: Float) {
            val r = (size * 2f).toInt() + 1
            for (dy in -r..r) for (dx in -r..r) {
                val row = y.toInt() + dy
                if (row !in 0 until HEIGHT) continue
                val at = row * WIDTH + ((x.toInt() + dx) and (WIDTH - 1))
                val d = (dx * dx + dy * dy) / (size * size)
                glow[at] = max(glow[at], 0.42f * exp(-d * 1.8f))
            }
        }

        fun read(from: FloatArray, x: Float, y: Float): Float {
            val left = floor(x).toInt()
            val yy = y.coerceIn(0f, HEIGHT - 2f)
            val top = yy.toInt()
            val fx = x - left; val fy = yy - top
            val l = left and (WIDTH - 1); val r = left + 1 and (WIDTH - 1)
            val a = top * WIDTH; val b = a + WIDTH
            val near = from[a + l] + (from[a + r] - from[a + l]) * fx
            val far = from[b + l] + (from[b + r] - from[b + l]) * fx
            return near + (far - near) * fy
        }
    }

    private companion object {
        const val BLACK = -0x1000000
        const val TURN = (PI * 2).toFloat()
        const val WIDTH = 1024
        const val HEIGHT = 268
        /** Map texels per noise unit. */
        const val UNIT = 64f
        /** Half of the latitude range the maps cover, in radians. */
        const val LATITUDE = 0.82f
        const val STORMS = 7
        const val CITY_DOTS = 18000
        const val LAMP_SIZES = 4
        const val MARGIN = 34f
        const val PEEK = 8f

        // Globe axes in view space: A is the spin axis, B points up at longitude zero and C at the viewer.
        const val AX = 0.9535f; const val AY = 0.2861f; const val AZ = 0.0953f
        const val BX = -0.2874f; const val BY = 0.9578f; const val BZ = 0f
        const val CX = 0.0913f; const val CY = 0.0274f; const val CZ = -0.9954f
    }
}
