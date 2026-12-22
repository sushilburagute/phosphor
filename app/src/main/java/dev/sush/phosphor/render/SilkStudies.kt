package dev.sush.phosphor.render

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import androidx.core.graphics.withTranslation
import dev.sush.phosphor.render.RenderKit.Companion.alpha
import dev.sush.phosphor.render.RenderKit.Companion.fraction
import dev.sush.phosphor.render.RenderKit.Companion.mix
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/** Woven light and film burns. */
internal class SilkStudies(private val k: RenderKit) {
    private val pen = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val path = Path()

    fun silk(c: Canvas, f: Frame) {
        val t = f.t * f.amount * 0.28f
        c.withTranslation(500f + f.shiftX(1f), f.h * 0.5f + f.shiftY(1f)) {
            rotate(-37f)
            val twist = 370f + f.composition * 330f
            val threads = (90 + f.detail * 135f).toInt()
            for (side in -1..1 step 2) {
                val tint = if (side == 1) f.c1 else f.c2
                val offset = side * 141f + sin(t) * 95f
                k.glow(c, if (side == 1) k.glowA else k.glowB, 0f, offset, 1210f, 460f, 59)
                for (i in 0..threads) {
                    val u = i.toFloat() / threads
                    val y = offset + (u - 0.5f) * 555f
                    val bend = side * twist * (0.6f + 0.4f * cos(t + 3f * u))
                    val crest = 1f - abs(2f * u - 1f)
                    pen.strokeWidth = 590f / threads
                    pen.color = alpha(mix(tint, Color.WHITE, crest * crest * 0.27f),
                        (crest * (28f + 46f * crest + 19f * fraction(77 + i))).toInt())
                    path.rewind()
                    path.moveTo(-1550f, y - bend)
                    path.cubicTo(-340f, y + bend * 2.6f, 240f, offset - bend * 2.3f - y, 1550f, y + bend)
                    drawPath(path, pen)
                }
            }
        }
    }

    fun film(c: Canvas, f: Frame) {
        val t = f.t * f.amount * 0.24f
        val exposure = 1f + f.composition
        c.withTranslation(f.shiftX(1f), f.shiftY(1f)) {
            val y = f.h * (0.53f + 0.13f * sin(t))
            k.glow(c, k.glowA, -180f, y, exposure * 1120f, f.h * 0.77f, 192)
            k.glow(c, k.glowB, -45f, y, exposure * 198f, f.h * 0.44f, 215)
            k.glow(c, k.glowA, 1120f, f.h - y, exposure * 484f, f.h * 0.63f, 175)
            rotate(-23f, 400f, y)
            for (i in 0..6) {
                val x = -320f + i * 178f + 74f * cos(t + i * 0.6f)
                val h = y + 243f * sin(i * 0.8f - t)
                k.glow(c, k.glowA, x, h, 268f, 870f, (80f * exposure).toInt(), RenderKit.Mode.SCREEN)
                k.glow(c, k.glowB, x, h, 34f, 508f, (85f * exposure).toInt(), RenderKit.Mode.SCREEN)
                k.glow(c, k.glowWhite, x, h, 4f, 368f, (146f * exposure).toInt())
            }
        }
    }

    fun release() = Unit
}
