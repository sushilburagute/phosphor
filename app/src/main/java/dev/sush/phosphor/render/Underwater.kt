package dev.sush.phosphor.render

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import androidx.core.graphics.createBitmap
import androidx.core.graphics.withSave
import dev.sush.phosphor.render.RenderKit.Companion.fraction
import dev.sush.phosphor.render.RenderKit.Companion.mix
import dev.sush.phosphor.render.RenderKit.Companion.smooth
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Jellies at three depths. The far ones and the water share one small blurred plate, the middle
 * ones are sharp, and a close one drifts past the lens out of focus.
 */
internal class Underwater(private val k: RenderKit) {
    /** Where a jelly starts, in fractions of the frame, and how far from the focal plane it is. */
    private class Place(val x: Float, val y: Float, val size: Float, val roll: Float, val pitch: Float,
        val rate: Float, val phase: Float, val fog: Float, val swap: Boolean)

    private val places = arrayOf(
        Place(0.25f, 0.215f, 66f, 0.42f, 0.30f, 0.30f, 0.10f, 0.46f, false),
        Place(0.83f, 0.265f, 88f, -0.38f, -0.35f, 0.26f, 0.62f, 0.42f, true),
        Place(0.93f, 0.560f, 56f, -0.25f, 0.42f, 0.33f, 0.35f, 0.60f, false),
        Place(0.185f, 0.640f, 132f, -0.30f, 0.34f, 0.24f, 0.45f, 0.14f, true),
        Place(0.535f, 0.452f, 262f, 0.30f, 0.30f, 0.19f, 0.12f, 0f, false),
        Place(1.02f, 0.790f, 330f, -0.55f, -0.30f, 0.16f, 0.80f, 0f, true),
    )
    private val poses = Array(places.size) { JellyPose() }
    private val jelly = UnderwaterJelly(k)
    private val backdrop = Plate()
    private val close = Plate()
    private val bokeh = Bokeh()

    fun jellies(c: Canvas, f: Frame) {
        val reveal = smooth(f.reveal)
        for (i in places.indices) pose(f, i, reveal)
        water(f, reveal)
        backdrop.canvas?.let { small ->
            small.withSave {
                scale(backdrop.width / 1000f, backdrop.height / f.h)
                for (i in 0 until FAR) jelly.draw(this, poses[i])
            }
        }
        backdrop.blur(1)
        backdrop.draw(c, 0f, 0f, 1000f, f.h)
        snow(c, f, reveal, 0)
        for (i in FAR until CLOSE) jelly.draw(c, poses[i])
        lens(c, f)
        snow(c, f, reveal, 1)
    }

    private fun pose(f: Frame, i: Int, reveal: Float) {
        val at = places[i]
        val p = poses[i]
        val t = f.t * f.amount
        val beat = t * at.rate * 1.5f + at.phase
        val depth = 0.22f + at.size / 190f
        // Short frames keep the bells in proportion to their height.
        val fit = (f.h / 1500f).coerceIn(0.42f, 1f)
        val slow = t * 0.11f + at.phase * 6.28f
        // The bell surges just after each stroke, along its own axis.
        val surge = sin(beat * 6.283f - 2.4f) * at.size * 0.10f
        p.id = i
        p.radius = at.size * fit * (1f + f.composition * 0.95f)
        p.roll = at.roll + 0.16f * sin(slow * 1.3f) + 0.10f * f.offsetX * depth + 0.7f * f.variation(410 + i)
        p.pitch = at.pitch + 0.20f * sin(slow * 0.9f + 1f) + 0.16f * f.offsetY * depth + 0.5f * f.variation(430 + i)
        p.x = 1000f * at.x + 260f * f.variation(450 + i) + (38f * sin(slow) - surge * sin(p.roll)) * fit + f.shiftX(depth)
        p.y = f.h * (at.y + 0.12f * f.variation(470 + i)) - (30f * cos(slow * 0.8f) + surge * cos(p.roll)) * fit + f.shiftY(depth)
        p.beat = beat
        p.wave = t * 1.5f + i * 2f
        p.drag = 0.34f * sin(slow * 0.7f + i) - 0.25f * sin(p.roll)
        p.near = if (at.swap) f.c2 else f.c1
        p.deep = if (at.swap) mix(f.c2, f.c1, 0.55f) else mix(f.c1, f.c2, 0.75f)
        p.water = mix(f.c0, f.c1, 0.4f)
        p.fog = at.fog
        p.glow = reveal * if (i >= CLOSE) 0.62f else 1f
    }

    /** Blue water: light falling from the surface in shafts, and a halo around every jelly. */
    private fun water(f: Frame, reveal: Float) {
        val w = 90
        val h = (w * f.h / 1000f).roundToInt().coerceIn(40, 200)
        backdrop.ensure(w, h)
        val t = f.t * f.amount
        val top = mix(f.c0, f.c1, 0.20f)
        val deep = mix(f.c0, Color.BLACK, 0.45f)
        val r0 = Color.red(deep).toFloat(); val g0 = Color.green(deep).toFloat(); val b0 = Color.blue(deep).toFloat()
        val r1 = Color.red(top) - r0; val g1 = Color.green(top) - g0; val b1 = Color.blue(top) - b0
        val ra = Color.red(f.c1).toFloat(); val ga = Color.green(f.c1).toFloat(); val ba = Color.blue(f.c1).toFloat()
        // The sun is up and to the left, out of frame, so the shafts spread from there.
        val sourceX = 190f + f.shiftX(0.2f) + 300f * f.variation(490)
        val sourceY = -0.34f * f.h
        val unit = 1f / f.h
        for (row in 0 until h) {
            val y = (row + 0.5f) * f.h / h
            val v = y * unit
            val fall = exp(-v * 2.3f)
            for (col in 0 until w) {
                val x = (col + 0.5f) * 1000f / w
                val a = (x - sourceX) / (y - sourceY) * (f.h / 2167f).coerceAtLeast(0.4f)
                val beams = (0.5f + 0.5f * sin(a * 17f + t * 0.16f)) * (0.55f + 0.45f * sin(a * 41f - t * 0.23f + 1f)) +
                    0.35f * (0.5f + 0.5f * sin(a * 73f + t * 0.31f))
                val across = exp(-a * a * 2.6f)
                val shaft = beams * across * fall * smooth(v * 3.2f + 0.35f) * 0.19f
                val base = fall * (0.35f + 0.65f * across)
                var halo = 0f; var warm = 0f
                for (i in 0 until CLOSE) {
                    val p = poses[i]
                    val dx = (x - p.x) / p.radius
                    val dy = (y - p.y + p.radius * 0.2f) / p.radius
                    val g = p.glow * (1f - p.fog * 0.6f) / (1f + (dx * dx + dy * dy) * 1.15f).let { it * it }
                    if (places[i].swap) warm += g else halo += g
                }
                halo = halo * 0.17f + shaft * reveal
                warm *= 0.17f
                val dither = fraction(row * 131 + col * 7) - 0.5f
                val r = r0 + r1 * base + ra * halo + Color.red(f.c2) * warm + dither
                val g = g0 + g1 * base + ga * halo + Color.green(f.c2) * warm + dither
                val b = b0 + b1 * base + ba * halo + Color.blue(f.c2) * warm + dither
                backdrop.pixels[row * w + col] = -0x1000000 or (r.toInt().coerceIn(0, 255) shl 16) or
                    (g.toInt().coerceIn(0, 255) shl 8) or b.toInt().coerceIn(0, 255)
            }
        }
        backdrop.commit()
    }

    /** The close jelly, far outside the depth of field. */
    private fun lens(c: Canvas, f: Frame) {
        val p = poses[CLOSE]
        val left = p.x - p.radius * 1.9f; val top = p.y - p.radius * 1.7f
        val right = 1010f; val bottom = f.h + 10f
        if (left >= right || top >= bottom) return
        val w = ((right - left) / 15f).roundToInt().coerceIn(8, 90)
        val h = ((bottom - top) / 15f).roundToInt().coerceIn(8, 110)
        close.ensure(w, h)
        close.pixels.fill(0)
        close.commit()
        close.canvas?.withSave {
            scale(w / (right - left), h / (bottom - top))
            translate(-left, -top)
            jelly.draw(this, p)
        }
        close.blur(2)
        close.draw(c, left, top, right, bottom)
    }

    /**
     * Marine snow through a lens: specks near the focal plane are pinpoints, others open into
     * discs. A speck beside a jelly borrows its light. [front] 1 is between the bells and us.
     */
    private fun snow(c: Canvas, f: Frame, reveal: Float, front: Int) {
        val n = ((if (front == 1) 34 else 190) * (0.35f + 0.65f * f.detail)).toInt()
        val t = f.t * f.amount
        val height = f.h + 160f
        for (i in 0 until n) {
            val key = i * 5 + front * 4001 + f.seed
            val z = fraction(key)
            val d = if (front == 1) 1.1f + z * 1.3f else 0.12f + 0.85f * z
            val x = fraction(key + 1) * 1160f - 80f + 16f * sin(t * 0.21f + i) * d + f.shiftX(d * 1.35f)
            val y = ((fraction(key + 2) * height + t * (5f + 9f * d)) % height) - 80f + f.shiftY(d * 1.35f)
            if (x !in -40f..1040f || y !in -40f..f.h + 40f) continue
            var lit = 0f
            for (q in FAR until places.size) {
                val p = poses[q]
                val dx = (x - p.x) / p.radius; val dy = (y - p.y) / p.radius
                lit += 0.9f / (1f + (dx * dx + dy * dy) * 1.6f)
            }
            val blur = if (front == 1) 5f + 11f * z * z else max(0f, 0.5f - d) * 11f
            val sky = 0.20f + 0.30f * exp(-y / f.h * 2f)
            val radius = 1f + 2.6f * d * fraction(key + 3).let { it * it }
            val light = (sky + lit * 0.9f).coerceAtMost(1f) * (0.45f + 0.55f * fraction(key + 4)) * reveal
            val tone = i and 1
            bokeh.draw(c, k, tone, mix(if (tone == 0) f.c1 else f.c2, Color.WHITE, if (tone == 0) 0.45f else 0.25f),
                x, y, if (front == 1) radius * 1.6f else radius, blur, (light * if (front == 1) 300f else 235f).toInt())
        }
    }

    fun release() {
        backdrop.release()
        close.release()
        bokeh.release()
    }

    /** A small bitmap that can be both written per pixel and drawn into, then blurred. */
    private class Plate {
        var width = 0; private set
        var height = 0; private set
        var pixels = IntArray(0); private set
        private var line = FloatArray(0)
        private var bitmap: Bitmap? = null
        var canvas: Canvas? = null; private set
        private val target = RectF()
        private val paint = Paint(Paint.FILTER_BITMAP_FLAG)

        fun ensure(w: Int, h: Int) {
            if (bitmap != null && w == width && h == height) return
            width = w; height = h
            pixels = IntArray(w * h)
            line = FloatArray(max(w, h) * 4)
            bitmap = createBitmap(w, h).also { canvas = Canvas(it) }
        }

        fun commit() { bitmap?.setPixels(pixels, 0, width, 0, 0, width, height) }

        /** Repeated 1-2-1 passes on premultiplied color approach a round lens blur. */
        fun blur(passes: Int) {
            val image = bitmap ?: return
            image.getPixels(pixels, 0, width, 0, 0, width, height)
            repeat(passes) {
                for (y in 0 until height) smear(y * width, 1, width)
                for (x in 0 until width) smear(x, width, height)
            }
            commit()
        }

        private fun smear(start: Int, step: Int, n: Int) {
            for (i in 0 until n) {
                val c = pixels[start + i * step]
                val a = (c ushr 24).toFloat()
                line[i * 4] = a
                line[i * 4 + 1] = (c ushr 16 and 255) * a
                line[i * 4 + 2] = (c ushr 8 and 255) * a
                line[i * 4 + 3] = (c and 255) * a
            }
            for (i in 0 until n) {
                val l = max(i - 1, 0) * 4; val m = i * 4; val r = minOf(i + 1, n - 1) * 4
                val a = line[l] + 2f * line[m] + line[r]
                if (a < 2f) { pixels[start + i * step] = 0; continue }
                val s = 1f / a
                val red = ((line[l + 1] + 2f * line[m + 1] + line[r + 1]) * s + 0.5f).toInt()
                val green = ((line[l + 2] + 2f * line[m + 2] + line[r + 2]) * s + 0.5f).toInt()
                val blue = ((line[l + 3] + 2f * line[m + 3] + line[r + 3]) * s + 0.5f).toInt()
                pixels[start + i * step] = ((a * 0.25f + 0.5f).toInt() shl 24) or (red shl 16) or (green shl 8) or blue
            }
        }

        fun draw(c: Canvas, left: Float, top: Float, right: Float, bottom: Float) {
            target.set(left, top, right, bottom)
            bitmap?.let { c.drawBitmap(it, null, target, paint) }
        }

        fun release() {
            bitmap = null; canvas = null
            pixels = IntArray(0)
            width = 0; height = 0
        }
    }

    private companion object {
        /** Poses before [FAR] are behind the focal plane; the one at [CLOSE] is in front of it. */
        const val FAR = 3
        const val CLOSE = 5
    }
}
