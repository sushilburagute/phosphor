package dev.sush.phosphor.render

import android.graphics.Canvas
import android.graphics.Color
import dev.sush.phosphor.render.RenderKit.Companion.fraction
import dev.sush.phosphor.render.RenderKit.Companion.mix
import dev.sush.phosphor.render.RenderKit.Companion.smooth
import kotlin.math.pow
import kotlin.math.sin

/**
 * Pillars of dust in front of lit gas. Two gas depths are recombined every frame, and the solid
 * dust is baked as relief that really turns toward, and shadows itself from, the star behind it.
 */
internal class OrbitNebula(private val orbit: OrbitKit) {
    private val k = orbit.k
    private val gas = NebulaGas()
    private val bokeh = Bokeh()
    private var pillars: NebulaDust? = null
    private var bank: NebulaDust? = null
    private var key = 0L

    fun draw(canvas: Canvas, f: Frame) {
        val t = f.t
        val energy = f.amount
        val light = (0.06f + 0.94f * smooth(f.reveal)) * (0.78f + 0.22f * energy)
        val pulse = light * (0.90f + 0.10f * sin(t * 0.55f + 1.2f) * energy)
        val scene = (f.c0.toLong() * 31 + f.c1) * 31 + f.c2 + (f.h * 8f).toLong() * 7919 + f.seed * 104729L
        if (scene != key) { key = scene; pillars = null; bank = null }
        val star = STAR_X + 120f * f.variation(5)
        val starX = star + f.shiftX(0.42f)
        val starY = f.h * STAR_Y + f.shiftY(0.42f)

        gas.draw(canvas, f, star, f.h * STAR_Y, pulse, k.fill)
        orbit.stars(canvas, f, 170, 0f, f.h, 0.10f)
        clusters(canvas, f, light)

        val size = (f.h / 1500f).coerceIn(0.45f, 1f)
        k.glow(canvas, k.glowA, starX, starY, 350f * size, 270f * size, (90 * pulse).toInt(), RenderKit.Mode.ADD)
        glint(canvas, starX, starY, 74f * size, pulse)
        glint(canvas, 214f + f.shiftX(0.30f), f.h * 0.335f + f.shiftY(0.30f), 26f * size, light * (0.75f + 0.25f * sin(t * 0.74f)))
        glint(canvas, 838f + f.shiftX(0.52f), f.h * 0.545f + f.shiftY(0.52f), 34f * size, light * (0.8f + 0.2f * sin(t * 0.61f + 2f)))

        // The slider raises the dust. It grows from below the frame, so only its height changes.
        val rise = 1f + 0.62f * f.composition
        val columns = pillars ?: NebulaDust(f, false, star, f.h * STAR_Y).also { pillars = it }
        columns.draw(canvas, f, k.fill, 0.86f, rise, (255 * (0.35f + 0.65f * light)).toInt())
        // Heated haze boils off the lit faces and spills in front of them.
        k.glow(canvas, k.glowB, starX - 150f * size, starY + 150f * size, 380f * size, 250f * size,
            (46 * pulse).toInt(), RenderKit.Mode.SCREEN)
        val front = bank ?: NebulaDust(f, true, star, f.h * STAR_Y).also { bank = it }
        front.draw(canvas, f, k.fill, 1.45f, 1f + 0.5f * f.composition, (255 * (0.5f + 0.5f * light)).toInt())
        motes(canvas, f, light)
    }

    /** Young stars at a middle depth, between the gas and the dust that hides them. */
    private fun clusters(canvas: Canvas, f: Frame, light: Float) {
        val p = k.fill
        k.additive(p, true)
        val count = (90 * (0.5f + 0.5f * f.detail)).toInt()
        for (i in 0 until count) {
            val s = i * 379 + 4001
            val x = -40f + 1080f * fraction(s) + f.shiftX(0.45f)
            val y = f.h * (0.30f + 0.52f * fraction(s + 1)) + f.shiftY(0.45f)
            val twinkle = 0.7f + 0.3f * sin(f.t * (0.6f + fraction(s + 2)) + i)
            p.color = mix(if (i % 5 == 0) f.c2 else f.c1, Color.WHITE, 0.55f)
            p.alpha = (235 * twinkle * light).toInt()
            canvas.drawCircle(x, y, 0.9f + 2.3f * fraction(s + 3).pow(4f), p)
        }
        k.reset(p)
    }

    /** Loose dust close to the lens, far out of focus. */
    private fun motes(canvas: Canvas, f: Frame, light: Float) {
        for (i in 0 until 11) {
            val s = i * 733 + 61
            val near = 1.6f + 1.4f * fraction(s + 2)
            val x = -60f + 1120f * fraction(s) + 26f * sin(f.t * 0.07f * near + i) * f.amount + f.shiftX(near)
            val y = f.h * (0.30f + 0.62f * fraction(s + 1)) + 18f * sin(f.t * 0.09f + i * 2f) * f.amount + f.shiftY(near)
            bokeh.draw(canvas, k, i % 2, if (i % 2 == 0) f.c2 else f.c1, x, y, 3.2f, 5f * near, (150 * light).toInt())
        }
    }

    private fun glint(canvas: Canvas, x: Float, y: Float, radius: Float, light: Float) {
        k.glow(canvas, k.glowA, x, y, radius, radius, (170 * light).toInt(), RenderKit.Mode.ADD)
        k.glow(canvas, k.glowWhite, x, y, radius * 1.5f, radius * 0.035f, (190 * light).toInt(), RenderKit.Mode.ADD)
        k.glow(canvas, k.glowWhite, x, y, radius * 0.035f, radius * 1.3f, (190 * light).toInt(), RenderKit.Mode.ADD)
        k.glow(canvas, k.glowWhite, x, y, radius * 0.28f, radius * 0.28f, (255 * light).toInt(), RenderKit.Mode.ADD)
    }

    fun release() {
        gas.release()
        bokeh.release()
        pillars = null
        bank = null
    }

    private companion object {
        /** The star that lights everything, between two label rows. */
        const val STAR_X = 640f
        const val STAR_Y = 0.426f
    }
}
