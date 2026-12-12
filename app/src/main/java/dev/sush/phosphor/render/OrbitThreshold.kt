package dev.sush.phosphor.render

import android.graphics.Canvas
import android.graphics.Color
import dev.sush.phosphor.render.RenderKit.Companion.alpha
import dev.sush.phosphor.render.RenderKit.Companion.mix
import dev.sush.phosphor.render.RenderKit.Companion.smooth
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin

internal class OrbitThreshold(private val orbit: OrbitKit) {
    private val k = orbit.k
    private val points = FloatArray(4096)

    fun draw(canvas: Canvas, f: Frame) {
        val h = f.h
        val horizon = h * 0.819f
        val reveal = smooth(f.reveal)
        orbit.stars(canvas, f, 260, 0f, horizon - h * 0.25f, 0.2f)

        orbit.meteor(canvas, f, 23f, 9f, h * 0.02f, h * 0.24f)

        // A pale bowl of light rising from the horizon behind the figure; the floor stays dark.
        val sky = canvas.save()
        canvas.clipRect(-50f, -50f, 1050f, horizon)
        if (f.night) {
            // The distant floor lights converge toward the figure. Two shafts of
            // scattered blue light separate that silhouette from the outer bowl.
            val vanishingX = 500f + f.shiftX(1f)
            for (side in -1..1 step 2) {
                val shaft = canvas.save()
                canvas.translate(vanishingX + side * 156f, horizon)
                canvas.scale(1f, h / 2000f)
                canvas.rotate(side * (29f + 6f * sin(f.t * 0.19f) * f.amount))
                k.glow(canvas, k.glowA, 0f, 0f, 128f, 446f, (117 * reveal).toInt(), RenderKit.Mode.SCREEN)
                k.glow(canvas, k.glowWhite, 0f, 0f, 61f, 280f, (79 * reveal).toInt(), RenderKit.Mode.SCREEN)
                canvas.restoreToCount(shaft)
            }
            k.glow(canvas, k.glowA, 500f, horizon, 960f, h * 0.17f, (133 * reveal).toInt(), RenderKit.Mode.SCREEN)
            k.glow(canvas, k.glowA, 60f, horizon, 360f, h * 0.11f, (134 * reveal).toInt(), RenderKit.Mode.SCREEN)
            k.glow(canvas, k.glowA, 940f, horizon, 360f, h * 0.11f, (134 * reveal).toInt(), RenderKit.Mode.SCREEN)
            k.glow(canvas, k.glowWhite, 500f, horizon, 990f, h * 0.045f, (206 * reveal).toInt(), RenderKit.Mode.SCREEN)
        } else {
            k.glow(canvas, k.glowA, 500f, horizon, 820f, h * 0.28f, (90 * reveal).toInt(), RenderKit.Mode.INK)
        }
        canvas.restoreToCount(sky)
        if (f.night) k.glow(canvas, k.glowA, 500f, horizon, 700f, h * 0.035f, (60 * reveal).toInt(), RenderKit.Mode.SCREEN)

        // The upper halves of the rings rise out of the horizon. Light packets travel around them.
        val skyClip = canvas.save()
        canvas.clipRect(0f, 0f, 1000f, horizon)
        val rings = (36 * (0.6f + f.detail * 0.4f)).toInt()
        val p = k.dots
        k.additive(p, f.night)
        val cx = 505f + sin(f.t * 0.18f) * 60f * f.amount
        val travel = (f.t * 0.14f) % 1f
        for (ring in 0 until rings) {
            val q = (ring + travel) / rings
            val size = q.pow(1.25f)
            val rx = 150f + size * 1330f
            val ry = h * (0.025f + size * (0.57f + f.composition * 0.45f))
            val cy = horizon + h * (0.03f + q * 0.09f) + f.shiftY(0.3f + q)
            val center = cx + f.shiftX(0.3f + q * 1.2f)
            val dots = (32 + rx * f.detail * 0.38f).toInt()
            val start = f.t * (0.08f + q * 0.08f)
            val step = 2f * PI.toFloat() / dots
            val fade = smooth(q * 8f) * smooth((1f - q) * 8f) * (1f - q * 0.48f)
            val beacon = f.t * 0.72f - q * 6.3f
            var n = 0
            var hot = 0
            for (d in 0 until dots) {
                val angle = start + d * step
                val x = center + cos(angle) * rx
                if (x < -10f || x > 1010f) continue
                val y = cy + sin(angle) * ry
                if (y > horizon + 8f || y < -8f) continue
                val lit = sin(angle * 2f - beacon) > 0.96f
                if (lit) {
                    points[1600 + hot * 2] = x
                    points[1600 + hot * 2 + 1] = y
                    hot++
                } else {
                    points[n * 2] = x
                    points[n * 2 + 1] = y
                    n++
                }
            }
            p.strokeWidth = (1.75f + q * 2.5f) * (1.8f - f.detail * 0.8f)
            p.color = f.c1
            p.alpha = ((if (f.night) 208f else 126f) * reveal * fade).toInt()
            canvas.drawPoints(points, 0, n * 2, p)
            p.color = if (ring % 4 == 0) f.c2 else mix(f.c1, if (f.night) Color.WHITE else f.c2, 0.68f)
            p.alpha = (220f * reveal * fade).toInt()
            p.strokeWidth *= 1.35f
            canvas.drawPoints(points, 1600, hot * 2, p)
        }
        canvas.restoreToCount(skyClip)
        k.reset(p)

        orbit.horizonLine(canvas, f, horizon, reveal, 1f)
        k.glow(canvas, k.glowB, 500f, horizon + 8f, 842f, 27f, (182 * reveal).toInt(), k.modeFor(f))
        floor(canvas, f, horizon)
        val stride = sin(f.t * 3.1f) * if (f.amount > 0f && f.t != 0f) 1f else 0f
        k.figure(canvas, 500f + f.shiftX(1f), horizon + 1f, 38f,
            if (f.night) 0xFF000000.toInt() else alpha(f.c1, 240), stride)
    }

    /** A perspective field of dots below the horizon, drifting slowly toward the viewer. */
    private fun floor(canvas: Canvas, f: Frame, horizon: Float) {
        val p = k.dots
        k.additive(p, f.night)
        val travel = (f.t * 0.12f) % 1f
        val rows = 20
        for (row in 0 until rows) {
            val z = (row + travel) / rows
            val y = horizon + z.pow(1.9f) * (f.h - horizon) * 1.05f
            if (y > f.h + 10f) continue
            val spread = 40f + z * 520f
            var n = 0
            for (col in -14..14) {
                val x = 500f + col * spread * 0.16f + f.shiftX(1f + 0.4f * z)
                if (x < -10f || x > 1010f) continue
                points[n * 2] = x; points[n * 2 + 1] = y; n++
            }
            p.strokeWidth = 1.4f + z * 7.5f
            // Colour follows distance, so crossing a row boundary never swaps the inks.
            p.color = mix(f.c1, f.c2, smooth(0.5f + 0.5f * sin(z * 31f)))
            // Keep the dock area calm: the floor dims as it approaches the viewer.
            p.alpha = ((if (f.night) 174f else 80f) * (1f - z * 0.65f) * smooth(f.reveal) * smooth(z * 14f)).toInt()
            canvas.drawPoints(points, 0, n * 2, p)
        }
        k.reset(p)
    }

}
