package dev.sush.phosphor.render

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LightingColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import androidx.core.graphics.createBitmap
import dev.sush.phosphor.render.RenderKit.Companion.fraction
import dev.sush.phosphor.render.RenderKit.Companion.mix
import dev.sush.phosphor.render.RenderKit.Companion.smooth
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Daybreak: four banks of cumulus around a buried sun, printed as a halftone. A bank is a pile
 * of spheres carrying smaller spheres, splatted into a small depth and normal buffer. The sun
 * hangs between the far bank and the rest, so the far clouds are lit from the front and the
 * near ones turn into dark billows with glowing edges. Dot size then follows that shading.
 */
internal class GradientClouds {
    // Buffer: height toward the viewer, normal, and the bank that owns the cell (-1 is sky).
    private var cols = 0
    private var rows = 0
    private var cell = 1f
    private var z = FloatArray(0)
    private var nx = FloatArray(0)
    private var ny = FloatArray(0)
    private var bank = ByteArray(0)
    private var raw = FloatArray(0)
    private var light = FloatArray(0)
    private var pixels = IntArray(0)
    private var bitmap: Bitmap? = null
    private var ink: BitmapShader? = null
    private val matrix = Matrix()
    private val target = RectF()

    // Puffs, relative to their parent billow: x, y, z, radius.
    private var puffs = FloatArray(0)
    private var perBank = 0
    private var spacing = 1f
    private var unit = 1f
    private var pileHeight = 0f
    private var pileSeed = 0

    private val ramp = IntArray(256)
    private var rampKey = 0L
    private val paper = Paint(Paint.FILTER_BITMAP_FLAG)
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
        style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND
    }

    // The screen: dots sorted by size, so each size is one batched draw.
    private var spots = FloatArray(0)
    private var sizes = ByteArray(0)
    private var sorted = FloatArray(0)
    private val starts = IntArray(SIZES + 1)

    private var sunX = 0f
    private var sunY = 0f
    private var bigX = 0f
    private var bigY = 0f
    private var bigInv = 0f

    fun draw(canvas: Canvas, f: Frame) {
        size(f)
        pile(f)
        colors(f)
        val t = f.t * PACE
        sunX = 610f + 240f * f.variation(61) + 14f * sin(t * 0.21f) * f.amount + f.shiftX(0.25f)
        sunY = f.h * (0.796f + 0.006f * sin(t * 0.27f) * f.amount) + f.shiftY(0.2f)
        bank.fill(-1)
        for (b in 0 until BANKS) splat(f, b, t)
        shade(f)
        val image = bitmap ?: return
        image.setPixels(pixels, 0, cols, 0, 0, cols, rows)
        target.set(0f, 0f, cols * cell, rows * cell)
        canvas.drawBitmap(image, null, target, paper)
        print(canvas, f)
    }

    private fun size(f: Frame) {
        val c = (58 + 82 * f.detail).toInt()
        val size = 1000f / c
        val r = ceil(f.h / size).toInt()
        if (bitmap != null && c == cols && r == rows) return
        cols = c; rows = r; cell = size
        val n = c * r
        z = FloatArray(n); nx = FloatArray(n); ny = FloatArray(n); light = FloatArray(n); raw = FloatArray(n)
        bank = ByteArray(n); pixels = IntArray(n)
        val image = createBitmap(c, r)
        bitmap = image
        matrix.setScale(size, size)
        ink = BitmapShader(image, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply { setLocalMatrix(matrix) }
    }

    /** Grow each bank once: big billows, puffs on their faces, and smaller puffs on those. */
    private fun pile(f: Frame) {
        if (pileHeight == f.h && pileSeed == f.seed && puffs.isNotEmpty()) return
        pileHeight = f.h; pileSeed = f.seed
        unit = min(0.82f, f.h / 1700f).coerceAtLeast(0.3f)
        spacing = 205f * unit
        // The tiers under the crest close the gaps on its steep sides.
        perBank = ceil(1560f / spacing).toInt() * TIERS
        puffs = FloatArray(BANKS * perBank * FAMILY * 4)
        var o = 0
        for (parent in 0 until BANKS * perBank) {
            val salt = parent * 97 + f.seed * 31 + 7
            val big = RADII[parent / perBank] * unit * (0.78f + 0.5f * fraction(salt))
            puffs[o + 3] = big
            o += 4
            for (child in 0 until CHILDREN) {
                val s = salt + child * 13 + 1
                // Fan the puffs over the upper, visible face; the crown gets most of them.
                val turn = PI.toFloat() * (1.02f + 0.96f * (child + 0.8f * fraction(s)) / CHILDREN)
                val tilt = 0.45f + 1.05f * fraction(s + 4)
                val r = big * (0.36f + 0.24f * fraction(s + 8))
                val x = cos(turn) * sin(tilt) * big * 0.9f
                val y = sin(turn) * sin(tilt) * big * 0.9f
                val front = cos(tilt) * big * 0.9f
                puffs[o] = x; puffs[o + 1] = y; puffs[o + 2] = front; puffs[o + 3] = r
                o += 4
                for (grain in 0 until GRAINS) {
                    val g = s * 7 + grain * 11
                    val a = 2f * PI.toFloat() * (grain + fraction(g)) / GRAINS
                    val lean = 0.5f + 0.95f * fraction(g + 3)
                    puffs[o] = x + cos(a) * sin(lean) * r * 0.9f
                    puffs[o + 1] = y + sin(a) * sin(lean) * r * 0.9f
                    puffs[o + 2] = front + cos(lean) * r * 0.9f
                    puffs[o + 3] = r * (0.34f + 0.26f * fraction(g + 5))
                    o += 4
                }
            }
        }
    }

    /** Skyline of each bank, as a share of the height. They open a valley around the sun. */
    private fun crest(b: Int, x: Float): Float {
        fun hill(at: Float, wide: Float): Float { val d = (x - at) / wide; return exp(-d * d) }
        return when (b) {
            0 -> 0.700f - 0.300f * hill(sunX - 380f, 330f) - 0.165f * hill(sunX + 330f, 230f)
            1 -> 0.892f - 0.275f * hill(sunX + 440f, 290f) - 0.16f * hill(sunX - 610f, 280f)
            2 -> 0.918f - 0.190f * hill(sunX - 600f, 330f) - 0.05f * hill(sunX + 420f, 200f)
            else -> 0.955f - 0.050f * hill(sunX + 330f, 260f)
        }
    }

    private fun splat(f: Frame, b: Int, t: Float) {
        val span = perBank / TIERS * spacing
        val travel = t * SPEED[b] * (0.3f + f.amount) + f.shiftX(PARALLAX[b])
        val lift = f.shiftY(PARALLAX[b] * 0.8f)
        val floor = b * FLOOR
        for (p in 0 until perBank) {
            val tier = p % TIERS
            var x = ((p / TIERS + tier * 0.5f + b * 0.37f) * spacing + travel) % span
            if (x < 0f) x += span
            x -= 280f
            val salt = b * 53 + p * 19
            val o = (b * perBank + p) * FAMILY * 4
            val big = puffs[o + 3]
            val y = f.h * crest(b, x) + big * (0.75f + tier * 1.25f + 0.5f * (fraction(salt + f.seed) - 0.5f)) + lift
            val breath = 1f + 0.035f * sin(t * 0.6f + salt) * f.amount
            bigX = x; bigY = y; bigInv = 1f / (big * 1.45f)
            for (n in 0 until FAMILY) {
                val i = o + n * 4
                ball(b, x + puffs[i] * breath, y + puffs[i + 1] * breath, floor + puffs[i + 2], puffs[i + 3] * breath)
            }
        }
        // Close the gaps below the crest line with the bank's shaded body.
        for (i in 0 until cols) {
            val top = f.h * crest(b, (i + 0.5f) * cell) + spacing * 1.7f + lift
            for (j in (top / cell).toInt().coerceIn(0, rows) until rows) {
                val at = j * cols + i
                if (bank[at].toInt() != b) { bank[at] = b.toByte(); z[at] = floor; nx[at] = 0f; ny[at] = 0.35f }
            }
        }
    }

    private fun ball(b: Int, cx: Float, cy: Float, cz: Float, r: Float) {
        val i0 = ((cx - r) / cell).toInt().coerceAtLeast(0)
        val i1 = ((cx + r) / cell).toInt().coerceAtMost(cols - 1)
        val j0 = ((cy - r) / cell).toInt().coerceAtLeast(0)
        val j1 = ((cy + r) / cell).toInt().coerceAtMost(rows - 1)
        val r2 = r * r
        val inv = 1f / r
        // Where two puffs meet, blend over a soft width so creases look like vapor, not marbles.
        val melt = r * 0.24f
        val own = inv * (1f - FAMILY_NORMAL)
        val kinX = (cx - bigX) * bigInv * FAMILY_NORMAL; val kinY = (cy - bigY) * bigInv * FAMILY_NORMAL
        val slope = own + bigInv * FAMILY_NORMAL
        for (j in j0..j1) {
            val dy = (j + 0.5f) * cell - cy
            for (i in i0..i1) {
                val dx = (i + 0.5f) * cell - cx
                val left = r2 - dx * dx - dy * dy
                if (left <= 0f) continue
                val top = cz + sqrt(left)
                val at = j * cols + i
                val sx = dx * slope + kinX; val sy = dy * slope + kinY
                if (bank[at].toInt() != b) {
                    bank[at] = b.toByte(); z[at] = top; nx[at] = sx; ny[at] = sy
                } else {
                    val h = 0.5f + 0.5f * (top - z[at]) / melt
                    if (h <= 0f) continue
                    if (h >= 1f) { z[at] = top; nx[at] = sx; ny[at] = sy }
                    else {
                        z[at] += (top - z[at]) * h + melt * h * (1f - h)
                        nx[at] += (sx - nx[at]) * h
                        ny[at] += (sy - ny[at]) * h
                    }
                }
            }
        }
    }

    private fun shade(f: Frame) {
        val power = smooth(f.reveal * 1.2f)
        val close = 1f / (335f * unit * 335f * unit)
        val broad = 1f / (1040f * unit * 1040f * unit)
        val disc = 98f * unit
        val eclipse = 1f / (disc * disc * disc * disc * 3f)
        val strand = f.t * PACE * 0.25f + 5f * f.variation(67)
        for (j in 0 until rows) {
            val y = (j + 0.5f) * cell
            val v = y / f.h
            val dy = sunY - y
            val dock = 1f - smooth((v - 0.84f) / 0.05f)
            for (i in 0 until cols) {
                val at = j * cols + i
                val dx = sunX - (i + 0.5f) * cell
                val d2 = dx * dx + dy * dy
                val fall = 0.62f / (1f + d2 * close) + 0.40f / (1f + d2 * broad)
                val glow = fall * fall
                val b = bank[at].toInt()
                val d = sqrt(d2)
                // The disc hangs in front of the far bank and behind the others.
                val sun = if (b < 1) (1f - smooth((d - disc) / (cell * 2f))) * power else 0f
                var value = if (b < 0) 0.05f + 0.50f * glow * power else {
                    // The far banks catch the sun full on, the near ones only on their flanks.
                    // Puffs right before the disc turn dark, with the light leaking round them.
                    val veiled = if (b == 0) 0f else 200f / (1f + d2 * d2 * eclipse)
                    val lz = (FACING[b] - veiled) * unit
                    val n = 1f / sqrt(d2 + lz * lz)
                    val ax = nx[at]; val ay = ny[at]
                    val az = sqrt((1f - ax * ax - ay * ay).coerceAtLeast(0f))
                    val facing = (ax * dx + ay * dy + az * lz) * n
                    val key = smooth((facing + 0.14f) / 1.0f)
                    // Thin vapor at a billow's edge lets the sun through from behind.
                    val limb = (1f - az) * (1f - az)
                    val through = limb * smooth(0.55f + 0.6f * (ax * dx + ay * dy) * n) * GLOW[b]
                    val hollow = (0.55f + 0.45f * smooth((z[at] - b * FLOOR) / (RADII[b] * unit * 1.1f))) * (1f - occlusion(i, j, at))
                    val sky = 0.07f + 0.08f * (0.5f - 0.5f * ay) + 0.03f * az
                    sky * hollow + ((key * KEY[b] * (0.45f + 0.55f * hollow) + through) * fall + HAZE[b] * glow) * power
                }
                value += (1f - value) * sun
                if (b < 2) {
                    // Two dark strands of stratus drift across the light.
                    val x = i * cell
                    val low = (v - 0.732f - 0.007f * sin(x * 0.0065f + strand)) / 0.015f
                    val high = (v - 0.612f - 0.008f * sin(x * 0.0055f - strand)) / 0.015f
                    value *= 1f - 0.56f * exp(-low * low) - 0.28f * exp(-high * high)
                }
                raw[at] = value * (0.25f + 0.75f * dock)
            }
        }
        soften()
    }

    /** Billows standing in front of a cell shade it, which draws each puff's outline. */
    private fun occlusion(i: Int, j: Int, at: Int): Float {
        if (i < REACH || j < REACH || i >= cols - REACH || j >= rows - REACH) return 0f
        val limit = 95f * unit
        val here = z[at]
        var sum = 0f
        for (n in 0 until 4) {
            val other = at + (if (n and 1 == 0) -REACH else REACH) + (if (n < 2) -REACH else REACH) * cols
            if (bank[other] < 0) continue
            sum += ((z[other] - here) / limit).coerceIn(0f, 1f)
        }
        return (sum * 0.30f).coerceAtMost(0.8f)
    }

    /** A small tent filter: silhouettes turn to vapor instead of showing the buffer's cells. */
    private fun soften() {
        for (j in 0 until rows) {
            val up = if (j == 0) 0 else -cols
            val down = if (j == rows - 1) 0 else cols
            for (i in 0 until cols) {
                val at = j * cols + i
                val l = if (i == 0) 0 else -1
                val r = if (i == cols - 1) 0 else 1
                val value = raw[at] * 0.25f + (raw[at + l] + raw[at + r] + raw[at + up] + raw[at + down]) * 0.125f +
                    (raw[at + up + l] + raw[at + up + r] + raw[at + down + l] + raw[at + down + r]) * 0.0625f
                light[at] = value
                pixels[at] = ramp[(value * 255f).toInt().coerceIn(0, 255)]
            }
        }
    }

    /** Shadow plum, raspberry, apricot, then cream, indexed by brightness. */
    private fun colors(f: Frame) {
        val key = (f.c0.toLong() * 31 + f.c1) * 31 + f.c2
        if (key == rampKey) return
        rampKey = key
        val shadow = mix(f.c0, mix(f.c2, f.c1, 0.6f), 0.06f)
        // The paper between the dots keeps a dim copy of the clouds, so forms never vanish.
        paper.colorFilter = LightingColorFilter(0xFF666066.toInt(), mix(Color.BLACK, shadow, 0.6f) and 0xFFFFFF)
        val rose = mix(f.c2, f.c1, 0.28f)
        val cream = mix(f.c1, Color.WHITE, 0.72f)
        for (i in ramp.indices) {
            val v = i / 255f
            ramp[i] = when {
                v < 0.30f -> mix(shadow, rose, v / 0.30f)
                v < 0.58f -> mix(rose, f.c1, (v - 0.30f) / 0.28f)
                else -> mix(f.c1, cream, (v - 0.58f) / 0.42f)
            }
        }
    }

    // region Halftone

    private fun print(canvas: Canvas, f: Frame) {
        // A 45 degree screen: rows half a diagonal apart, every other one shifted by half.
        val pitch = 12f * (1f + 0.9f * f.composition)
        val wide = pitch * 1.41421f
        val across = ceil(1000f / wide).toInt() + 3
        val down = ceil(f.h / (wide / 2f)).toInt() + 3
        val most = across * down
        if (sizes.size < most) {
            spots = FloatArray(most * 2); sorted = FloatArray(most * 2); sizes = ByteArray(most)
        }
        val shiftX = f.shiftX(0.3f); val shiftY = f.shiftY(0.3f)
        starts.fill(0)
        var n = 0
        for (row in 0 until down) {
            val y = (row - 1) * wide / 2f + shiftY
            if (y < -pitch || y > f.h + pitch) continue
            val offset = if (row and 1 == 0) 0f else wide / 2f
            for (col in 0 until across) {
                val x = (col - 1) * wide + offset + shiftX
                val value = sample(x, y)
                // Ink area follows brightness; dots start to merge near the sun.
                val size = (sqrt((value - 0.07f).coerceAtLeast(0f)) * 1.04f * SIZES).toInt().coerceAtMost(SIZES - 1)
                if (size < 4) continue
                spots[n * 2] = x; spots[n * 2 + 1] = y; sizes[n] = size.toByte()
                starts[size + 1]++
                n++
            }
        }
        for (s in 0 until SIZES) starts[s + 1] += starts[s]
        for (i in 0 until n) {
            val s = sizes[i].toInt()
            val at = starts[s]++
            sorted[at * 2] = spots[i * 2]; sorted[at * 2 + 1] = spots[i * 2 + 1]
        }
        dot.shader = ink
        var from = 0
        for (s in 0 until SIZES) {
            val to = starts[s]
            if (to > from) {
                dot.strokeWidth = pitch * 1.38f * (s + 0.5f) / SIZES
                canvas.drawPoints(sorted, from * 2, (to - from) * 2, dot)
            }
            from = to
        }
        dot.shader = null
    }

    private fun sample(x: Float, y: Float): Float {
        val fx = (x / cell - 0.5f).coerceIn(0f, cols - 1.001f)
        val fy = (y / cell - 0.5f).coerceIn(0f, rows - 1.001f)
        val i = fx.toInt(); val j = fy.toInt()
        val u = fx - i; val o = j * cols + i
        val top = light[o] + (light[o + 1] - light[o]) * u
        val bottom = light[o + cols] + (light[o + cols + 1] - light[o + cols]) * u
        return top + (bottom - top) * (fy - j)
    }

    // endregion



    fun release() {
        // A hardware display list may still hold the bitmap, so leave recycling to Android.
        bitmap = null; ink = null
        cols = 0; rows = 0
        z = FloatArray(0); nx = FloatArray(0); ny = FloatArray(0); light = FloatArray(0); raw = FloatArray(0)
        bank = ByteArray(0); pixels = IntArray(0); puffs = FloatArray(0)
        spots = FloatArray(0); sorted = FloatArray(0); sizes = ByteArray(0)
        rampKey = 0
    }

    private companion object {
        const val PACE = 0.6f
        const val BANKS = 4
        const val TIERS = 3
        const val CHILDREN = 7
        const val GRAINS = 4
        const val FAMILY = 1 + CHILDREN * (1 + GRAINS)
        /** How much a puff borrows the normal of its billow, so light wraps the whole form. */
        const val FAMILY_NORMAL = 0.36f
        const val SIZES = 40
        /** Occlusion sample distance, in cells. */
        const val REACH = 3
        /** Distance between banks toward the viewer. */
        const val FLOOR = 300f
        // Per bank, far to near. FACING is how far the sun stands in front of the bank.
        val FACING = floatArrayOf(300f, 190f, 110f, 0f)
        val RADII = floatArrayOf(150f, 172f, 200f, 240f)
        val SPEED = floatArrayOf(5f, 9f, 15f, 24f)
        val PARALLAX = floatArrayOf(0.35f, 0.7f, 1.1f, 1.6f)
        val KEY = floatArrayOf(0.60f, 0.80f, 0.92f, 1.0f)
        val GLOW = floatArrayOf(0.55f, 0.75f, 0.8f, 0.9f)
        val HAZE = floatArrayOf(0.12f, 0.07f, 0.02f, 0f)
    }
}
