package dev.sush.phosphor.render

import android.graphics.Canvas
import androidx.core.graphics.withTranslation
import kotlin.math.cos
import kotlin.math.sin

/** Woven light and film burns. */
internal class SilkStudies(private val k: RenderKit) {
    private val ribbons = SilkRibbons(k)

    fun silk(c: Canvas, f: Frame) = ribbons.draw(c, f)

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
