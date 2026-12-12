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

internal class NightSky(private val k: RenderKit) {
    private val pen = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()

    private fun stars(c: Canvas, f: Frame, dense: Boolean = false) {
        val count = ((if (dense) 1900 else 750) * (0.28f + 0.72f * f.detail)).toInt()
        for (i in 0 until count) {
            val depth = fraction(i + 912)
            val x = fraction(i + 42) * 1160f - 80f + f.shiftX(depth)
            val y = fraction(i + 521) * (f.h + 140f) - 70f + f.shiftY(depth)
            val light = 0.8f + 0.2f * sin(f.t * f.amount + i)
            val tint = if (i % 13 == 0) f.c2 else f.c1
            ink.color = alpha(mix(tint, Color.WHITE, depth), (light * (50 + 185 * depth)).toInt())
            c.drawCircle(x, y, 0.45f + depth * depth * 1.8f, ink)
            if (i % 43 == 0) k.glow(c, k.glowA, x, y, 14f, 14f, (95 * light).toInt())
        }
    }

    fun lens(c: Canvas, f: Frame) {
        stars(c, f)
        val t = f.t * f.amount
        val save = c.save()
        c.translate(450f + f.shiftX(1f), f.h * 0.52f + f.shiftY(1f))
        c.rotate(-16f + 68f * f.composition + 4f * sin(t * 0.3f))
        val r = minOf(232f, f.h * 0.24f)
        k.glow(c, k.glowA, 0f, 0f, r * 2.6f, r * 2.6f, 88)
        k.glow(c, k.glowB, -r, 0f, 650f, 160f, 114)
        // The far side of the disk bends over the shadow, with a compressed secondary image below.
        for (side in -1..1 step 2) {
            for (i in 0..64) {
                val u = i / 64f
                val v = r * (1.01f + u * if (side < 0) 0.56f else 0.2f)
                val a = (fraction(i + 60) * 90f + 80f) * (1f - u)
                pen.color = alpha(mix(f.c2, f.c1, u), (a * if (side < 0) 1f else 0.55f).toInt())
                pen.strokeWidth = if (i % 5 == 0) 3.4f else 1.4f
                path.rewind()
                path.moveTo(-980f, side * u * 48f)
                path.cubicTo(-v * 0.8f, 0f, -v * 1.5f, side * v, 0f, side * v)
                path.cubicTo(v * 1.5f, side * v, v * 0.8f, 0f, 980f, side * u * 48f)
                c.drawPath(path, pen)
            }
        }
        ink.color = f.c0
        c.drawCircle(0f, 0f, r, ink)
        pen.color = mix(f.c2, Color.WHITE, 0.65f)
        pen.strokeWidth = 2.5f
        c.drawCircle(0f, 0f, r, pen)
        k.glow(c, k.glowB, -45f, 8f, 980f, 43f, 167)
        for (i in 0..73) {
            val u = fraction(i + 763)
            val y = (u - 0.31f) * 54f
            val ripple = sin(t * 0.28f + i) * 7f
            pen.strokeWidth = 0.5f + 1.55f * fraction(i + 94)
            pen.color = alpha(mix(f.c2, Color.WHITE, fraction(i + 7)), (140f * (1f - u)).toInt())
            path.rewind()
            path.moveTo(-960f, y * 1.45f)
            path.cubicTo(-300f, y + ripple, 320f, y - ripple, 960f, y * 1.45f)
            c.drawPath(path, pen)
        }
        k.glow(c, k.glowWhite, -r, 0f, 350f, 12f, 224)
        c.restoreToCount(save)
    }

    fun eclipse(c: Canvas, f: Frame) {
        stars(c, f)
        val t = f.t * f.amount
        val save = c.save()
        c.translate(518f + f.shiftX(1f), f.h * 0.53f + f.shiftY(1f))
        val r = minOf(305f, f.h * 0.29f) * (1f + f.composition)
        val angle = -0.77f + 0.55f * sin(t * 0.23f)
        k.glow(c, k.glowA, 0f, 0f, 2.1f * r, 2.1f * r, 126)
        c.rotate(angle * 57.29578f)
        k.glow(c, k.glowB, r, 0f, r, 1.45f * r, 137)
        val rays = (420 + 950 * f.detail).toInt()
        pen.strokeWidth = 1.25f
        for (i in 0 until rays) {
            val a = 6.283185f * fraction(i + 152)
            val x = cos(a)
            val y = sin(a)
            val plume = 0.67f + 0.22f * sin(9f * a + t * 0.22f) + 0.11f * sin(37f * a)
            val tip = r * (1f + fraction(i + 7) * plume * (0.38f + x * 0.27f))
            pen.color = alpha(if (x > 0) f.c2 else f.c1, (22f + x * 16f).toInt())
            c.drawLine(r * x, r * y, tip * x, tip * y, pen)
        }
        for (i in 20 downTo 1) {
            pen.strokeWidth = 0.24f * i * i
            pen.color = alpha(if (i < 4) Color.WHITE else f.c2, 100 / i)
            c.drawCircle(4f, 0f, r, pen)
        }
        ink.color = f.c0
        c.drawCircle(0f, 0f, r, ink)
        k.glow(c, k.glowWhite, r, 0f, 28f, 70f, 252)
        c.restoreToCount(save)
    }

    fun starfall(c: Canvas, f: Frame) {
        val t = f.t * f.amount
        val angle = -0.83f + f.composition * 1.04f
        val ridge = 0.76f * f.h
        k.glow(c, k.glowA, 550f + f.shiftX(0.4f), ridge, 1250f, f.h * 0.65f, 128)
        for (i in 0..54) {
            val x = fraction(i + 536) * 1400f - 200f
            val y = f.h * 0.46f + (x - 500f) * angle + (fraction(i + 106) - 0.5f) * 280f
            val radius = 40f + 244f * fraction(i + 562)
            k.glow(c, if (i % 4 == 0) k.glowB else k.glowA, x + f.shiftX(0.7f), y, radius, radius, 14)
        }
        stars(c, f, dense = true)
        for (i in 0..3) {
            val phase = (t * 0.12f + fraction(i + 35)) % 1f
            val x = 1200f - phase * 1500f + f.shiftX(1.2f)
            val y = f.h * (0.23f + i * 0.115f) + (x - 500f) * angle
            val length = 225f + 180f * fraction(i + 380)
            for (s in 0..39) {
                val d = s * length / 40f
                val next = d + length / 40f
                pen.strokeWidth = 3.4f - s * 0.06f
                pen.color = alpha(mix(Color.WHITE, if (i % 2 == 0) f.c2 else f.c1, s / 16f), 255 - s * 6)
                c.drawLine(x + d, y + d * angle, x + next, y + next * angle, pen)
            }
            k.glow(c, k.glowWhite, x, y, 13f, 13f, 255)
        }
        for (layer in 0..3) {
            path.rewind()
            path.moveTo(-150f, f.h)
            for (i in -14..114) {
                val x = i * 10f
                val y = ridge + f.h * (layer * 0.045f + 0.036f * sin(x * 0.009f + layer * 4f) +
                    0.011f * sin(x * 0.045f + layer) + 0.014f * fraction(i + layer * 730))
                path.lineTo(x + f.shiftX(0.65f + layer * 0.4f), y)
            }
            path.lineTo(1150f, f.h)
            path.close()
            ink.color = mix(f.c0, f.c1, 0.18f - layer * 0.06f)
            c.drawPath(path, ink)
        }
    }
}
