package dev.sush.phosphor.render

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import dev.sush.phosphor.render.RenderKit.Companion.alpha
import dev.sush.phosphor.render.RenderKit.Companion.fraction
import dev.sush.phosphor.render.RenderKit.Companion.mix
import kotlin.math.cos
import kotlin.math.sin

internal class Underwater(private val k: RenderKit) {
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val body = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()

    private fun plankton(c: Canvas, f: Frame) {
        for (i in 0 until (120 + 240 * f.detail).toInt()) {
            val d = fraction(i + 832)
            val x = fraction(i + 52) * 1200f - 100f + f.shiftX(d * 1.8f)
            val height = f.h + 120f
            val y = ((fraction(i + 461) * height - f.t * f.amount * d * 18f) % height + height) % height - 60f
            body.color = alpha(mix(f.c1, Color.WHITE, d), (d * 144).toInt())
            c.drawCircle(x, y, 0.5f + d * d * 2.6f, body)
            if (i % 19 == 0) k.glow(c, k.glowA, x, y, 15f, 15f, 75)
        }
    }

    fun jellies(c: Canvas, f: Frame) {
        val t = f.t * f.amount
        k.glow(c, k.glowA, 250f, f.h * 0.11f, 780f, f.h * 0.62f, 48)
        plankton(c, f)
        for (i in 0..4) {
            val phase = t * 0.75f + i * 2f
            val size = (0.32f + i * i * 0.045f) * (1f + f.composition * 0.95f)
            val x = when (i) { 0 -> 310f; 1 -> 790f; 2 -> 715f; 3 -> 168f; else -> 545f }
            val y = when (i) { 0 -> 0.28f; 1 -> 0.19f; 2 -> 0.69f; 3 -> 0.58f; else -> 0.42f }
            val save = c.save()
            c.translate(x + f.shiftX(size) + 47f * sin(phase * 0.35f), f.h * y + f.shiftY(size) + 35f * cos(phase))
            c.scale(size, size)
            c.rotate(if (i % 2 == 0) 22f else -16f)
            val r = 172f + 18f * sin(phase)
            val tint = if (i % 2 == 0) f.c1 else f.c2
            k.glow(c, if (i % 2 == 0) k.glowA else k.glowB, 0f, -30f, 285f, 253f, 80)
            // Slow waves travel down the trailing arms behind the translucent bell.
            for (j in 0..26) {
                val origin = (fraction(j + 681) - 0.5f) * r * 1.45f
                val length = 150f + fraction(j + 618) * 470f
                line.strokeWidth = if (j % 6 == 0) 5f else 1.4f
                line.color = alpha(mix(f.c2, tint, fraction(j + 25)), 80 + j * 3)
                path.rewind()
                path.moveTo(origin, 0f)
                for (p in 1..40) {
                    val u = p / 40f
                    val yy = u * length
                    path.lineTo(origin + u * (74f * sin(0.014f * yy - phase) +
                        23f * sin(0.027f * yy - phase + j) + 7f * cos(yy * 0.12f + j)), yy)
                }
                c.drawPath(path, line)
            }
            val h = 192f - 26f * sin(phase)
            path.rewind()
            path.moveTo(-r, 0f)
            path.cubicTo(-r, -h, r, -h, r, 0f)
            path.cubicTo(r * 0.72f, 52f, -r * 0.72f, 52f, -r, 0f)
            body.color = alpha(tint, 58)
            c.drawPath(path, body)
            line.color = alpha(mix(tint, Color.WHITE, 0.55f), 224)
            line.strokeWidth = 3.2f
            c.drawPath(path, line)
            for (j in -16..16) {
                val u = j / 16f
                path.rewind()
                path.moveTo(0f, -h * 0.75f)
                path.cubicTo(r * u, -h * 0.75f, r * u, -48f, r * u, 38f * (1f - u * u))
                line.strokeWidth = if (j % 4 == 0) 3.1f else 1.2f
                line.color = alpha(mix(tint, Color.WHITE, 0.4f), if (j % 4 == 0) 166 else 75)
                c.drawPath(path, line)
                body.color = mix(tint, Color.WHITE, 0.65f)
                c.drawCircle(r * u, 38f * (1f - u * u), if (j % 4 == 0) 5f else 2f, body)
            }
            c.restoreToCount(save)
        }
    }

    fun caustics(c: Canvas, f: Frame) {
        val t = f.t * f.amount * 0.37f
        val step = 155f + 112f * f.composition
        val save = c.save()
        c.translate(f.shiftX(1f), f.shiftY(1f))
        k.glow(c, k.glowB, 750f, f.h * 0.51f, 1180f, f.h * 0.56f, 130)
        k.glow(c, k.glowA, 130f, f.h * 0.28f, 740f, f.h * 0.53f, 90)
        // Warp both families of lines by the same displacement field so intersections stay attached.
        for (axis in 0..1) {
            val across = if (axis == 0) f.h else 1000f
            val along = if (axis == 0) 1000f else f.h
            for (row in -3..(across / step).toInt() + 3) {
                val at = row * step
                path.rewind()
                for (i in -22..(along / 14f).toInt() + 22) {
                    val x = if (axis == 0) i * 14f else at
                    val y = if (axis == 0) at else i * 14f
                    val u = x / step
                    val v = y / step
                    val dx = step * (0.39f * sin(v * 2.2f + u + t) + 0.17f * sin(v * 3.1f - u * 0.62f - t))
                    val dy = step * (0.38f * cos(u * 2.5f - v - t) + 0.22f * cos(v * 2.61f + u + t))
                    if (i == -22) path.moveTo(x + dx, y + dy) else path.lineTo(x + dx, y + dy)
                }
                val light = (0.69f + 0.31f * sin(t + row * 3f + axis))
                for (pass in 0..3) {
                    line.strokeWidth = when (pass) { 0 -> 35f; 1 -> 17f; 2 -> 8f; else -> 2.7f }
                    line.color = alpha(mix(f.c1, Color.WHITE, pass * 0.125f), ((12 + pass * pass * 12) * light).toInt())
                    c.drawPath(path, line)
                }
            }
        }
        c.restoreToCount(save)
        plankton(c, f)
    }
}
