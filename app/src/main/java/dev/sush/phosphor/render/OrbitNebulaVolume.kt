package dev.sush.phosphor.render

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import dev.sush.phosphor.render.RenderKit.Companion.alpha
import dev.sush.phosphor.render.RenderKit.Companion.fraction
import dev.sush.phosphor.render.RenderKit.Companion.mix
import dev.sush.phosphor.render.RenderKit.Companion.smooth
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Two slabs of gas, each marched once through several slices of noise with light from the star
 * absorbed on the way. Every frame samples both at their own parallax and lets them drift.
 */
internal class NebulaGas {
    private class Slab(val light: FloatArray, val cover: FloatArray)
    private val buffer = ReliefBuffer()
    private var far: Slab? = null
    private var mid: Slab? = null
    private var tall = 0f
    private var starX = 0f
    private var columns = 0
    private var rows = 0
    private val ground = FloatArray(3)
    private val deep = FloatArray(3)
    private val blue = FloatArray(3)
    private val warm = FloatArray(3)

    fun draw(canvas: Canvas, f: Frame, star: Float, starY: Float, pulse: Float, paint: Paint) {
        if (tall != f.h || starX != star) { tall = f.h; starX = star; far = null; mid = null }
        val back = far ?: bake(f.h, star, starY, 0f).also { far = it }
        val front = mid ?: bake(f.h, star, starY, 1f).also { mid = it }
        val width = (110 + 90 * f.detail).toInt()
        val unit = 1000f / width
        val height = (f.h / unit).toInt() + 1
        buffer.ensure(width, height)
        unpack(f.c0, ground)
        unpack(mix(f.c0, f.c1, 0.42f), deep)
        unpack(f.c1, blue)
        unpack(f.c2, warm)
        val pixels = buffer.pixels
        val scale = unit / CELL
        val flow = f.amount * 5.5f
        val farX = (MARGIN - f.shiftX(0.22f)) / CELL; val farY = (MARGIN - f.shiftY(0.22f)) / CELL
        val midX = (MARGIN - f.shiftX(0.55f)) / CELL; val midY = (MARGIN - f.shiftY(0.55f)) / CELL
        for (row in 0 until height) {
            val y = row * scale
            // The dust below tints the gas around it.
            val low = smooth((y * CELL / f.h - 0.42f) * 4f)
            val wave = sin(y * 0.045f + f.t * 0.19f) * flow
            for (column in 0 until width) {
                val x = column * scale
                val sway = sin(x * 0.051f - f.t * 0.16f) * flow
                val fx = x + farX - wave * 0.6f; val fy = y + farY + sway * 0.6f
                val mx = x + midX + wave; val my = y + midY + sway
                val farLight = read(back.light, fx, fy); val farCover = read(back.cover, fx, fy)
                val glow = read(front.light, mx, my) * pulse; val cover = read(front.cover, mx, my)
                // Near gas absorbs what shines behind it before adding its own light.
                val through = 1f - 0.82f * cover
                val hot = max(0f, glow - 0.52f)
                var color = BLACK
                for (i in 0..2) {
                    val behind = ground[i] + deep[i] * farCover * 0.55f + blue[i] * farLight * 0.62f * pulse
                    val body = deep[i] * cover * 0.30f + blue[i] * glow + (255f - blue[i]) * hot * 0.9f +
                        warm[i] * glow * cover * (0.10f + 0.55f * low)
                    color = color or (Light3.shoulder(behind * through + body) shl (16 - 8 * i))
                }
                pixels[row * width + column] = color
            }
        }
        buffer.commit()
        buffer.draw(canvas, 0f, 0f, width * unit, height * unit, paint)
    }

    private fun bake(h: Float, star: Float, starY: Float, near: Float): Slab {
        columns = ((1000f + 2f * MARGIN) / CELL).toInt() + 2
        rows = ((h + 2f * MARGIN) / CELL).toInt() + 2
        val noise = SpaceNoise(if (near > 0f) 2719 else 5077)
        val light = FloatArray(columns * rows)
        val cover = FloatArray(columns * rows)
        val size = 0.0042f / (h / 1500f).coerceIn(0.45f, 1f)
        bakeRows(rows) { row -> for (column in 0 until columns) {
            val x = column * CELL - MARGIN; val y = row * CELL - MARGIN
            val dx = (x - star) * size; val dy = (y - starY) * size
            // A tilted belt keeps the clock and the dock in open sky.
            val belt = (y / h - 0.52f + 0.10f * (x / 1000f - 0.5f)) / 0.27f
            val envelope = exp(-belt * belt * belt * belt * 1.3f)
            var clear = 1f
            var sum = 0f
            for (slice in 0 until SLICES) {
                val z = slice.toFloat() / (SLICES - 1) - 0.5f
                val density = density(noise, x * size + z * 0.24f, y * size - z * 0.17f, near) * envelope
                val dz = z * 1.5f
                val reach = dx * dx + dy * dy + dz * dz
                // One tap on the way to the star is enough to cast soft shafts through the gas.
                val between = density(noise, (x * size - dx * 0.42f) + z * 0.24f, (y * size - dy * 0.42f) - z * 0.17f, near) * envelope
                val beam = exp(-between * 2.3f) / (0.30f + reach * 0.62f)
                sum += density * clear * beam
                clear *= 1f - density * 0.42f
            }
            val at = row * columns + column
            light[at] = sum * (0.45f - 0.12f * (1f - near))
            cover[at] = 1f - clear
        } }
        return Slab(light, cover)
    }

    /** Folded banks of gas: the noise is bent by itself before it is summed. */
    private fun density(noise: SpaceNoise, x: Float, y: Float, near: Float): Float {
        val bendX = noise.sample(x * 1.1f + 5f, y * 1.1f - 9f) - 0.5f
        val bendY = noise.sample(y * 1.2f + 17f, -x * 1.2f + 4f) - 0.5f
        val px = x * 0.80f + y * 0.60f + bendX * 1.9f; val py = y * 0.80f - x * 0.60f + bendY * 1.9f
        // Every octave turns, or the noise lattice would show through as a net.
        val body = noise.sample(px * 1.5f, py * 1.5f) * 0.50f +
            noise.sample((px * 0.7f - py * 0.7f) * 3.4f + bendY * 2f, (px * 0.7f + py * 0.7f) * 3.4f) * 0.30f +
            noise.sample((px * 0.3f + py * 0.95f) * 7.9f + bendX * 5f, (py * 0.3f - px * 0.95f) * 7.9f + 3f) * 0.13f +
            noise.sample(px * 17.3f - bendY * 9f, py * 17.3f + 5f) * 0.07f
        return smooth((body - 0.38f - 0.05f * near) * 3.1f)
    }

    private fun read(from: FloatArray, x: Float, y: Float): Float {
        val cx = x.coerceIn(0f, columns - 1.01f); val cy = y.coerceIn(0f, rows - 1.01f)
        val left = cx.toInt(); val top = cy.toInt()
        val u = cx - left; val v = cy - top
        val a = top * columns + left; val b = a + columns
        val near = from[a] + (from[a + 1] - from[a]) * u
        return near + (from[b] + (from[b + 1] - from[b]) * u - near) * v
    }

    private fun unpack(color: Int, into: FloatArray) {
        into[0] = Color.red(color).toFloat(); into[1] = Color.green(color).toFloat(); into[2] = Color.blue(color).toFloat()
    }

    fun release() {
        far = null; mid = null
        buffer.release()
    }

    private companion object {
        const val BLACK = -0x1000000
        /** Artwork units per baked cell, and the overscan for parallax and drift. */
        const val CELL = 6.2f
        const val MARGIN = 78f
        const val SLICES = 4
    }
}

/**
 * Solid dust as a relief map: a rounded, eroded surface height for every texel. Normals, shadows
 * cast toward the viewer's side and crevices all come from that height.
 */
internal class NebulaDust(f: Frame, private val bank: Boolean, starX: Float, private val starY: Float) {
    private val h = f.h
    private val seed = f.seed
    private val s = (h / 1900f).coerceIn(0.40f, 1f)
    private val top = h * (if (bank) 0.67f else 0.40f)
    private val bottom = h + 110f
    private val width = COLUMNS
    private val unit = (1000f + 2f * MARGIN) / width
    private val height = ((bottom - top) / unit).toInt().coerceAtLeast(16)
    private val noise = SpaceNoise(if (bank) 907 else 4201)
    private val relief = FloatArray(width * height)
    private val inside = FloatArray(width * height)
    private val wisp = FloatArray(width * height)
    private val target = RectF()
    private val image: Bitmap

    // Pillar placement: center, head height as a share of the frame, half width, lean and depth.
    private val count = if (s < 0.75f) 8 else 5
    private val px = FloatArray(count); private val head = FloatArray(count); private val half = FloatArray(count)
    private val lean = FloatArray(count); private val back = FloatArray(count)

    init {
        for (i in 0 until count) {
            val j = i % 5
            val shake = if (seed == 0) 0f else fraction(seed + i * 91) - 0.5f
            px[i] = if (count == 5) PLACE[j] * 1000f + 90f * shake else (i + 0.5f + 0.4f * (fraction(i * 7 + 3) - 0.5f)) * 1000f / count
            head[i] = h * (HEADS[j] + 0.05f * shake)
            half[i] = HALVES[j] * s
            lean[i] = LEANS[j] * s
            back[i] = DEPTHS[j] * s
        }
        raise()
        image = Bitmap.createBitmap(shade(f, starX), width, height, Bitmap.Config.ARGB_8888)
    }

    private fun raise() {
        bakeRows(height) { row -> for (column in 0 until width) {
            val x = -MARGIN + (column + 0.5f) * unit; val y = top + (row + 0.5f) * unit
            val at = row * width + column
            if (!bank && !near(x, y)) { inside[at] = -90f * s; relief[at] = -260f * s; continue }
            val u = x / s; val v = y / s
            val sway = (noise.sample(u * 0.0046f + 3f, v * 0.0030f) - 0.5f) * 130f * s
            // Starlight drives the dust downward, so its folds are longer than they are wide.
            val fold = noise.fractal(u * 0.0105f + sway * 0.004f, v * 0.0056f + 11f) - 0.5f
            val fray = noise.fractal(u * 0.034f + fold * 2.2f, v * 0.0125f + 31f) - 0.5f
            val billow = (fold * 128f + fray * 44f) * s
            var best = -90f * s
            var z = 0f
            if (bank) {
                val crest = h * 0.865f + (noise.sample(x * 0.0031f + 8f, 2.5f) - 0.55f) * h * 0.14f - (x / 1000f - 0.55f).pow(2) * h * 0.20f
                best = y - crest + billow
                z = 170f * s * (1f - exp(-max(0f, best) / (150f * s))) + (fold * 84f + fray * 16f) * s
            } else for (i in 0 until count) {
                val t = (y - head[i]) / (bottom - head[i])
                if (t < -0.12f) continue
                val bulge = exp(-((t - 0.06f) / 0.06f).pow(2))
                val r = radius(i, t)
                val axis = px[i] + sway + lean[i] * (1f - t)
                val dx = x - axis
                val dy = min(0f, y - head[i] - r)
                val depth = r + billow * (0.7f + 0.3f * bulge) - sqrt(dx * dx + dy * dy)
                val round = (depth / r).coerceIn(0f, 1f)
                val surface = r * sqrt(1f - (1f - round) * (1f - round)) + back[i]
                // Blend neighbors where they meet, so the columns grow out of one cloud.
                val blend = (0.5f + 0.5f * (depth - best) / (46f * s)).coerceIn(0f, 1f)
                val lift = blend * (1f - blend) * 46f * s
                z += (surface - z) * blend + lift * 0.5f
                best += (depth - best) * blend + lift
            }
            inside[at] = best
            relief[at] = if (best > 0f) z + (if (bank) 0f else (fold * 82f + fray * 13f) * s) else -260f * s
            wisp[at] = fray
        } }
    }

    /** Whether any pillar could reach this point at all. Empty sky needs no noise. */
    private fun near(x: Float, y: Float): Boolean {
        for (i in 0 until count) {
            val t = (y - head[i]) / (bottom - head[i])
            if (t < -0.12f) continue
            if (abs(x - px[i] - lean[i] * (1f - t)) < radius(i, t) + 190f * s) return true
        }
        return false
    }

    private fun radius(i: Int, t: Float): Float {
        val bulge = exp(-((t - 0.06f) / 0.06f).pow(2))
        return half[i] * (0.50f + 0.26f * bulge + 1.0f * max(0f, t) + 2.6f * max(0f, t).pow(3.2f))
    }

    private fun shade(f: Frame, starX: Float): IntArray {
        val pixels = IntArray(width * height)
        val body = mix(mix(f.c0, f.c2, if (bank) 0.05f else 0.12f), Color.BLACK, 0.15f)
        val sky = mix(f.c0, f.c1, 0.50f)
        val air = mix(f.c0, f.c1, 0.34f)
        val ember = f.c2
        val flame = mix(f.c2, Color.WHITE, 0.62f)
        val haze = mix(f.c1, Color.WHITE, 0.35f)
        val rim = 40f * s
        bakeRows(height) { row -> for (column in 0 until width) {
            val at = row * width + column
            val depth = inside[at]
            if (depth <= -rim && !bank) continue
            val x = -MARGIN + (column + 0.5f) * unit; val y = top + (row + 0.5f) * unit
            // Loose wisps hang in the space between the pillars and the near bank.
            val mist = if (bank) mist(x, y) else 0f
            if (depth <= -rim) {
                if (mist > 0f) pixels[at] = alpha(mix(sky, haze, 0.22f), (255f * mist).toInt())
                continue
            }
            var lx = starX - x; var ly = y - starY
            val distance = sqrt(lx * lx + ly * ly)
            val falloff = (if (bank) 0.95f else 1f) / (1f + (distance / (680f * s)).pow(2))
            // Loose dust and warm vapor drift off the surface before it becomes solid.
            val ox = inside[max(at - 3, 0)] - inside[min(at + 3, inside.size - 1)]
            val oy = inside[min(at + 3 * width, inside.size - 1)] - inside[max(at - 3 * width, 0)]
            val along = (ox * lx + oy * ly) / (distance * sqrt(ox * ox + oy * oy) + 0.01f)
            val toward = smooth(0.5f + 0.62f * along)
            val vapor = smooth(1f + depth / rim) * falloff * (0.62f + 3.4f * wisp[at]).coerceAtLeast(0f) * (0.12f + 1.1f * toward)
            if (depth <= 0f) {
                pixels[at] = alpha(mix(mix(haze, ember, 0.62f), sky, mist * 1.5f), (255f * max(mist, 0.59f * vapor)).toInt())
                continue
            }
            val z = relief[at]
            val l = max(0, column - 3); val r = min(width - 1, column + 3)
            val a = max(0, row - 3); val b = min(height - 1, row + 3)
            val gx = ((edge(row * width + r, z) - edge(row * width + l, z)) / (6f * unit)).coerceIn(-3f, 3f)
            val gy = ((edge(b * width + column, z) - edge(a * width + column, z)) / (6f * unit)).coerceIn(-3f, 3f)
            val n = 1f / sqrt(gx * gx + gy * gy + 1f)
            val nx = -gx * n; val ny = gy * n
            val lz = (if (bank) -60f else 10f) * s - z * 0.4f
            val m = 1f / sqrt(lx * lx + ly * ly + lz * lz)
            lx *= m; ly *= m
            val open = shadow(column, row, z, lx, -ly)
            val lit = max(0f, nx * lx + ny * ly + n * lz * m) * open * falloff
            val hollow = hollow(column, row, z)
            // Light soaks a little way into the dust, so thin edges glow and thick cores stay dark.
            val soak = exp(-max(0f, depth) / (18f * s)) * (0.05f + 0.95f * toward) * falloff
            val fill = max(0f, -nx * 0.75f + n * 0.2f) * hollow
            val far = if (bank) 0f else 0.46f * smooth((y / h - 0.62f) / 0.28f)
            var color = 0
            for (shift in 16 downTo 0 step 8) {
                val c = (body ushr shift and 255) * (0.25f + 0.75f * hollow) + (sky ushr shift and 255) * fill * 0.34f +
                    (ember ushr shift and 255) * (lit * 1.35f + soak * 2.3f) + (flame ushr shift and 255) * (lit * lit * 0.45f + soak * soak * 2.8f)
                color = color or (Light3.shoulder(c + ((air ushr shift and 255) - c) * far) shl shift)
            }
            val solid = smooth((depth + wisp[at] * 30f * s) / (24f * s) + 0.16f)
            pixels[at] = alpha(color, (255f * max(solid, max(mist, 0.59f * vapor))).toInt())
        } }
        return pixels
    }

    private fun mist(x: Float, y: Float): Float {
        val u = x / s; val v = y / s
        val bend = noise.sample(u * 0.0045f, v * 0.006f + 50f) - 0.5f
        val strand = noise.fractal(u * 0.0050f + bend * 1.3f, v * 0.0170f + bend * 2.6f + 70f)
        val rise = smooth((y - top) / (h * 0.10f))
        return 0.24f * smooth((strand - 0.47f) * 4.5f) * rise
    }

    /** Outside the silhouette the surface falls away behind, which bends edge normals outward. */
    private fun edge(at: Int, z: Float) = if (inside[at] > 0f) relief[at] else z - 5f * unit

    private fun shadow(column: Int, row: Int, z: Float, dx: Float, dy: Float): Float {
        var open = 1f
        var step = 3f
        for (i in 0 until 9) {
            val c = (column + dx * step).toInt(); val r = (row + dy * step).toInt()
            if (c !in 0 until width || r !in 0 until height) break
            val rise = relief[r * width + c] - z - step * unit * 0.20f
            open = min(open, 1f - rise / (16f * s))
            step *= 1.45f
        }
        return smooth(open)
    }

    private fun hollow(column: Int, row: Int, z: Float): Float {
        var higher = 0f
        for (i in 0 until 4) {
            val c = column + OFFSETS[i * 2]; val r = row + OFFSETS[i * 2 + 1]
            if (c in 0 until width && r in 0 until height) higher += max(0f, relief[r * width + c] - z)
        }
        return 1f / (1f + higher / (26f * s))
    }

    fun draw(canvas: Canvas, f: Frame, paint: Paint, parallax: Float, rise: Float, opacity: Int) {
        val x = -MARGIN + f.shiftX(parallax)
        val y = f.shiftY(parallax)
        target.set(x, bottom - (bottom - top) * rise + y, x + width * unit, bottom + y)
        paint.shader = null
        paint.alpha = opacity
        canvas.drawBitmap(image, null, target, paint)
        paint.alpha = 255
    }

    private companion object {
        const val COLUMNS = 440
        const val MARGIN = 92f
        val PLACE = floatArrayOf(0.33f, 0.68f, 0.07f, 0.93f, 0.52f)
        val HEADS = floatArrayOf(0.495f, 0.605f, 0.655f, 0.690f, 0.745f)
        val HALVES = floatArrayOf(78f, 62f, 74f, 66f, 44f)
        val LEANS = floatArrayOf(46f, -26f, 38f, -44f, 18f)
        val DEPTHS = floatArrayOf(30f, -10f, 60f, 45f, -40f)
        val OFFSETS = intArrayOf(9, 0, -9, 0, 0, 9, 0, -9)
    }
}
