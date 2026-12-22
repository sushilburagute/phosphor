package dev.sush.phosphor.render

import android.graphics.Canvas
import dev.sush.phosphor.model.Scene
import android.graphics.Color
import androidx.core.graphics.withTranslation
import dev.sush.phosphor.render.RenderKit.Companion.alpha
import dev.sush.phosphor.render.RenderKit.Companion.fraction
import dev.sush.phosphor.render.RenderKit.Companion.mix
import dev.sush.phosphor.render.RenderKit.Companion.smooth
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.sin

internal class OrbitScene(k: RenderKit, @Suppress("UNUSED_PARAMETER") cacheBands: Boolean) {
    private val kit = OrbitKit(k)
    private val exposure = OrbitExposure(kit)
    private val threshold = OrbitThreshold(kit)
    private val ringfall = OrbitRingfall(kit)
    private val firstLight = OrbitFirstLight(kit)
    private val nebula = OrbitNebula(kit)
    private val horizon = OrbitEventHorizon(kit)
    private val skyline = OrbitSkyline(kit)

    fun draw(canvas: Canvas, f: Frame, variant: Scene) {
        when (variant) {
            Scene.THRESHOLD -> threshold.draw(canvas, f)
            Scene.RINGFALL -> ringfall.draw(canvas, f)
            Scene.FIRST_LIGHT -> firstLight.draw(canvas, f)
            Scene.NEBULA -> nebula.draw(canvas, f)
            Scene.EXPOSURE -> exposure.draw(canvas, f)
            Scene.EVENT_HORIZON -> horizon.draw(canvas, f)
            Scene.SKYLINE -> skyline.draw(canvas, f)
            else -> error("Unexpected orbit: $variant")
        }
    }

    fun release() {
        exposure.release()
        threshold.release()
        ringfall.release()
        firstLight.release()
        nebula.release()
        horizon.release()
        skyline.release()
    }
}

/** Sky layers and the walking figure shared by the orbit scenes. */
internal class OrbitKit(val k: RenderKit) {
    private val shade = Surface3(4, 6)

    /** A cast shadow from the feet at [x], [y] that widens and dissolves toward its far end. */
    fun shadow(canvas: Canvas, x: Float, y: Float, dx: Float, dy: Float, near: Float, far: Float, opacity: Int) {
        val n = 1f / hypot(dx, dy).coerceAtLeast(1e-3f)
        for (j in 0 until 6) {
            val q = j / 5f
            val half = (near + (far - near) * q) * 0.5f
            for (i in 0..3) {
                val at = j * 4 + i
                // The outer columns are clear, which softens the sides as well.
                val side = (i - 1.5f) / 1.5f * half * if (i == 0 || i == 3) 1.3f else 1.8f
                shade.screen[at * 2] = x + dx * q - dy * n * side
                shade.screen[at * 2 + 1] = y + dy * q + dx * n * side
                shade.colors[at] = alpha(Color.BLACK, if (i == 0 || i == 3) 0 else (opacity * (1f - q) * (1f - 0.4f * q)).toInt())
            }
        }
        k.reset(k.fill)
        shade.draw(canvas, k.fill)
        k.reset(k.fill)
    }

    /**
     * A tiny lone walker in a long coat, seen from the side and facing right when [facing] is 1.
     * [x], [y] is the point between the feet and [phase] runs once per pair of steps.
     */
    fun walker(canvas: Canvas, x: Float, y: Float, height: Float, phase: Float, facing: Float, color: Int) {
        val u = height / 100f
        val swing = sin(phase)
        val rise = abs(cos(phase)) * 1.6f * u
        val s = k.stroke
        val p = k.fill
        k.reset(s); k.reset(p)
        s.color = color
        p.color = color
        canvas.withTranslation(x, y) {
            scale(facing, 1f)
            val hipY = -47f * u - rise
            for (side in -1..1 step 2) {
                val reach = side * swing
                val foot = reach * 17f * u
                // The trailing heel lifts, and that knee bends forward.
                val lift = maxOf(0f, side * cos(phase)) * 7f * u
                val kneeX = foot * 0.45f + (3.5f + lift / u * 0.7f) * u
                s.strokeWidth = 7.5f * u
                drawLine(0f, hipY, kneeX, -24f * u - lift * 0.5f, s)
                s.strokeWidth = 6f * u
                drawLine(kneeX, -24f * u - lift * 0.5f, foot, -2.5f * u - lift, s)
                drawLine(foot, -2.5f * u - lift, foot + 5f * u, -2f * u - lift, s)
                s.strokeWidth = 5.5f * u
                drawLine(1f * u, -76f * u - rise, -reach * 11f * u, -58f * u - rise, s)
                drawLine(-reach * 11f * u, -58f * u - rise, -reach * 14f * u + 5f * u, -45f * u - rise, s)
            }
            val coat = k.path
            coat.rewind()
            coat.moveTo(-6f * u, -83f * u - rise)
            coat.quadTo(2f * u, -87f * u - rise, 7f * u, -80f * u - rise)
            coat.quadTo(10f * u, -62f * u - rise, 8f * u, -36f * u - rise)
            coat.quadTo(0f, -32f * u - rise, (-11f - 3f * abs(swing)) * u, -34f * u - rise)
            coat.quadTo(-9f * u, -62f * u - rise, -6f * u, -83f * u - rise)
            coat.close()
            drawPath(coat, p)
            drawCircle(2.6f * u, -90f * u - rise, 7f * u, p)
        }
        k.reset(s); k.reset(p)
    }

    /** Bare palette ground. Dark areas stay as black as the palette allows, which OLED panels switch off. */
    fun black(canvas: Canvas, f: Frame) {
        k.reset(k.fill)
        k.fill.color = f.c0
        canvas.drawRect(0f, 0f, 1000f, f.h, k.fill)
        k.reset(k.fill)
    }

    /** Pinpoint stars, each twinkling on its own phase. Day mode prints them as fine ink specks. */
    fun stars(canvas: Canvas, f: Frame, count: Int, top: Float, bottom: Float, depth: Float) {
        val p = k.fill
        p.shader = null
        k.normal(p)
        val n = (count * (0.5f + f.detail * 0.5f)).toInt()
        val reveal = smooth(f.reveal * 1.4f)
        for (i in 0 until n) {
            val x = fraction(i * 13 + 7) * 1040f - 20f + f.shiftX(depth)
            val y = top + fraction(i * 29 + 3) * (bottom - top) + f.shiftY(depth)
            val twinkle = 0.55f + 0.45f * sin(f.t * (1.2f + fraction(i + 99) * 2.5f) + i)
            val size = 0.7f + fraction(i * 5 + 1).pow(3f) * 2.4f
            val tint = fraction(i * 3 + 11)
            p.color = if (f.night) when {
                tint < 0.08f -> f.c2
                tint < 0.22f -> f.c1
                else -> Color.WHITE
            } else if (tint < 0.15f) f.c2 else f.c1
            p.alpha = ((if (f.night) 200f else 120f) * twinkle * reveal).toInt().coerceIn(0, 255)
            canvas.drawCircle(x, y, size, p)
        }
        p.alpha = 255
    }

    fun meteor(canvas: Canvas, f: Frame, period: Float, offset: Float, top: Float, bottom: Float) {
        val t = f.t * 0.44f
        val cycle = ((t + offset) / period).toInt()
        val p = ((t + offset) % period) / 0.22f
        if (t <= 0f || p >= 1f) return
        val sx = 120f + fraction(cycle * 31 + 5) * 760f
        val sy = top + fraction(cycle * 17 + 2) * (bottom - top)
        val dir = if (fraction(cycle * 7) < 0.5f) -1f else 1f
        val travel = 260f * p
        val hx = sx + dir * travel * 0.92f
        val hy = sy + travel * 0.38f
        val life = sin(p * PI.toFloat())
        val s = k.stroke
        k.additive(s, f.night)
        s.color = if (f.night) mix(f.c1, Color.WHITE, 0.5f) else f.c1
        s.alpha = (life * 110f).toInt()
        s.strokeWidth = 2.6f
        canvas.drawLine(hx - dir * 90f * 0.92f, hy - 90f * 0.38f, hx, hy, s)
        s.color = if (f.night) Color.WHITE else f.c2
        s.alpha = (life * 220f).toInt()
        s.strokeWidth = 1.1f
        canvas.drawLine(hx - dir * 40f * 0.92f, hy - 40f * 0.38f, hx, hy, s)
        k.reset(s)
    }
}
