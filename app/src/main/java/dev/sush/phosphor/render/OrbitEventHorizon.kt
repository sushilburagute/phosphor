package dev.sush.phosphor.render

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Shader
import dev.sush.phosphor.render.RenderKit.Companion.alpha
import dev.sush.phosphor.render.RenderKit.Companion.fraction
import dev.sush.phosphor.render.RenderKit.Companion.mix
import dev.sush.phosphor.render.RenderKit.Companion.smooth
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/** A black disc over a sea of clouds. Its rim burns brightest where it meets the horizon. */
internal class OrbitEventHorizon(private val orbit: OrbitKit) {
    private val k = orbit.k
    private val clouds = OrbitCloudSea()
    private val view = OrbitCloudSea.View()
    private val rim = Surface3(RIM_COLUMNS, STOPS.size)
    private val rimColors = IntArray(STOPS.size * 2)
    private var bands: Array<Bitmap>? = null
    private val vertices = FloatArray((SEGMENTS + 1) * (BAND_ROWS + 1) * 2)
    private val tints = IntArray((SEGMENTS + 1) * (BAND_ROWS + 1))
    private var haze: Shader? = null
    private var hazeKey = 0L
    private var coolColor = 0
    private var warmColor = 0

    fun draw(canvas: Canvas, f: Frame) {
        val portrait = smooth((f.h - 700f) / 900f)
        val light = (0.08f + 0.92f * smooth(f.reveal)) * (0.8f + 0.2f * f.amount)
        val horizon = f.h * (0.802f - 0.06f * f.depth) + f.shiftY(0.10f)
        val radius = min(500f, f.h * 0.37f) * (1f + 0.85f * f.composition)
        val cx = 640f - 20f * portrait + 70f * f.variation(41) + f.shiftX(0.22f)
        val cy = horizon - radius * 1.045f + f.shiftY(0.18f)
        // The burning point wanders along the rim, and the horizon glare follows it.
        val burn = (112f + 7f * sin(f.t * 0.11f) * f.amount) * RADIANS
        val glareX = cx + radius * 0.92f * cos(burn)
        if (coolColor != f.c1 || warmColor != f.c2) {
            bands = null
            coolColor = f.c1; warmColor = f.c2
        }

        orbit.stars(canvas, f, 90, 0f, horizon, 0.06f)
        drawHaze(canvas, f, horizon, light)
        k.fill.color = mix(f.c0, Color.BLACK, 0.9f)
        canvas.drawCircle(cx, cy, radius + 1f, k.fill)
        drawTrails(canvas, f, cx, cy, radius, burn, light, horizon + 20f)
        drawRim(canvas, f, cx, cy, radius, burn, light)

        val pulse = light * (0.94f + 0.06f * sin(f.t * 0.7f) * f.amount)
        val reach = min(1f, f.h / 1500f)
        k.glow(canvas, k.glowB, glareX, horizon, 430f, 120f * reach, (150 * pulse).toInt(), RenderKit.Mode.ADD)
        k.glow(canvas, k.glowA, glareX, horizon, 1250f, 74f * reach, (200 * pulse).toInt(), RenderKit.Mode.ADD)
        k.glow(canvas, k.glowWhite, glareX, horizon, 980f, 30f * reach, (255 * pulse).toInt(), RenderKit.Mode.ADD)
        k.glow(canvas, k.glowWhite, glareX, horizon - 6f, 270f, 66f * reach, (215 * pulse).toInt(), RenderKit.Mode.ADD)

        view.horizon = horizon
        view.bottom = f.h + 8f
        view.focal = maxOf((f.h - horizon) * 1.35f, 300f)
        view.relief = 1f + 0.75f * f.depth
        view.cameraX = 3.1f + 9f * f.variation(977) + f.shiftX(1f) * 0.012f
        view.travel = 4.2f + f.t * 0.17f * f.amount
        view.lightX = glareX
        view.light = pulse
        clouds.draw(canvas, f, view, k.fill)
        // Glare spills over the farthest crests.
        k.glow(canvas, k.glowA, glareX, horizon, 1300f, 92f * reach, (150 * pulse).toInt(), RenderKit.Mode.SCREEN)
        k.glow(canvas, k.glowWhite, glareX, horizon + 2f, 1050f, 44f * reach, (235 * pulse).toInt(), RenderKit.Mode.SCREEN)
        k.glow(canvas, k.glowB, glareX, horizon + 30f * reach, 420f, 110f * reach, (70 * pulse).toInt(), RenderKit.Mode.SCREEN)
    }

    /** Air scattering above the deck. */
    private fun drawHaze(canvas: Canvas, f: Frame, horizon: Float, light: Float) {
        val key = (f.c1.toLong() shl 32) xor (f.h * 4f).toLong()
        val span = f.h * 0.30f
        val shader = haze?.takeIf { hazeKey == key } ?: LinearGradient(0f, 0f, 0f, span,
            intArrayOf(alpha(f.c1, 0), alpha(f.c1, 22), alpha(f.c1, 70), alpha(mix(f.c1, Color.WHITE, 0.25f), 165)),
            floatArrayOf(0f, 0.45f, 0.8f, 1f), Shader.TileMode.CLAMP).also { haze = it; hazeKey = key }
        k.fill.shader = shader
        k.fill.alpha = (255 * light).toInt()
        canvas.save()
        canvas.translate(0f, horizon - span)
        canvas.drawRect(0f, 0f, 1000f, span + 10f, k.fill)
        canvas.restore()
        k.reset(k.fill)
    }

    /**
     * Streams of light around the disc. Behind it they are lensed into circles, and in front they
     * flatten and sweep across its lower face.
     */
    private fun drawTrails(canvas: Canvas, f: Frame, cx: Float, cy: Float, radius: Float, burn: Float, light: Float, floor: Float) {
        val inks = bands ?: bakeTrails(f).also { bands = it }
        val paint = k.fill
        k.additive(paint, true)
        canvas.save()
        canvas.clipRect(0f, 0f, 1000f, floor)
        for (band in inks.indices) {
            val inner = BAND_EDGES[band]; val outer = BAND_EDGES[band + 1]
            val turn = f.t * f.amount * 0.052f / ((inner + outer) * 0.5f).pow(1.4f)
            var at = 0
            for (j in 0..BAND_ROWS) {
                val rho = inner + (outer - inner) * j / BAND_ROWS
                for (i in 0..SEGMENTS) {
                    val a = 2f * PI.toFloat() * i / SEGMENTS + turn
                    val c = cos(a); val s = sin(a)
                    val front = smooth(s * 1.15f + 0.1f)
                    val flat = 1f - front * (0.36f - 0.16f * (rho - 1f)).coerceAtLeast(0.05f)
                    val x = rho * c; val y = rho * s * flat
                    vertices[at * 2] = cx + radius * (x * TILT_COS - y * TILT_SIN)
                    vertices[at * 2 + 1] = cy + radius * (x * TILT_SIN + y * TILT_COS)
                    val facing = 0.5f + 0.5f * cos(a - burn)
                    val glow = (0.36f + 0.64f * facing * facing) * light
                    // The tail of a stream fades as it climbs away from the burning point.
                    // The first stream has no hard edge where it crosses the face of the disc.
                    val lip = if (band == 0 && j == 0) 1f - front else 1f
                    tints[at++] = grey(glow * lip)
                }
            }
            canvas.drawBitmapMesh(inks[band], SEGMENTS, BAND_ROWS, vertices, 0, tints, 0, paint)
        }
        canvas.restore()
        k.reset(paint)
    }

    private fun grey(v: Float): Int { val c = (v * 255f).toInt().coerceIn(0, 255); return Color.rgb(c, c, c) }

    private fun bakeTrails(f: Frame): Array<Bitmap> {
        val noise = SpaceNoise(4127)
        val pale = mix(f.c1, Color.WHITE, 0.45f)
        return Array(BAND_EDGES.size - 1) { band ->
            val pixels = IntArray(INK_WIDTH * INK_HEIGHT)
            for (row in 0 until INK_HEIGHT) {
                val v = (row + 0.5f) / INK_HEIGHT
                val rho = BAND_EDGES[band] + (BAND_EDGES[band + 1] - BAND_EDGES[band]) * v
                val s = band * 1000 + row
                val groove = fraction(s * 3 + 77).pow(2.2f)
                val plate = noise.sample(rho * 31f, 3.5f)
                val sheet = noise.sample(rho * 9f, 11.5f)
                val ember = exp(-((rho - 1.02f) / 0.10f).pow(2)) * 1.1f + exp(-((rho - 1.42f) / 0.05f).pow(2)) * 0.9f
                val blue = exp(-((rho - 1.24f) / 0.12f).pow(2)) + 0.55f * exp(-(rho - 1f) * 0.45f)
                val tint = mix(if (fraction(s + 5) > 0.8f) pale else f.c1, f.c2, ember / (ember + blue))
                val level = (ember + blue) * (0.10f + 0.90f * plate * plate + 0.75f * groove) * (0.35f + 0.9f * sheet)
                // Bands feather into each other because neighbors turn at different speeds.
                val edge = smooth(min(v, 1f - v) * 9f + if (band == 0 && v < 0.5f) 1f else 0f)
                val phase = fraction(s + 311) * 6.2832f
                val wide = noise.sample(rho * 14f, 40f) * 6.2832f
                for (x in 0 until INK_WIDTH) {
                    val a = x * 6.2832f / INK_WIDTH
                    val arc = 0.42f + 0.34f * cos(a - wide) + 0.24f * cos(a * 2f - phase)
                    val l = (level * edge * (0.12f + arc) * 0.62f).coerceIn(0f, 1f)
                    pixels[row * INK_WIDTH + x] = mix(Color.BLACK, tint, l)
                }
            }
            // Loose grains of light caught in the stream.
            for (i in 0 until 620) {
                val s = band * 4000 + i
                val x = (fraction(s + 21) * INK_WIDTH).toInt() % INK_WIDTH
                val y = 2 + (fraction(s + 20021) * (INK_HEIGHT - 4)).toInt()
                val tint = when { i % 5 == 0 -> f.c2; i % 3 == 0 -> Color.WHITE; else -> pale }
                val l = 0.25f + 0.75f * fraction(s + 40021)
                for (d in 0..(if (l > 0.8f) 1 else 0)) {
                    val at = y * INK_WIDTH + (x + d) % INK_WIDTH
                    pixels[at] = mix(pixels[at], tint, l)
                }
            }
            Bitmap.createBitmap(pixels, INK_WIDTH, INK_HEIGHT, Bitmap.Config.ARGB_8888)
        }
    }

    /** The crescent: white hot at the edge, ember on the inside, blue haze outside. */
    private fun drawRim(canvas: Canvas, f: Frame, cx: Float, cy: Float, radius: Float, burn: Float, light: Float) {
        rimPalette(f)
        val count = STOPS.size
        for (i in 0 until RIM_COLUMNS) {
            val a = 2f * PI.toFloat() * i / (RIM_COLUMNS - 1)
            val facing = 0.5f + 0.5f * cos(a - burn)
            val heat = facing.pow(3.2f)
            val flow = 1f + 0.10f * sin(a * 7f - f.t * 0.5f) * f.amount
            val width = radius * (0.007f + 0.056f * heat) * flow
            val level = (0.10f + 0.90f * facing.pow(1.5f)) * light
            val c = cos(a); val s = sin(a)
            for (j in 0 until count) {
                val at = j * RIM_COLUMNS + i
                val r = radius + STOPS[j] * width
                rim.screen[at * 2] = cx + r * c
                rim.screen[at * 2 + 1] = cy + r * s
                rim.colors[at] = scaled(mix(rimColors[j], rimColors[count + j], smooth(heat * 2.6f)), level)
            }
        }
        k.additive(k.fill, true)
        k.fill.alpha = 255
        rim.draw(canvas, k.fill)
        k.reset(k.fill)
    }

    /** First the cool far side of the rim, then the burning side. */
    private fun rimPalette(f: Frame) {
        for (j in STOPS.indices) {
            rimColors[j] = scaled(mix(f.c1, Color.WHITE, COOL_WHITE[j]), COOL[j])
            val hue = mix(f.c2, f.c1, HOT_BLUE[j])
            rimColors[STOPS.size + j] = scaled(mix(hue, Color.WHITE, HOT_WHITE[j]), HOT[j])
        }
    }

    private fun scaled(color: Int, level: Float): Int {
        val l = level.coerceIn(0f, 1f)
        return Color.rgb((Color.red(color) * l).toInt(), (Color.green(color) * l).toInt(), (Color.blue(color) * l).toInt())
    }

    fun release() {
        clouds.release()
        bands = null
        haze = null
    }

    private companion object {
        const val RADIANS = (PI / 180.0).toFloat()
        const val RIM_COLUMNS = 121
        const val SEGMENTS = 72
        const val BAND_ROWS = 2
        const val INK_WIDTH = 1024
        const val INK_HEIGHT = 100
        val BAND_EDGES = floatArrayOf(1.0f, 1.22f, 1.5f, 1.9f, 2.5f, 3.4f)
        val TILT_COS = cos(-16f * RADIANS)
        val TILT_SIN = sin(-16f * RADIANS)
        /** Radial stops of the rim in multiples of its local width, from inside the disc outward. */
        val STOPS = floatArrayOf(-6f, -3.4f, -1.8f, -0.8f, -0.25f, 0f, 0.45f, 0.9f, 1.3f, 1.9f, 2.8f, 4f, 6f, 10f)
        val HOT = floatArrayOf(0f, 0.09f, 0.28f, 0.62f, 0.95f, 1f, 1f, 1f, 0.95f, 0.70f, 0.42f, 0.26f, 0.12f, 0f)
        val HOT_WHITE = floatArrayOf(0f, 0f, 0f, 0.05f, 0.45f, 1f, 1f, 0.92f, 0.45f, 0.12f, 0.05f, 0.05f, 0f, 0f)
        val HOT_BLUE = floatArrayOf(0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0.08f, 0.55f, 0.95f, 1f, 1f)
        val COOL = floatArrayOf(0f, 0.05f, 0.10f, 0.22f, 0.55f, 1f, 1f, 0.75f, 0.55f, 0.42f, 0.34f, 0.26f, 0.15f, 0f)
        val COOL_WHITE = floatArrayOf(0f, 0f, 0f, 0.1f, 0.4f, 0.9f, 0.85f, 0.5f, 0.3f, 0.15f, 0.05f, 0f, 0f, 0f)
    }
}
