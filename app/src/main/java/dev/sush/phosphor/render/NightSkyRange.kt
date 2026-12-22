package dev.sush.phosphor.render

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import androidx.core.graphics.createBitmap
import dev.sush.phosphor.render.RenderKit.Companion.fraction
import dev.sush.phosphor.render.RenderKit.Companion.mix
import dev.sush.phosphor.render.RenderKit.Companion.smooth
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * One mountain range: an alpine heightfield seen in perspective from across the valley. The
 * carving keeps light and snow apart from ink, so a palette edit only repaints the rock.
 */
internal class NightSkyRange(private val layer: Int) {
    // Slots of the packed relief: moonlight, afterglow, snow and valley air, 8 bits each.
    private var relief = IntArray(0)
    private val skyline = IntArray(COLS)
    private val edge = IntArray(COLS)
    private var rows = 0
    private var bitmap: Bitmap? = null
    private var carved = 0L
    private var inked = 0L
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val bounds = RectF()
    private var top = 0f

    // A coarse copy of the slopes for lights that move.
    private val facing = FloatArray(GLOW_W * GLOW_H)
    private val rising = FloatArray(GLOW_W * GLOW_H)
    private val catches = FloatArray(GLOW_W * GLOW_H)
    private val flash = ReliefBuffer()
    private val add = Paint(Paint.FILTER_BITMAP_FLAG)

    fun draw(canvas: Canvas, f: Frame, dx: Float, dy: Float) {
        val shape = f.h.toBits().toLong() * 31 + f.seed
        if (bitmap == null || shape != carved) { carve(f); carved = shape; inked = 0L }
        val inks = ((f.c0.toLong() * 31 + f.c1) * 31 + f.c2) or 1L
        if (inked != inks) { tint(f); inked = inks }
        bounds.set(LEFT + dx, top + dy, LEFT + COLS * STEP + dx, top + rows * STEP + dy)
        canvas.drawBitmap(checkNotNull(bitmap), null, bounds, paint)
    }

    /**
     * Light from passing meteors. [lights] holds x, y, strength and reach for each of [count]
     * sources, already in the space of this layer.
     */
    fun light(canvas: Canvas, k: RenderKit, lights: FloatArray, count: Int, color: Int, dx: Float, dy: Float) {
        if (count == 0) return
        flash.ensure(GLOW_W, GLOW_H)
        val red = Color.red(color); val green = Color.green(color); val blue = Color.blue(color)
        val stepX = COLS * STEP / GLOW_W; val stepY = rows * STEP / GLOW_H
        var any = false
        for (j in 0 until GLOW_H) for (i in 0 until GLOW_W) {
            val at = j * GLOW_W + i
            var sum = 0f
            if (catches[at] > 0f) for (n in 0 until count) {
                val lx = lights[n * 4] - dx - LEFT - (i + .5f) * stepX
                val ly = top + (j + .5f) * stepY - lights[n * 4 + 1] + dy
                val reach = lights[n * 4 + 3]
                val d = lx * lx + ly * ly
                if (d > reach * reach * 6f) continue
                // The source hangs a little in front of the range, so facing slopes brighten.
                val lz = reach * .45f
                val lambert = (facing[at] * lx + rising[at] * ly + .55f * lz) / sqrt(d + lz * lz)
                if (lambert > 0f) sum += lights[n * 4 + 2] * lambert / (1f + d / (reach * reach) * 2.4f)
            }
            val bright = sum * catches[at]
            // Roll off, so snow under a close meteor keeps its shape.
            val v = .72f * bright / (.62f + bright)
            if (v > .004f) any = true
            flash.pixels[at] = -0x1000000 or ((red * v).toInt() shl 16) or ((green * v).toInt() shl 8) or (blue * v).toInt()
        }
        if (!any) return
        flash.commit()
        k.additive(add, true)
        flash.draw(canvas, bounds.left, bounds.top, bounds.right, bounds.bottom, add)
        k.reset(add)
    }

    private fun carve(f: Frame) {
        val h = f.h
        val noise = SpaceNoise(431 + layer * 97 + f.seed)
        val eye = h * .69f
        val foot = h * FOOT[layer] - eye
        val rise = h * RISE[layer]
        // Shorter screens get more, narrower peaks instead of flattened ones.
        val spread = (h / 2167f).coerceAtMost(1f).pow(.62f)
        val field = FloatArray(COLS * SLICES)
        val summits = SUMMITS[layer]
        for (z in 0 until SLICES) {
            val d = z / (SLICES - 1f) * 2f - 1f
            val scale = 1f / (1f + d * PERSPECTIVE)
            val deep = d * DEPTH[layer] * spread
            for (x in 0 until COLS) {
                val wx = ((LEFT + x * STEP) - 500f) / scale / spread
                val wz = deep / spread
                val warp = noise.sample(wx * .006f + 3f, wz * .006f) - .5f
                val warp2 = noise.sample(wx * .006f + 31f, wz * .006f + 9f) - .5f
                var peak = 0f
                for (s in summits.indices step 3) {
                    val px = summits[s] + 90f * (fraction(f.seed xor s * 7 + layer) - .5f) * if (f.seed == 0) 0f else 1f
                    // Wide lenses see past the last summit, so the chain repeats with new heights.
                    val run = wx - px + warp * 60f
                    val tile = Math.round(run / CHAIN)
                    val ex = run - tile * CHAIN
                    // Alternate summits stand forward and back, so their flanks interlock.
                    val ez = wz + warp2 * 60f + ((s / 3) % 3 - 1) * 34f
                    // Three aretes and three faces make a horn rather than a cone.
                    val turn = atan2(ez, ex) * 3f + s * 1.7f
                    val dist = sqrt(ex * ex + ez * ez) * (1f + .2f * cos(turn)) / summits[s + 2]
                    if (dist < 1f) {
                        val fall = 1f - dist
                        val grown = if (tile == 0) 1f else .62f + .38f * fraction(tile * 41 + s + layer)
                        peak = max(peak, grown * summits[s + 1] * fall * (.62f + .38f * fall))
                    }
                }
                val fine = SCALE[layer]
                var amp = .5f; var freq = .012f * fine; var sum = 0f; var weight = 1f
                for (o in 0 until 5) {
                    val n = 1f - abs(2f * noise.sample(wx * freq + o * 11f, wz * freq * 1.15f + o * 5f) - 1f)
                    val ridge = n * n * weight
                    sum += ridge * amp
                    weight = (ridge * 1.7f).coerceIn(0f, 1f)
                    amp *= .5f; freq *= 2.07f
                }
                val hills = .17f * smooth(1f - abs(d) * .9f) * noise.sample(wx * .008f + 50f, wz * .01f)
                // The front edge comes down to the valley, or it would show as a cut wall.
                field[z * COLS + x] = smooth((d + 1f) * 4f) * rise * (peak * (.8f + .3f * sum) + sum * (.1f + .06f * peak) + hills)
            }
        }
        val shade = IntArray(COLS * SLICES)
        val across = STEP / spread
        val back = 2f * DEPTH[layer] * spread / (SLICES - 1)
        for (z in 0 until SLICES) {
            var shadow = -1e9f
            for (x in 0 until COLS) {
                val at = z * COLS + x
                val here = field[at]
                val l = field[if (x > 0) at - 1 else at]; val r = field[if (x < COLS - 1) at + 1 else at]
                val n = field[if (z > 0) at - COLS else at]; val u = field[if (z < SLICES - 1) at + COLS else at]
                val gx = (r - l) / (2f * STEP); val gz = (u - n) / (2f * back)
                val inv = 1f / sqrt(1f + gx * gx + gz * gz)
                // The moon is high on the left behind us; the last of dusk is low on the right.
                shadow = max(here, shadow - STEP * .62f)
                val sun = 1f - smooth((shadow - here) / (rise * .035f))
                val moon = ((-.62f * -gx + .52f + .58f * gz) * inv).coerceIn(0f, 1f) * (.12f + .88f * sun)
                val dusk = ((.9f * -gx + .16f + .12f * gz) * inv).coerceIn(0f, 1f)
                val wide = 9
                val around = (field[z * COLS + (x - wide).coerceAtLeast(0)] + field[z * COLS + (x + wide).coerceAtMost(COLS - 1)] +
                    field[(z - 5).coerceAtLeast(0) * COLS + x] + field[(z + 5).coerceAtMost(SLICES - 1) * COLS + x]) * .25f
                val open = (.72f + (here - around) / (rise * .1f)).coerceIn(.22f, 1f)
                val level = here / rise
                val drift = noise.sample(x * .11f, z * .13f) - .5f
                val snow = smooth((level - SNOW[layer] + drift * .22f) * 5f) * smooth((inv - .34f + drift * .3f) * 5f)
                shade[at] = ((moon * open * 255).toInt() shl 24) or ((dusk * open * 255).toInt() shl 16) or
                    ((snow * 255).toInt() shl 8) or (((level * 1.5f).coerceIn(0f, 1f)) * 255).toInt()
            }
        }
        // Project: the front of the range hides what lies behind it, column by column.
        var highest = 1e9f
        for (z in 0 until SLICES) {
            val scale = 1f / (1f + (z / (SLICES - 1f) * 2f - 1f) * PERSPECTIVE)
            for (x in 0 until COLS) highest = minOf(highest, eye + (foot - field[z * COLS + x]) * scale)
        }
        top = highest - 2f * STEP
        rows = (((eye + foot / (1f - PERSPECTIVE)) - top) / STEP).toInt() + 2
        relief = IntArray(COLS * rows)
        for (x in 0 until COLS) {
            var floor = rows
            var crest = rows.toFloat()
            var last = shade[x]
            var lastRow = rows.toFloat()
            for (z in 0 until SLICES) {
                val scale = 1f / (1f + (z / (SLICES - 1f) * 2f - 1f) * PERSPECTIVE)
                val at = z * COLS + x
                val rowAt = ((eye + (foot - field[at]) * scale) - top) / STEP
                val value = shade[at]
                val row = rowAt.toInt().coerceIn(0, rows)
                if (row < floor) {
                    val run = (lastRow - rowAt).coerceAtLeast(1f)
                    for (y in row until floor) relief[y * COLS + x] = blend(value, last, ((y - rowAt) / run).coerceIn(0f, 1f))
                    floor = row
                    crest = rowAt
                }
                last = value
                lastRow = rowAt
            }
            skyline[x] = floor.coerceAtMost(rows - 1)
            edge[x] = ((1f + floor - crest) * 255).toInt().coerceIn(0, 255)
        }
        bitmap = createBitmap(COLS, rows)
        catchLight()
    }

    private fun blend(a: Int, b: Int, u: Float): Int {
        var out = 0
        for (shift in 0..24 step 8) {
            val from = a ushr shift and 255
            out = out or ((from + ((b ushr shift and 255) - from) * u).toInt() shl shift)
        }
        return out
    }

    /** Derive rough slope directions from the two fixed lights, which face opposite ways. */
    private fun catchLight() {
        for (j in 0 until GLOW_H) for (i in 0 until GLOW_W) {
            val at = j * GLOW_W + i
            val x0 = i * COLS / GLOW_W; val x1 = (i + 1) * COLS / GLOW_W
            val y0 = j * rows / GLOW_H; val y1 = (j + 1) * rows / GLOW_H
            var moon = 0; var dusk = 0; var snow = 0; var covered = 0; var n = 0
            for (y in y0 until y1 step 2) for (x in x0 until x1 step 2) {
                n++
                if (y <= skyline[x]) continue
                val v = relief[y * COLS + x]
                moon += v ushr 24; dusk += v ushr 16 and 255; snow += v ushr 8 and 255; covered++
            }
            // Cells cut by the skyline stay dark, or the light would leak into the sky.
            if (covered < n || n == 0) { catches[at] = 0f; continue }
            val lean = (dusk - moon) / (255f * n)
            facing[at] = lean.coerceIn(-.8f, .8f)
            rising[at] = .45f
            catches[at] = .16f + .84f * snow / (255f * n)
        }
    }

    private fun tint(f: Frame) {
        val pixels = IntArray(COLS * rows)
        val moon = mix(f.c1, Color.WHITE, .62f)
        val rock = mix(mix(f.c1, Color.WHITE, .22f), Color.BLACK, .5f)
        val white = mix(f.c1, Color.WHITE, .94f)
        val air = mix(f.c0, f.c1, AIR_TONE[layer])
        val ambient = mix(f.c0, f.c1, .5f)
        val body = FloatArray(6); val lit = FloatArray(6); val fill = FloatArray(3); val far = FloatArray(3)
        for (c in 0..2) {
            val shift = 16 - 8 * c
            fun part(color: Int) = (color ushr shift and 255) / 255f
            body[c] = part(rock); body[c + 3] = part(white)
            lit[c] = part(moon) * MOON[layer]; lit[c + 3] = part(f.c2) * DUSK[layer]
            fill[c] = part(ambient) * .34f; far[c] = part(air) * 255f
        }
        for (y in 0 until rows) {
            // Mist pools at the foot of the range and thins with height.
            val low = smooth((y / (rows - 1f) - .34f) * 1.55f)
            for (x in 0 until COLS) {
                if (y < skyline[x]) continue
                val at = y * COLS + x
                val v = relief[at]
                val key = (v ushr 24) / 255f; val glow = (v ushr 16 and 255) / 255f
                val snow = (v ushr 8 and 255) / 255f; val level = (v and 255) / 255f
                val mist = (AIR[layer] + (1f - AIR[layer]) * low * (1f - .55f * level)).coerceIn(0f, 1f)
                var out = 0
                for (c in 0..2) {
                    val base = body[c] + (body[c + 3] - body[c]) * snow
                    val light = 255f * base * (fill[c] + key * lit[c] + glow * glow * lit[c + 3])
                    out = out shl 8 or Light3.shoulder(light + (far[c] - light) * mist)
                }
                // The cut at the bottom dissolves into the fog floor.
                val solid = (255 * smooth((rows - 1f - y) / (rows * .13f))).toInt()
                pixels[at] = ((if (y == skyline[x]) minOf(edge[x], solid) else solid) shl 24) or out
            }
        }
        checkNotNull(bitmap).setPixels(pixels, 0, COLS, 0, 0, COLS, rows)
    }

    fun release() {
        bitmap = null
        relief = IntArray(0)
        flash.release()
    }

    private companion object {
        const val LEFT = -110f
        const val STEP = 1.25f
        const val COLS = 976
        const val SLICES = 132
        const val PERSPECTIVE = .24f
        const val CHAIN = 1180f
        const val GLOW_W = 122
        const val GLOW_H = 34
        // Far, middle and near ranges. Screen heights are shares of the canvas height.
        val FOOT = floatArrayOf(.762f, .822f, .888f)
        val RISE = floatArrayOf(.118f, .112f, .1f)
        val DEPTH = floatArrayOf(170f, 170f, 150f)
        val SCALE = floatArrayOf(1f, .9f, .85f)
        val SNOW = floatArrayOf(.2f, .34f, .62f)
        val AIR = floatArrayOf(.3f, .14f, .03f)
        val AIR_TONE = floatArrayOf(.52f, .42f, .26f)
        val MOON = floatArrayOf(1.05f, .95f, .5f)
        val DUSK = floatArrayOf(1.05f, .85f, .34f)
        // Summits as x, height and radius. Each range leaves a gap the next one can be seen through.
        val SUMMITS = arrayOf(
            floatArrayOf(-470f, .7f, 210f, -285f, .5f, 170f, -90f, .74f, 190f, 78f, 1f, 260f, 255f, .62f, 180f, 420f, .5f, 170f, 560f, .72f, 220f),
            floatArrayOf(-590f, .75f, 230f, -390f, 1f, 250f, -215f, .56f, 180f, 10f, .3f, 190f, 215f, .56f, 190f, 400f, .92f, 250f, 600f, .7f, 230f),
            floatArrayOf(-560f, .9f, 290f, -330f, .42f, 220f, -120f, .62f, 230f, 90f, .3f, 220f, 330f, .5f, 230f, 560f, 1f, 310f),
        )
    }
}
