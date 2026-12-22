package dev.sush.phosphor.render

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import dev.sush.phosphor.render.RenderKit.Companion.alpha
import dev.sush.phosphor.render.RenderKit.Companion.mix
import dev.sush.phosphor.render.RenderKit.Companion.smooth
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * One mountain range above the lake: a height field marched front to back once, then drawn as a
 * picture. The cool light of the sky is baked in one buffer and the ember light behind the pass
 * in another, so the glow can breathe without marching the slopes again.
 */
internal class OrbitRange(private val index: Int) {
    private val cool = ReliefBuffer()
    private val warm = ReliefBuffer()
    private val top = FloatArray(COLS)
    private val light = Light3()

    /** Parallax depth, larger for the nearer ranges. */
    val near = floatArrayOf(0.35f, 0.75f, 1.35f)[index]
    var rise = 0f; private set

    /** Silhouettes in screen units: the far peaks frame the pass where the glow sits. */
    private fun outline(s: Float) = when (index) {
        0 -> max(peak(s, 0.27f, 0.23f, 1f), max(peak(s, 0.52f, 0.20f, 0.66f), max(peak(s, 0.02f, 0.2f, 0.62f), peak(s, 0.97f, 0.22f, 0.72f))))
        1 -> max(peak(s, 0.90f, 0.27f, 0.78f), max(peak(s, 0.10f, 0.26f, 0.60f), peak(s, 0.42f, 0.22f, 0.30f)))
        else -> max(peak(s, -0.04f, 0.34f, 0.44f), peak(s, 1.07f, 0.27f, 0.42f))
    }

    private fun peak(s: Float, at: Float, half: Float, height: Float): Float {
        val q = (1f - abs(s - at) / half).coerceAtLeast(0f)
        return height * (0.72f * q + 0.28f * q * q)
    }

    fun bake(f: Frame, scale: Float) {
        val lift = floatArrayOf(1f, 0.86f, 0.8f)[index]
        rise = scale * lift
        val height = (rise * 1.12f * DENSITY).toInt().coerceAtLeast(8)
        cool.ensure(COLS, height); warm.ensure(COLS, height)
        cool.pixels.fill(0); warm.pixels.fill(0)
        val noise = SpaceNoise(173 + index * 291 + (f.seed and 4095))
        val slopes = FloatArray(COLS * STEPS)
        for (m in 0 until STEPS) {
            val z = m / (STEPS - 1f)
            // Slopes climb from the shore to the crest line; the back of the range is never seen.
            val climb = smooth(0.06f + z * 0.94f)
            for (c in 0 until COLS) {
                val s = (c / DENSITY - MARGIN) / 1000f
                val x = s * 9f
                val ridge = 1f - abs(2f * noise.fractal(x + 11f, z * 3.2f + 5f) - 1f)
                val gully = 1f - abs(2f * noise.sample(x * 5.3f + 3f, z * 9f + ridge) - 1f)
                slopes[m * COLS + c] = rise * outline(s + (noise.sample(x * 0.9f, z * 2f) - 0.5f) * 0.10f) * climb *
                    (0.42f + 0.62f * ridge.pow(2.2f) + 0.10f * gully)
            }
        }
        light.aim(-0.62f, 0.62f, -0.42f)
        light.colors(mix(f.c1, Color.WHITE, 0.45f), mix(f.c1, Color.WHITE, 0.1f), f.c1)
        light.ambient = 0.34f; light.specular = 0f; light.rimStrength = 0f
        val rock = mix(mix(f.c0, f.c1, 0.42f), Color.GRAY, 0.35f)
        val snow = mix(f.c1, Color.WHITE, 0.72f)
        val air = mix(f.c0, f.c1, 0.34f - 0.10f * index)
        val haze = floatArrayOf(0.52f, 0.26f, 0.06f)[index]
        top.fill(0f)
        for (m in 0 until STEPS) {
            for (c in 0 until COLS) {
                val at = m * COLS + c
                val y = slopes[at] * DENSITY
                if (y <= top[c]) continue
                val l = slopes[if (c == 0) at else at - 1]; val r = slopes[if (c == COLS - 1) at else at + 1]
                val a = slopes[if (m == 0) at else at - COLS]; val b = slopes[if (m == STEPS - 1) at else at + COLS]
                var nx = -(r - l) * DENSITY * 0.5f
                var nz = -(b - a) * STEPS / (rise * 2.6f)
                val n = 1f / sqrt(nx * nx + 1f + nz * nz)
                nx *= n; nz *= n
                val high = slopes[at] / rise
                val cover = smooth((high - 0.34f) * 3f) * smooth((n - 0.42f) * 5f) * (if (index == 2) 0.1f else 0.75f)
                val lit = light.shade(nx, n, nz, mix(rock, snow, cover), 0.55f + 0.45f * smooth(high * 2.5f))
                // Low ground sinks into the haze over the water.
                val fog = haze + (0.55f - 0.16f * index) * exp(-high * 7f)
                val color = mix(lit, air, fog)
                val s = c / DENSITY - MARGIN
                val toSun = ((SUN - s) / 260f).coerceIn(-1f, 1f)
                val glow = max(0f, nx * toSun * 1.25f + n * 0.12f + nz * 0.35f) * exp(-((s - SUN) / 430f).pow(2)) * (1f - 0.3f * haze) +
                    (0.42f - 0.16f * index) * exp(-high * 6f) * exp(-((s - SUN) / 300f).pow(2))
                fill(c, top[c], y, height, color, minOf(glow, 1f), f)
                top[c] = y
            }
        }
        // Light from behind catches the crest.
        val rim = mix(f.c1, Color.WHITE, 0.5f)
        for (c in 0 until COLS) {
            val s = c / DENSITY - MARGIN
            val hot = exp(-((s - SUN) / 330f).pow(2))
            for (d in 0 until 5) {
                val row = height - 1 - (top[c].toInt() - d)
                if (row !in 0 until height) continue
                val at = row * COLS + c
                val edge = (1f - d / 5f).pow(2)
                val old = cool.pixels[at]
                if (Color.alpha(old) > 0) cool.pixels[at] = alpha(mix(old, rim, edge * 0.42f), Color.alpha(old))
                warm.pixels[at] = alpha(f.c2, maxOf(Color.alpha(warm.pixels[at]), (230f * edge * hot).toInt()))
            }
        }
        cool.commit(); warm.commit()
    }

    private fun fill(c: Int, from: Float, to: Float, height: Int, color: Int, glow: Float, f: Frame) {
        for (row in from.toInt()..to.toInt()) {
            val y = height - 1 - row
            if (y < 0) return
            val cover = (to - row).coerceIn(0f, 1f)
            val at = y * COLS + c
            val under = cool.pixels[at]
            cool.pixels[at] = if (Color.alpha(under) == 255) mix(under, color, if (row == from.toInt()) cover * 0.5f else cover)
                else alpha(color, maxOf(Color.alpha(under), (255f * cover).toInt()))
            warm.pixels[at] = alpha(mix(f.c2, Color.WHITE, 0.1f), (235f * glow * cover).toInt())
        }
    }

    fun draw(canvas: Canvas, paint: Paint, shift: Float, base: Float, reveal: Float, heat: Float) {
        val left = shift - MARGIN
        val right = left + COLS / DENSITY
        val up = base - cool.height / DENSITY
        // Wake from a black silhouette rather than a see-through one.
        if (reveal < 1f) {
            paint.colorFilter = PorterDuffColorFilter(alpha(Color.BLACK, (255f * (1f - reveal)).toInt()), PorterDuff.Mode.SRC_ATOP)
        }
        cool.draw(canvas, left, up, right, base, paint)
        paint.colorFilter = null
        paint.alpha = (255f * heat).toInt().coerceIn(0, 255)
        warm.draw(canvas, left, up, right, base, paint)
        paint.alpha = 255
    }

    /** Whether the range covers a point at [x] and [up] units above the shore. */
    fun covers(x: Float, up: Float) = up < top[column(x)] / DENSITY

    fun sample(x: Float, up: Float): Int {
        val row = (cool.height - 1 - (up * DENSITY).toInt()).coerceIn(0, cool.height - 1)
        return cool.pixels[row * COLS + column(x)] or -0x1000000
    }

    private fun column(x: Float) = ((x + MARGIN) * DENSITY).toInt().coerceIn(0, COLS - 1)

    fun release() { cool.release(); warm.release() }

    private companion object {
        const val MARGIN = 90f
        const val DENSITY = 0.8f
        const val COLS = (1180 * DENSITY).toInt()
        const val STEPS = 90
        const val SUN = 700f
    }
}
