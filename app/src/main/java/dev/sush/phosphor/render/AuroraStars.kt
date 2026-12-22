package dev.sush.phosphor.render

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import dev.sush.phosphor.render.RenderKit.Companion.fraction
import dev.sush.phosphor.render.RenderKit.Companion.hash
import dev.sush.phosphor.render.RenderKit.Companion.mix
import dev.sush.phosphor.render.RenderKit.Companion.smooth
import kotlin.math.floor
import kotlin.math.sin

/** Stars in three tints and four brightness levels, batched as points, and an occasional meteor. */
internal class AuroraStars(private val k: RenderKit) {
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val points = Array(12) { FloatArray(STARS * 2) }
    private val counts = IntArray(12)

    /** Fill the sky down to [floor], a fraction of the height; [strength] fades them all. */
    fun draw(canvas: Canvas, f: Frame, floor: Float, strength: Float = 1f) {
        val n = (STARS * (0.4f + 0.6f * f.detail)).toInt()
        counts.fill(0)
        val reveal = smooth(f.reveal)
        for (i in 0 until n) {
            // Stars are lit in random order as the sky wakes.
            if (fraction(i * 5 + 1) > reveal) continue
            val x = fraction(i * 17 + 3) * 1010f - 5f + f.shiftX(0.12f)
            val y = fraction(i * 23 + 5).let { it * (0.6f + 0.4f * it) } * f.h * floor * 0.94f + f.shiftY(0.12f)
            val mag = fraction(i * 7 + 11).let { it * it * it }
            val twinkle = 0.7f + 0.3f * sin(f.sky * (1.1f + fraction(i + 99) * 2.6f) + i)
            val level = ((0.25f + 0.75f * mag) * twinkle * 4f).toInt().coerceIn(0, 3)
            val b = hash(i * 3 + 7) % 3 * 4 + level
            val o = counts[b]
            points[b][o] = x; points[b][o + 1] = y
            counts[b] = o + 2
        }
        k.additive(dot, true)
        for (b in points.indices) {
            if (counts[b] == 0) continue
            val level = b % 4
            dot.color = when (b / 4) { 0 -> Color.WHITE; 1 -> COOL; else -> WARM }
            dot.strokeWidth = 1.5f + level * 0.75f
            dot.alpha = ((60 + level * 55) * strength).toInt()
            canvas.drawPoints(points[b], 0, counts[b], dot)
        }
        meteor(canvas, f, strength)
        k.reset(dot)
    }

    /** Now and then a meteor scratches across the upper sky; deterministic in animation time. */
    private fun meteor(canvas: Canvas, f: Frame, strength: Float) {
        val period = 7.3f
        val n = floor(f.sky / period).toInt()
        val u = (f.sky - n * period) / 0.9f
        if (u > 1f || fraction(n * 13 + 1) < 0.35f) return
        val dx = if (fraction(n * 3 + 4) > 0.5f) 0.86f else -0.86f
        val dy = 0.5f
        val swell = sin(u * 3.1416f)
        val tail = 160f * swell
        val hx = 120f + 760f * fraction(n * 5 + 2) + dx * 420f * u
        val hy = f.h * (0.05f + 0.24f * fraction(n * 7 + 3)) + dy * 420f * u
        dot.color = Color.WHITE
        for (seg in 0 until 6) {
            val a = seg / 6f * tail; val b = (seg + 1) / 6f * tail
            dot.alpha = ((1f - seg / 6f) * 200f * swell * strength).toInt()
            dot.strokeWidth = 2.4f * (1f - seg / 6f * 0.7f)
            canvas.drawLine(hx - dx * a, hy - dy * a, hx - dx * b, hy - dy * b, dot)
        }
        k.glow(canvas, k.glowWhite, hx, hy, 14f, 14f, (180f * swell * strength).toInt(), RenderKit.Mode.ADD)
    }

    private companion object {
        const val STARS = 460
        val COOL = mix(Color.WHITE, 0xFF9CC8FF.toInt(), 0.7f)
        val WARM = mix(Color.WHITE, 0xFFFFD2A0.toInt(), 0.6f)
    }
}
