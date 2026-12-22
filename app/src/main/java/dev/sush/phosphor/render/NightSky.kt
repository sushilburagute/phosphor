package dev.sush.phosphor.render

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import dev.sush.phosphor.render.RenderKit.Companion.alpha
import dev.sush.phosphor.render.RenderKit.Companion.fraction
import dev.sush.phosphor.render.RenderKit.Companion.mix
import dev.sush.phosphor.render.RenderKit.Companion.smooth
import kotlin.math.sin

internal class NightSky(private val k: RenderKit) {
    private val pen = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()

    // Advance through a star volume. Stars fade at both planes before their depth wraps.
    private fun stars(c: Canvas, f: Frame) {
        val count = (1900 * (0.28f + 0.72f * f.detail)).toInt()
        val drift = f.t * f.amount
        for (i in 0 until count) {
            val depth = (fraction((i + 912) xor f.seed) + drift * .038f) % 1f
            val scale = 1f / (1.08f - .54f * depth)
            val x = 480f + (fraction((i + 42) xor f.seed) - .5f) * 1280f * scale + f.shiftX(depth * 1.65f)
            val y = f.h * (.46f + (fraction((i + 521) xor f.seed) - .5f) * 1.18f * scale) + f.shiftY(depth)
            if (x !in -15f..1015f || y !in -15f..f.h) continue
            val fade = smooth(depth * 8f) * smooth((1f - depth) * 9f)
            val light = fade * (.82f + .18f * sin(drift * 1.7f + i))
            val tint = if (i % 13 == 0) f.c2 else f.c1
            ink.color = alpha(mix(tint, Color.WHITE, depth), (light * (65 + 190 * depth)).toInt())
            c.drawCircle(x, y, .54f + depth * depth * 2.1f, ink)
            if (i % 31 == 0) k.glow(c, k.glowA, x, y, 18f, 18f, (114 * light).toInt())
        }
    }

    fun starfall(c: Canvas, f: Frame) {
        val t = f.t * f.amount
        val angle = -0.83f + f.composition * 1.04f
        val ridge = (0.76f + .09f * f.variation(831)) * f.h
        k.glow(c, k.glowA, 550f + f.shiftX(0.4f), ridge, 1250f, f.h * 0.65f, 128)
        val warmth = if (f.liveColors) .5f + .5f * sin(t * .39f) else 0f
        k.glow(c, k.glowB, 680f + 120f * sin(t * .18f), ridge, 750f, f.h * .16f, (16 + warmth * 78).toInt())
        for (i in 0..54) {
            val x = fraction(i + 536) * 1400f - 200f
            val y = f.h * 0.46f + (x - 500f) * angle + (fraction(i + 106) - 0.5f) * 280f
            val radius = 40f + 244f * fraction(i + 562)
            k.glow(c, if (i % 4 == 0) k.glowB else k.glowA, x + f.shiftX(0.7f) + 22f * sin(t * .18f + i), y, radius, radius, 17)
        }
        stars(c, f)
        // Meteors arrive at different depths and speeds. Tails grow on entry and burn away.
        for (i in 0..4) {
            val depth = fraction((i + 380) xor f.seed)
            val phase = (t * (.165f + .19f * depth) + i * .367f + .25f) % 1f
            val burn = smooth(phase * 7f) * smooth((1f - phase) * 4f)
            val x = 1210f - phase * 1660f + f.shiftX(.5f + 1.6f * depth)
            val y = f.h * (.185f + i * .11f) + (x - 500f) * angle + f.shiftY(depth)
            val length = (150f + 285f * depth) * burn * (1f + f.depth * 1.4f + .62f * f.audio(.12f + i * .17f))
            val tint = mix(f.c1, f.c2, if (i % 2 == 0) .8f else warmth * .62f)
            for (s in 0..23) {
                val u = s / 24f
                val d = u * length
                val next = d + length / 24f
                val opacity = burn * (1f - u) * (1f - u)
                pen.strokeWidth = 10f * (1f - u) + 1f
                pen.color = alpha(tint, (53f * opacity).toInt())
                c.drawLine(x + d, y + d * angle, x + next, y + next * angle, pen)
                pen.strokeWidth = (1.6f + depth * 3.2f) * (1f - u)
                pen.color = alpha(mix(Color.WHITE, tint, u * 3f), (255 * opacity).toInt())
                c.drawLine(x + d, y + d * angle, x + next, y + next * angle, pen)
            }
            k.glow(c, k.glowWhite, x, y, 12f + depth * 12f, 12f + depth * 12f, (255 * burn).toInt())
        }
        for (layer in 0..3) {
            val mist = ridge + layer * .045f * f.h
            if (layer > 0) k.glow(c, k.glowA, 450f + 300f * sin(t * .24f + layer), mist,
                730f, f.h * .054f, 54 - layer * 8)
            path.rewind()
            path.moveTo(-150f, f.h)
            for (i in -14..114) {
                val x = i * 10f
                val y = ridge + f.h * (layer * 0.045f + 0.036f * sin(x * 0.009f + layer * 4f) +
                    0.011f * sin(x * 0.045f + layer) + 0.014f * fraction((i + layer * 730) xor f.seed))
                path.lineTo(x + f.shiftX(.34f + layer * .53f), y + f.shiftY(.3f + layer * .45f))
            }
            path.lineTo(1150f, f.h)
            path.close()
            ink.color = mix(f.c0, f.c1, 0.18f - layer * 0.06f)
            c.drawPath(path, ink)
        }
    }

    fun release() = Unit
}
