package dev.sush.phosphor.render

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Path
import androidx.core.graphics.withRotation
import androidx.core.graphics.withTranslation
import dev.sush.phosphor.render.RenderKit.Companion.alpha
import dev.sush.phosphor.render.RenderKit.Companion.fraction
import dev.sush.phosphor.render.RenderKit.Companion.mix
import dev.sush.phosphor.render.RenderKit.Companion.smooth
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.sin

/** An orbital sunrise over a turning Earth, seen through the full depth of its atmosphere. */
internal class OrbitFirstLight(private val orbit: OrbitKit) {
    private val k = orbit.k
    private val globe = OrbitGlobe()
    private val sun = OrbitGlobe.Sun()
    private val air = Surface3(AIR_COLUMNS, LAYERS.size)
    private val hot = IntArray(LAYERS.size)
    private val cold = IntArray(LAYERS.size)
    private val craft = buildCraft()
    private var ember = 0

    fun draw(canvas: Canvas, f: Frame) {
        val limb = f.h * 0.553f + f.shiftY(0.40f)
        val shiftX = f.shiftX(0.40f)
        val earthX = CENTER + shiftX
        val earthY = limb + RADIUS
        val angle = -98f + 44f * f.composition + 14f * f.variation(271) + 3.2f * sin(f.t * 0.06f) * f.amount
        val radians = angle * RADIANS
        val light = (0.10f + 0.90f * smooth(f.reveal)) * (0.84f + 0.16f * f.amount)
        val depth = 75f * (f.h / 1400f).coerceIn(0.42f, 1f)
        val sunX = earthX + (RADIUS + depth * 0.62f) * cos(radians)
        val sunY = earthY + (RADIUS + depth * 0.62f) * sin(radians)

        orbit.stars(canvas, f, 150, 0f, limb - depth * 2.4f, 0.12f)
        k.glow(canvas, k.glowA, sunX, sunY, 640f, depth * 4.6f, (74 * light).toInt(), RenderKit.Mode.ADD)
        k.fill.color = mix(f.c0, Color.BLACK, 0.72f)
        canvas.drawCircle(earthX, earthY, RADIUS, k.fill)

        // The sun stands behind the planet, so daylight only wraps around the near edge.
        sun.x = 0.85f * cos(radians); sun.y = -0.52f * sin(radians); sun.z = 0.854f
        sun.light = light
        globe.draw(canvas, k, f, CENTER, earthY, shiftX, RADIUS, 2.35f + 3f * f.variation(88) + f.t * 0.0065f * f.amount, sun)

        drawAir(canvas, f, earthX, earthY, angle, depth, light)
        drawStrata(canvas, f, earthX, earthY, angle, depth)
        canvas.withRotation(angle + 90f, sunX, sunY) {
            k.glow(canvas, k.glowB, sunX, sunY, 330f, depth * 1.5f, (120 * light).toInt(), RenderKit.Mode.SCREEN)
            k.glow(canvas, k.glowWhite, sunX, sunY, 300f, depth * 0.34f, (170 * light).toInt(), RenderKit.Mode.SCREEN)
            k.glow(canvas, k.glowWhite, sunX, sunY, depth * 1.7f, depth * 1.5f, (255 * light).toInt(), RenderKit.Mode.ADD)
        }
        drawCraft(canvas, f, earthX, earthY, depth, sunX, sunY, light)
    }

    /** Dust, haze, a thin stratospheric line, then the clear blue: each shell has its own color. */
    private fun drawAir(canvas: Canvas, f: Frame, x: Float, y: Float, angle: Float, depth: Float, light: Float) {
        ember = vivid(f.c2)
        for (j in LAYERS.indices) {
            hot[j] = tint(f, HOT_HUE[j], HOT[j])
            cold[j] = tint(f, COLD_HUE[j], COLD[j])
        }
        for (i in 0 until AIR_COLUMNS) {
            val a = LEFT + (RIGHT - LEFT) * i / (AIR_COLUMNS - 1)
            val away = abs(a - angle)
            val near = exp(-away * away / 300f)
            val level = (0.13f + 0.87f * exp(-away / 21f)) * light
            // Scattering makes the lit air look several times deeper toward the sun.
            val thick = depth * (0.30f + 0.70f * exp(-away * away / 900f))
            val c = cos(a * RADIANS); val s = sin(a * RADIANS)
            for (j in LAYERS.indices) {
                val at = j * AIR_COLUMNS + i
                val r = RADIUS + LAYERS[j] * thick
                air.screen[at * 2] = x + r * c
                air.screen[at * 2 + 1] = y + r * s
                air.colors[at] = dim(mix(cold[j], hot[j], near), level + (1f - level) * near * light)
            }
        }
        k.additive(k.fill, true)
        k.fill.alpha = 255
        air.draw(canvas, k.fill)
        k.reset(k.fill)
    }

    /** Hue 0 is the warm color, 1 the cool one, and fractions above 2 lift the warm toward white, above 3 the cool. */
    private fun tint(f: Frame, hue: Float, level: Float): Int {
        val color = when {
            hue >= 3f -> mix(f.c1, Color.WHITE, hue - 3f)
            hue >= 2f -> mix(f.c2, Color.WHITE, hue - 2f)
            else -> mix(ember, f.c1, hue)
        }
        return dim(color, level)
    }

    /** Low air filters the warm color down to its purest hue. */
    private fun vivid(color: Int): Int {
        val r = Color.red(color); val g = Color.green(color); val b = Color.blue(color)
        val grey = minOf(r, g, b) * 0.85f
        val gain = maxOf(r, g, b) / (maxOf(r, g, b) - grey).coerceAtLeast(1f)
        return Color.rgb(((r - grey) * gain).toInt(), ((g - grey) * gain * 0.86f).toInt(), ((b - grey) * gain).toInt())
    }

    private fun dim(color: Int, level: Float): Int {
        val l = level.coerceIn(0f, 1f)
        return Color.rgb((Color.red(color) * l).toInt(), (Color.green(color) * l).toInt(), (Color.blue(color) * l).toInt())
    }

    /** Cloud decks seen edge on are thin dark bars in front of the orange air. */
    private fun drawStrata(canvas: Canvas, f: Frame, x: Float, y: Float, angle: Float, depth: Float) {
        val p = k.stroke
        for (i in 0 until STRATA) {
            val a = LEFT + 6f + ((fraction(i * 57 + 4) * 68f + f.t * 0.05f * f.amount * (0.6f + fraction(i + 31))) % 68f)
            val away = abs(a - angle)
            val thick = depth * (0.30f + 0.70f * exp(-away * away / 900f))
            val r = RADIUS + thick * (0.02f + 0.36f * fraction(i * 19 + 7))
            val sweep = 1.2f + 5.5f * fraction(i * 23 + 2)
            val edge = smooth(minOf(a - LEFT - 6f, LEFT + 74f - a) * 0.4f)
            val ink = (45 + 90 * fraction(i * 3 + 1)) * exp(-away * away / 700f) * edge
            p.color = alpha(mix(f.c0, f.c2, 0.10f), ink.toInt())
            k.rect.set(x - r, y - r, x + r, y + r)
            // Two passes taper the ends like a lens.
            p.strokeWidth = thick * (0.014f + 0.026f * fraction(i * 41))
            canvas.drawArc(k.rect, a - sweep * 0.5f, sweep, false, p)
            p.strokeWidth *= 2f
            canvas.drawArc(k.rect, a - sweep * 0.31f, sweep * 0.56f, false, p)
        }
        k.reset(p)
    }

    /** A small observatory crosses the glow as a silhouette, its sunward edges catching light. */
    private fun drawCraft(canvas: Canvas, f: Frame, x: Float, y: Float, depth: Float, sunX: Float, sunY: Float, light: Float) {
        val pass = (0.33f + f.t * 0.010f * f.amount) % 1f
        val a = (LEFT + (RIGHT - LEFT) * pass) * RADIANS
        val r = RADIUS + depth * 1.75f
        val cx = x + r * cos(a); val cy = y + r * sin(a)
        val tilt = a / RADIANS + 90f - 17f
        // The sun's side of the craft, in its own turned frame.
        val side = if ((sunX - cx) * cos(tilt * RADIANS) + (sunY - cy) * sin(tilt * RADIANS) >= 0f) 1f else -1f
        // Away from the glow the craft drops into shadow and only blocks stars.
        val away = (hypot(sunX - cx, sunY - cy) / 330f).coerceAtMost(2.5f)
        val gleam = light * exp(-away * away)
        val p = k.stroke
        canvas.withTranslation(cx, cy) {
            rotate(tilt)
            val size = depth / 75f
            scale(size, size)
            k.fill.color = mix(mix(f.c0, f.c1, 0.10f), Color.BLACK, 0.35f)
            drawPath(craft, k.fill)
            p.color = mix(f.c1, Color.WHITE, 0.25f)
            p.alpha = (130 * gleam).toInt()
            p.strokeWidth = 0.7f
            for (wing in WINGS) for (rib in 1..3) {
                val at = wing + rib * 6.5f
                drawLine(at + 1.4f, -5.2f, at - 1.4f, 5.2f, p)
            }
            p.color = mix(f.c2, Color.WHITE, 0.55f)
            p.alpha = (255 * gleam).toInt()
            p.strokeWidth = 1.1f
            drawLine(side * 5f, -8.5f, side * 5f, 9f, p)
            drawLine(-34f + 1.4f, 5.6f, -8.5f, 5.6f, p)
            drawLine(8.5f, 5.6f, 34f - 1.4f, 5.6f, p)
            k.reset(p)
        }
    }

    /** A telescope tube with a flared hood, two slanted solar wings on booms and a dish below. */
    private fun buildCraft() = Path().apply {
        addRect(-5f, -9f, 5f, 9.5f, Path.Direction.CW)
        moveTo(-5f, -9f); lineTo(-7f, -14.5f); lineTo(4f, -16.5f); lineTo(5f, -9f); close()
        addRect(-9f, -0.8f, 9f, 0.8f, Path.Direction.CW)
        for (left in WINGS) {
            moveTo(left + 1.4f, -5.6f); lineTo(left + 27.4f, -5.6f); lineTo(left + 24.6f, 5.6f); lineTo(left - 1.4f, 5.6f); close()
        }
        addRect(-0.6f, 9f, 0.6f, 13f, Path.Direction.CW)
        addOval(-3.8f, 11.6f, 3.8f, 14.6f, Path.Direction.CW)
    }

    fun release() = globe.release()

    private companion object {
        const val RADIANS = (PI / 180.0).toFloat()
        const val RADIUS = 1040f
        const val CENTER = 640f
        /** Visible stretch of the limb, in degrees. */
        const val LEFT = -138f
        const val RIGHT = -58f
        const val AIR_COLUMNS = 81
        /** Left edges of the craft's two wings. */
        val WINGS = floatArrayOf(-34f, 8f)
        const val STRATA = 34
        /** Shell heights in multiples of the local depth, then color and strength toward and away from the sun. */
        val LAYERS = floatArrayOf(-0.62f, -0.34f, -0.12f, 0.02f, 0.14f, 0.25f, 0.31f, 0.36f, 0.46f, 0.62f, 0.86f, 1.10f, 1.45f, 1.95f, 2.7f, 3.9f)
        val HOT = floatArrayOf(0f, 0.07f, 0.30f, 0.62f, 0.95f, 0.88f, 0.42f, 0.90f, 1f, 1f, 1f, 0.92f, 0.62f, 0.32f, 0.12f, 0f)
        val HOT_HUE = floatArrayOf(0f, 0f, 0f, 0f, 0f, 0.0f, 0f, 2.1f, 2.45f, 2.75f, 3.95f, 3.62f, 3.25f, 1f, 1f, 1f)
        val COLD = floatArrayOf(0f, 0.03f, 0.10f, 0.30f, 0.52f, 0.46f, 0.26f, 0.55f, 0.85f, 0.95f, 0.78f, 0.52f, 0.28f, 0.13f, 0.05f, 0f)
        val COLD_HUE = floatArrayOf(0f, 0f, 0f, 0.1f, 0.25f, 0.4f, 0.6f, 0.8f, 3.15f, 3.3f, 3.1f, 1f, 1f, 1f, 1f, 1f)
    }
}
