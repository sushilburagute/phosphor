package dev.sush.phosphor.render

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.SweepGradient
import dev.sush.phosphor.render.RenderKit.Companion.alpha
import dev.sush.phosphor.render.RenderKit.Companion.fraction
import dev.sush.phosphor.render.RenderKit.Companion.mix
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

internal class MaterialStudies(private val k: RenderKit) {
    private val pen = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    // Each pair of ridges shares one shape. Reuse the trigonometry and the path on both sides.
    private val contours by lazy { Array(66) { Path() } }
    private val unitX by lazy { FloatArray(129) { cos(it * .049087385f) } }
    private val unitY by lazy { FloatArray(129) { sin(it * .049087385f) } }
    private var reflections: SweepGradient? = null
    private var cold = 0
    private var warm = 0

    fun release() {
        reflections = null
    }

    fun topography(c: Canvas, f: Frame) {
        val t = f.t * f.amount * 0.19f
        val spacing = 21f + 18f * f.composition
        for (side in -1..1 step 2) {
            val save = c.save()
            val x = 500f + side * 542f + f.shiftX(1.2f)
            val y = f.h * (0.5f + side * 0.21f) + f.shiftY(1.2f)
            c.translate(x, y)
            c.rotate(-27f)
            val accent = if (side == 1) f.c2 else f.c1
            k.glow(c, if (side == 1) k.glowB else k.glowA, 0f, 0f, 600f, 1040f, 48)
            val count = (790f / spacing).toInt()
            for (i in 1..count) {
                val r = i * spacing
                val u = r / 790f
                pen.strokeWidth = if (i % 5 == 0) 3.8f else 1.45f
                pen.color = alpha(accent, ((if (i % 5 == 0) 230 else 158) * (1f - u * u)).toInt())
                val path = contours[i]
                if (side == 1) {
                    c.drawPath(path, pen)
                    continue
                }
                path.rewind()
                // Smoothly varying harmonics prevent neighboring contours from moving independently.
                for (p in 0..128) {
                    val a = p * 0.049087385f
                    val v = r * (1f + 0.13f * sin(a * 3f + t + u) + 0.09f * cos(a * 5f - t - u) +
                        0.041f * sin(a * 9f + u * 2f) + 0.012f * cos(a * 17f - t))
                    val px = unitX[p] * v
                    val py = unitY[p] * v * 1.63f
                    if (p == 0) path.moveTo(px, py) else path.lineTo(px, py)
                }
                path.close()
                c.drawPath(path, pen)
            }
            c.restoreToCount(save)
        }
    }

    fun halftone(c: Canvas, f: Frame) {
        val step = 22f + f.composition * 18f
        val t = f.t * f.amount * 0.37f
        val save = c.save()
        c.translate(f.shiftX(1f), f.shiftY(1f))
        for (side in -1..1 step 2) {
            val tint = if (side < 0) f.c1 else f.c2
            for (j in -5..(1000f / step).toInt() + 5) {
                val x = j * step
                val w = t + side * x * 0.006f
                val crest = f.h * (0.5f + side * 0.094f) + 186f * sin(w) - (x - 500f) * 0.4f
                for (i in -5..(f.h / step).toInt() + 5) {
                    val y = i * step
                    val d = abs(y - crest) / (f.h * 0.225f)
                    if (d > 1f) continue
                    val lift = (1f - d) * (0.84f + 0.16f * cos(y * 0.012f + w))
                    ink.color = alpha(mix(tint, Color.WHITE, 0.13f * lift), 95 + (130f * lift).toInt())
                    c.drawCircle(x + (i and 1) * step * 0.5f, y + side * step * 0.17f, lift * step * 0.42f, ink)
                }
            }
        }
        c.restoreToCount(save)
    }

    fun silk(c: Canvas, f: Frame) {
        val t = f.t * f.amount * 0.28f
        val save = c.save()
        c.translate(500f + f.shiftX(1f), f.h * 0.5f + f.shiftY(1f))
        c.rotate(-37f)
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
                c.drawPath(path, pen)
            }
        }
        c.restoreToCount(save)
    }

    fun film(c: Canvas, f: Frame) {
        val t = f.t * f.amount * 0.24f
        val exposure = 1f + f.composition
        val save = c.save()
        c.translate(f.shiftX(1f), f.shiftY(1f))
        val y = f.h * (0.53f + 0.13f * sin(t))
        k.glow(c, k.glowA, -180f, y, exposure * 1120f, f.h * 0.77f, 192)
        k.glow(c, k.glowB, -45f, y, exposure * 198f, f.h * 0.44f, 215)
        k.glow(c, k.glowA, 1120f, f.h - y, exposure * 484f, f.h * 0.63f, 175)
        c.rotate(-23f, 400f, y)
        for (i in 0..6) {
            val x = -320f + i * 178f + 74f * cos(t + i * 0.6f)
            val h = y + 243f * sin(i * 0.8f - t)
            k.glow(c, k.glowA, x, h, 268f, 870f, (80f * exposure).toInt(), RenderKit.Mode.SCREEN)
            k.glow(c, k.glowB, x, h, 34f, 508f, (85f * exposure).toInt(), RenderKit.Mode.SCREEN)
            k.glow(c, k.glowWhite, x, h, 4f, 368f, (146f * exposure).toInt())
        }
        c.restoreToCount(save)
    }

    fun ferrofluid(c: Canvas, f: Frame) {
        val t = f.t * f.amount * 0.31f
        val save = c.save()
        c.translate(500f + f.shiftX(1.4f), f.h * 0.52f + f.shiftY(1.4f))
        c.rotate(11f * sin(t) + f.offsetX * 17f)
        val r = minOf(334f, f.h * 0.24f)
        val pull = 0.28f + 0.46f * f.composition
        k.glow(c, k.glowA, -r, -r, r * 1.65f, r * 1.65f, 88)
        k.glow(c, k.glowB, r, r, r * 1.8f, r * 1.8f, 82)
        if (reflections == null || cold != f.c1 || warm != f.c2) {
            cold = f.c1
            warm = f.c2
            reflections = SweepGradient(0f, 0f,
                intArrayOf(Color.BLACK, warm, Color.WHITE, warm, Color.BLACK, cold, Color.BLACK, cold,
                    Color.WHITE, cold, Color.BLACK, cold, Color.BLACK),
                floatArrayOf(0f, 0.08f, 0.102f, 0.12f, 0.21f, 0.3f, 0.37f, 0.51f, 0.57f, 0.59f, 0.7f, 0.9f, 1f))
        }
        pen.shader = reflections
        // Nested reflective bands follow a single animated surface profile.
        val samples = if (f.detail > 0.6f) 300 else 180
        for (ring in 0..35) {
            val u = ring / 35f
            val radius = r * (1f - u * 0.84f)
            val yOffset = 56f * sin(u * 4f + t)
            path.rewind()
            for (i in 0 until samples) {
                val a = 6.283185f * i / samples
                val peak = 0.5f + 0.5f * cos(a * 13f + 3f * sin(3f * a + t) + u)
                val v = radius * (1f + 0.14f * sin(a * 3f - t + u) + 0.08f * sin(5f * a + t) +
                    pull * peak * peak * peak * (1f - u))
                val x = v * cos(a) - u * 87f
                val y = v * sin(a) * 1.24f + yOffset
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            path.close()
            val shine = 1f - abs(sin(9f * u + 0.28f * sin(t)))
            val tint = mix(f.c1, f.c2, u)
            ink.color = mix(f.c0, tint, 0.035f + 0.45f * shine * shine * shine * shine)
            c.drawPath(path, ink)
            pen.strokeWidth = if (ring == 0) 3f else 10f
            pen.alpha = (235f * shine * shine).toInt()
            c.drawPath(path, pen)
        }
        pen.shader = null
        pen.alpha = 255
        c.restoreToCount(save)
    }
}
