package dev.sush.phosphor.render

import androidx.core.graphics.withClip

import android.graphics.Canvas
import android.graphics.Color
import androidx.core.graphics.withTranslation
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
        canvas.withClip(-50f, -50f, 1050f, horizon) {
            if (f.night) {
                // The distant floor lights converge toward the figure. Two shafts of
                // scattered blue light separate that silhouette from the outer bowl.
                val vanishingX = 500f + f.shiftX(1f)
                for (side in -1..1 step 2) {
                    canvas.withTranslation(vanishingX + side * 156f, horizon) {
                        scale(1f, h / 2000f)
                        rotate(side * (29f + 6f * sin(f.t * 0.19f) * f.amount))
                        k.glow(canvas, k.glowA, 0f, 0f, 128f, 446f, (117 * reveal).toInt(), RenderKit.Mode.SCREEN)
                        k.glow(canvas, k.glowWhite, 0f, 0f, 61f, 280f, (79 * reveal).toInt(), RenderKit.Mode.SCREEN)
                    }
                }
                k.glow(canvas, k.glowA, 500f, horizon, 960f, h * 0.17f, (133 * reveal).toInt(), RenderKit.Mode.SCREEN)
                k.glow(canvas, k.glowA, 60f, horizon, 360f, h * 0.11f, (134 * reveal).toInt(), RenderKit.Mode.SCREEN)
                k.glow(canvas, k.glowA, 940f, horizon, 360f, h * 0.11f, (134 * reveal).toInt(), RenderKit.Mode.SCREEN)
                k.glow(canvas, k.glowWhite, 500f, horizon, 990f, h * 0.045f, (206 * reveal).toInt(), RenderKit.Mode.SCREEN)
            } else {
                k.glow(canvas, k.glowA, 500f, horizon, 820f, h * 0.28f, (90 * reveal).toInt(), RenderKit.Mode.INK)
            }
        }
        if (f.night) k.glow(canvas, k.glowA, 500f, horizon, 700f, h * 0.035f, (60 * reveal).toInt(), RenderKit.Mode.SCREEN)

        // The upper halves of the rings rise out of the horizon. Light packets travel around them.
        val skyClip = canvas.save()
        canvas.clipRect(0f, 0f, 1000f, horizon)
        val rings = (36 * (0.6f + f.detail * 0.4f)).toInt()
        val p = k.dots
        k.additive(p, f.night)
        val cx = 505f + sin(f.t * 0.18f) * 60f * f.amount
        val width = 1f + f.depth * .92f
        val curvature = .94f + .64f * f.variation(289)
        val travel = (f.t * (.12f + .55f * f.amount)) % 1f
        val yaw = .28f * f.offsetX + .34f * sin(f.t * .34f) * f.amount
        val pulse = if (f.liveColors) .5f + .5f * sin(f.t * .41f) * f.amount else 0f
        for (ring in 0 until rings) {
            val q = (ring + travel) / rings
            val size = q / (1f + curvature * (1f - q))
            val rx = (150f + size * 1330f) * width
            val ry = h * (0.025f + size * (0.57f + f.composition * 0.45f))
            val cy = horizon + h * (.03f + q * .09f) + f.shiftY(.3f + q)
            val bank = yaw * (.45f - q * .85f)
            val center = cx + f.shiftX(0.3f + q * 1.2f) + yaw * q * 420f
            val dots = (32 + rx * f.detail * 0.38f).toInt().coerceAtMost(800)
            val start = f.t * (0.08f + q * 0.08f)
            val step = 2f * PI.toFloat() / dots
            val fade = smooth(q * 8f) * smooth((1f - q) * 8f) * (1f - q * 0.48f)
            val beacon = f.t * 1.07f - q * 8.4f
            val wave = smooth(.5f + .5f * cos(q * 12.56f - f.t * 1.18f))
            val tint = if (f.liveColors) mix(f.c1, f.c2, pulse * wave) else f.c1
            var n = 0
            var hot = 0
            for (d in 0 until dots) {
                val angle = start + d * step
                val side = cos(angle)
                val projection = 1f / (1f + yaw * side * q)
                val x = center + side * rx * projection
                if (x < -10f || x > 1010f) continue
                val y = cy + (sin(angle) + side * bank) * ry * projection
                if (y > horizon + 8f || y < -8f) continue
                val lit = sin(angle * 2f - beacon) > 0.89f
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
            p.strokeWidth = (1.9f + q * 3.4f + wave * .85f) * (1.8f - f.detail * 0.8f)
            p.color = tint
            p.alpha = ((if (f.night) 236f else 126f) * reveal * fade).toInt()
            canvas.drawPoints(points, 0, n * 2, p)
            p.color = mix(tint, Color.WHITE, .64f)
            p.alpha = (220f * reveal * fade).toInt()
            p.strokeWidth *= 1.54f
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
        val travel = (f.t * (.12f + 1.25f * f.amount)) % 1f
        val rows = 28
        for (row in 0 until rows) {
            val z = (row + travel) / rows
            val y = horizon + z.pow(1.9f) * (f.h - horizon) * 1.05f
            if (y > f.h + 10f) continue
            val spread = 40f + z * z * 590f
            var n = 0
            for (col in -14..14) {
                val x = 500f + col * spread * 0.16f + f.shiftX(1f + 0.4f * z)
                if (x < -10f || x > 1010f) continue
                points[n * 2] = x; points[n * 2 + 1] = y; n++
            }
            p.strokeWidth = 1.4f + z * 7.5f
            // Colour follows distance, so crossing a row boundary never swaps the inks.
            p.color = mix(f.c1, f.c2, smooth(.5f + .5f * sin(z * 16f - if (f.liveColors) f.t * 1.18f else 0f)))
            // Keep the dock area calm: the floor dims as it approaches the viewer.
            p.alpha = ((if (f.night) 174f else 80f) * (1f - z * 0.65f) * smooth(f.reveal) * smooth(z * 14f)).toInt()
            canvas.drawPoints(points, 0, n * 2, p)
        }
        k.reset(p)
    }

    fun release() = Unit
}
