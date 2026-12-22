package dev.sush.phosphor.render

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import androidx.core.graphics.withTranslation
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
            c.withTranslation(x + f.shiftX(size) + 47f * sin(phase * 0.35f), f.h * y + f.shiftY(size) + 35f * cos(phase)) {
                scale(size, size)
                rotate(if (i % 2 == 0) 22f else -16f)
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
                    drawPath(path, line)
                }
                val h = 192f - 26f * sin(phase)
                path.rewind()
                path.moveTo(-r, 0f)
                path.cubicTo(-r, -h, r, -h, r, 0f)
                path.cubicTo(r * 0.72f, 52f, -r * 0.72f, 52f, -r, 0f)
                body.color = alpha(tint, 58)
                drawPath(path, body)
                line.color = alpha(mix(tint, Color.WHITE, 0.55f), 224)
                line.strokeWidth = 3.2f
                drawPath(path, line)
                for (j in -16..16) {
                    val u = j / 16f
                    path.rewind()
                    path.moveTo(0f, -h * 0.75f)
                    path.cubicTo(r * u, -h * 0.75f, r * u, -48f, r * u, 38f * (1f - u * u))
                    line.strokeWidth = if (j % 4 == 0) 3.1f else 1.2f
                    line.color = alpha(mix(tint, Color.WHITE, 0.4f), if (j % 4 == 0) 166 else 75)
                    drawPath(path, line)
                    body.color = mix(tint, Color.WHITE, 0.65f)
                    drawCircle(r * u, 38f * (1f - u * u), if (j % 4 == 0) 5f else 2f, body)
                }
            }
        }
    }

    fun release() = Unit
}
