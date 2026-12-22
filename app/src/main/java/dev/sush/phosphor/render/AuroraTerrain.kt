package dev.sush.phosphor.render

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import androidx.core.graphics.createBitmap
import dev.sush.phosphor.render.RenderKit.Companion.alpha
import dev.sush.phosphor.render.RenderKit.Companion.mix
import dev.sush.phosphor.render.RenderKit.Companion.smooth
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Ridges carved once as height fields. Each keeps its own ambient relief plus one light map,
 * with cast shadows, per lamp position in [lamps]. The maps are mixed again whenever the light
 * has moved by a visible step, so the rock is relit without carving or stacking layers.
 */
internal class AuroraTerrain(private val lamps: FloatArray, private val ridges: Array<Ridge>) {
    /**
     * One plane. [profile] holds evenly spaced crest heights, west to east. The lamp stands
     * [lampHeight] above the shore and [lampDepth] behind the front of the plane, so a negative
     * value lights the faces we see and a positive one leaves them backlit. [gain] is its exposure, and [foot] how far
     * below the shore it stands.
     */
    class Ridge(val profile: IntArray, val depth: Float, val terrace: Float, val lampHeight: Float,
        val lampDepth: Float, val reach: Float, val snow: Float, val seed: Int, val gain: Float = 1f, val foot: Float = 0f)

    private class Relief(val rows: Int, val shade: ByteArray, val light: Array<ByteArray>, val skyline: IntArray, val edgeAlpha: IntArray)
    private val reliefs = arrayOfNulls<Relief>(ridges.size)
    private val inks = Array(ridges.size) { IntArray(0) }
    private val lit = Array(ridges.size) { IntArray(0) }
    private val bitmaps = arrayOfNulls<Bitmap>(ridges.size)
    private val lefts = FloatArray(ridges.size)
    private val tops = FloatArray(ridges.size)
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val bounds = RectF()
    private var key = 0L
    private var scale = 1f

    // The light in the bitmaps and the light asked for: strength at each lamp and one color.
    private val weights = IntArray(lamps.size)
    private val wanted = IntArray(lamps.size)
    private var color = 0
    private var wantedColor = 0
    private val red = IntArray(LEVELS); private val green = IntArray(LEVELS); private val blue = IntArray(LEVELS)

    val count get() = ridges.size

    /** Prepare the maps and place every plane. [haze] is the air color; [air] its share per plane. */
    fun place(f: Frame, haze: Int, rock: Int, air: FloatArray) {
        val next = ((f.c0.toLong() * 31 + f.c1) * 31 + f.c2) * 31 + haze
        if (bitmaps[0] == null || next != key) { key = next; tint(f, haze, rock, air); color = 0 }
        scale = minOf(1f, f.h / 1450f)
        for (i in ridges.indices) {
            val r = ridges[i]
            lefts[i] = LEFT + f.shiftX(r.depth)
            tops[i] = f.h * SHORE + f.shiftY(r.depth) - (checkNotNull(reliefs[i]).rows - TOE) * STEP * scale + r.foot * scale
        }
    }

    /** Spread a light at [x] over the two lamps beside it. */
    fun aim(x: Float, strength: Float, color: Int) {
        var i = 0
        while (i < lamps.size - 2 && lamps[i + 1] < x) i++
        val u = (((x - lamps[i]) / (lamps[i + 1] - lamps[i])).coerceIn(0f, 1f) * 16f).roundToInt() / 16f
        for (l in lamps.indices) light(l, strength * when (l) { i -> 1f - u; i + 1 -> u; else -> 0f }, color)
    }

    /** Set each lamp on its own, for a light source as wide as the sky. */
    fun light(lamp: Int, strength: Float, color: Int) {
        // Steps of one in 48 are too small to see, and most frames then reuse the last mix.
        wanted[lamp] = (strength * 48f).roundToInt().coerceIn(0, 96)
        wantedColor = color
    }

    /** Mix the light maps for the current lamps. Call after placing and lighting. */
    fun expose() {
        if (color == wantedColor && weights.contentEquals(wanted)) return
        color = wantedColor
        wanted.copyInto(weights)
        for (layer in ridges.indices) {
            val relief = checkNotNull(reliefs[layer])
            val gain = ridges[layer].gain
            for (i in 0 until LEVELS) {
                val v = i / 256f
                // Deepen the half light so faces turned to the lamp stand out.
                val s = (v * (0.22f + 0.95f * minOf(v, 1.2f)) * gain).coerceAtMost(3.7f)
                red[i] = (Color.red(color) * s).toInt()
                green[i] = (Color.green(color) * s).toInt()
                blue[i] = (Color.blue(color) * s).toInt()
            }
            val from = inks[layer]; val to = lit[layer]
            val a = relief.light[0]; val b = relief.light[1]; val c = relief.light[2]
            val wa = weights[0]; val wb = weights[1]; val wc = weights[2]
            for (at in from.indices) {
                val base = from[at]
                if (base == 0) continue
                val s = ((a[at].toInt() and 255) * wa + (b[at].toInt() and 255) * wb + (c[at].toInt() and 255) * wc) / 48
                val v = if (s < LEVELS) s else LEVELS - 1
                to[at] = (base and -0x1000000) or (SHOULDER[(base ushr 16 and 255) + red[v]] shl 16) or
                    (SHOULDER[(base ushr 8 and 255) + green[v]] shl 8) or SHOULDER[(base and 255) + blue[v]]
            }
            bitmaps[layer]?.setPixels(to, 0, COLS, 0, 0, COLS, relief.rows)
        }
    }

    fun draw(canvas: Canvas, layer: Int) {
        val relief = reliefs[layer] ?: return
        val bitmap = bitmaps[layer] ?: return
        bounds.set(lefts[layer], tops[layer], lefts[layer] + COLS * STEP, tops[layer] + relief.rows * STEP * scale)
        canvas.drawBitmap(bitmap, null, bounds, paint)
    }

    /** The lit color of the frontmost rock at a point, or 0 where the sky shows. */
    fun probe(x: Float, y: Float): Int {
        for (layer in ridges.indices.reversed()) {
            val relief = reliefs[layer] ?: continue
            val col = ((x - lefts[layer]) / STEP).toInt()
            val row = ((y - tops[layer]) / (STEP * scale)).toInt()
            if (col !in 0 until COLS || row < 0) continue
            val c = lit[layer][minOf(row, relief.rows - 1) * COLS + col]
            if (c != 0) return c
        }
        return 0
    }

    /** Picture height of the skyline of [layer] at [x]. */
    fun crest(layer: Int, x: Float): Float {
        val relief = reliefs[layer] ?: return 0f
        val col = ((x - lefts[layer]) / STEP).toInt().coerceIn(0, COLS - 1)
        return (tops[layer] + relief.skyline[col] * STEP * scale)
    }

    private fun tint(f: Frame, haze: Int, rock: Int, air: FloatArray) {
        for (layer in ridges.indices) {
            val relief = reliefs[layer] ?: carve(ridges[layer]).also { reliefs[layer] = it }
            val dark = mix(mix(f.c0, Color.BLACK, 0.45f), haze, air[layer] * 0.8f)
            val pale = mix(mix(f.c0, rock, 0.24f), haze, air[layer])
            val pixels = IntArray(COLS * relief.rows)
            for (row in 0 until relief.rows) {
                // Air pools at the foot of each plane and sets it off from the one in front.
                val fog = smooth((row - (relief.rows - TOE - 34)) / 40f) * air[layer] * 0.75f
                for (x in 0 until COLS) {
                    val at = row * COLS + x
                    val shade = relief.shade[at].toInt() and 255
                    if (shade == 0) continue
                    val c = mix(mix(dark, pale, shade / 255f), haze, fog)
                    var cover = if (row == relief.skyline[x]) relief.edgeAlpha[x] / 255f else 1f
                    if (ridges[layer].foot > 0f) {
                        // A butte on the plain ends at its foot, and where it has no height.
                        cover *= smooth(((relief.rows - TOE - relief.skyline[x]) * STEP - 24f) / 14f) *
                            (1f - smooth((row - (relief.rows - TOE) + 3) / 9f))
                    }
                    pixels[at] = alpha(c, (cover * 255f).toInt())
                }
            }
            inks[layer] = pixels
            if (lit[layer].size != pixels.size) lit[layer] = IntArray(pixels.size)
            if (bitmaps[layer] == null) bitmaps[layer] = createBitmap(COLS, relief.rows)
        }
    }

    private fun carve(ridge: Ridge): Relief {
        val profile = ridge.profile
        val noise = SpaceNoise(ridge.seed)
        val heights = FloatArray(COLS * SLICES)
        for (z in 0 until SLICES) {
            val depth = z / (SLICES - 1f)
            val rise = sin(depth * 2.14f)
            for (x in 0 until COLS) {
                val detail = noise.sample(x * 0.049f + depth * 2f, depth * 4.4f)
                val fold = noise.sample(x * 0.018f - depth, depth * 2f)
                val station = (x.toFloat() / (COLS - 1) * profile.lastIndex +
                    (fold - 0.5f) * 0.82f + (1f - depth) * 0.45f).coerceIn(0f, profile.lastIndex - 0.001f)
                val left = station.toInt()
                val u = station - left
                val peak = profile[left] + u * (profile[left + 1] - profile[left])
                // Rills converge toward the foot of the slope.
                val rills = 1f - abs(2f * detail - 1f)
                val scree = noise.sample(x * 0.21f + depth * 1.7f, depth * 15f) - 0.5f
                var rock = peak * rise * (0.69f + 0.28f * fold + 0.16f * rills) + scree * 6f * rise
                if (ridge.terrace > 0f) {
                    // Hard beds stand as cliffs and soft ones weather back into benches.
                    val step = ridge.terrace * (0.85f + 0.3f * fold)
                    val bed = floor(rock / step)
                    val v = rock / step - bed
                    rock = (bed + smooth((v - 0.10f) / 0.42f)) * step * 0.90f + rock * 0.10f + scree * 0.9f
                }
                heights[z * COLS + x] = rock
            }
        }
        val rows = ((heights.max() + SLICES * TILT) / STEP).roundToInt() + 3 + TOE
        val shade = ByteArray(COLS * rows)
        val light = Array(lamps.size) { ByteArray(COLS * rows) }
        val skylines = IntArray(COLS)
        val edgeAlpha = IntArray(COLS)
        val now = FloatArray(lamps.size + 1)
        val before = FloatArray(lamps.size + 1)
        for (x in 0 until COLS) {
            var skyline = rows
            var crest = rows.toFloat()
            // Near samples hide the backs of the ridges. Fill only newly exposed rock.
            for (z in 1 until SLICES) {
                val i = z * COLS + x
                val height = heights[i]
                val elevation = (rows - TOE - (height + z * TILT) / STEP).coerceIn(0f, rows - 1f)
                crest = minOf(crest, elevation)
                val row = elevation.toInt()
                if (row >= skyline) continue
                relight(ridge, noise, heights, x, z, now)
                if (skyline == rows) now.copyInto(before)
                val span = (skyline - row).toFloat()
                for (y in row until skyline) {
                    val u = (y - row) / span
                    val at = y * COLS + x
                    shade[at] = (now[0] + (before[0] - now[0]) * u).toInt().coerceIn(1, 255).toByte()
                    for (l in lamps.indices) light[l][at] = (now[l + 1] + (before[l + 1] - now[l + 1]) * u).toInt().coerceIn(0, 255).toByte()
                }
                now.copyInto(before)
                skyline = row
            }
            skylines[x] = skyline
            edgeAlpha[x] = ((1f + skyline - crest) * 255f).roundToInt().coerceIn(0, 255)
            for (l in lamps.indices) {
                val at = skyline * COLS + x
                light[l][at] = ((light[l][at].toInt() and 255) * edgeAlpha[x] / 255).toByte()
            }
        }
        if (ridge.lampDepth > 0f) rim(ridge, rows, skylines, light)
        return Relief(rows, shade, light, skylines, edgeAlpha)
    }

    /** A plane with its lamp behind it glows along the crest, most where the crest falls toward the lamp. */
    private fun rim(ridge: Ridge, rows: Int, skylines: IntArray, light: Array<ByteArray>) {
        for (l in lamps.indices) for (x in 0 until COLS) {
            val away = lamps[l] - (LEFT + x * STEP)
            val side = if (away > 0f) 4 else -4
            val fall = skylines[(x + side).coerceIn(0, COLS - 1)] - skylines[(x - side).coerceIn(0, COLS - 1)]
            val glow = 250f * exp(-abs(away) / ridge.reach) * (0.30f + 0.70f * smooth(fall / 7f + 0.2f))
            // On a steep edge the line runs down to the next column, so it never breaks into dots.
            val drop = (skylines[(x + side / 4).coerceIn(0, COLS - 1)] - skylines[x]).coerceIn(0, 24)
            for (row in 0 until drop + RIM) {
                val at = minOf(skylines[x] + row, rows - 1) * COLS + x
                val v = 1f - (row - drop).coerceAtLeast(0) / RIM.toFloat()
                light[l][at] = ((light[l][at].toInt() and 255) + glow * v * v).toInt().coerceAtMost(255).toByte()
            }
        }
    }

    /** Ambient relief into [out] 0, then the light from every lamp with its cast shadow. */
    private fun relight(ridge: Ridge, noise: SpaceNoise, heights: FloatArray, x: Int, z: Int, out: FloatArray) {
        val i = z * COLS + x
        val height = heights[i]
        val across = (heights[z * COLS + minOf(x + 1, COLS - 1)] - heights[z * COLS + max(x - 1, 0)]) / (2f * STEP)
        val back = (heights[minOf(z + 1, SLICES - 1) * COLS + x] - heights[(z - 1) * COLS + x]) / (2f * SLICE)
        val grain = noise.sample(x * 0.31f, z * 0.40f + height * 0.05f) - 0.5f
        var nx = -across + grain * 0.24f; var ny = 1f; var nz = -back + grain * 0.3f
        val n = 1f / sqrt(nx * nx + 1f + nz * nz)
        nx *= n; ny *= n; nz *= n
        val high = (height / 150f).coerceIn(0f, 1f)
        // Deep gullies see less sky than ribs and summits.
        val hollow = (heights[z * COLS + minOf(x + 7, COLS - 1)] + heights[z * COLS + max(x - 7, 0)]) * 0.5f - height
        val open = (1f - hollow * 0.045f).coerceIn(0.35f, 1.15f)
        out[0] = 6f + 215f * (0.30f + 0.45f * ny - 0.25f * nz) * (0.35f + 0.65f * high) * open
        val snow = ridge.snow * smooth((height - 66f + grain * 26f) / 60f) * smooth((ny - 0.16f) * 4f)
        val wx = LEFT + x * STEP
        for (l in lamps.indices) {
            var dx = lamps[l] - wx
            var dy = ridge.lampHeight - height
            var dz = ridge.lampDepth - z * SLICE
            val far = sqrt(dx * dx + dy * dy + dz * dz)
            dx /= far; dy /= far; dz /= far
            val facing = nx * dx + ny * dy + nz * dz
            if (facing <= 0f) { out[l + 1] = 0f; continue }
            // March toward the lamp; rock above the ray throws a shadow with a soft edge.
            var clear = 1f
            for (step in SHADOW_STEPS) {
                val sx = x + dx * step / STEP; val sz = z + dz * step / SLICE
                if (sx < 0f || sx >= COLS || sz < 0f || sz >= SLICES) break
                val over = heights[sz.toInt() * COLS + sx.toInt()] - (height + dy * step + 1.5f)
                clear = minOf(clear, 1f - over / (1.5f + step * 0.10f))
                if (clear <= 0f) break
            }
            if (clear <= 0f) { out[l + 1] = 0f; continue }
            val albedo = 0.42f + 0.20f * grain + 0.75f * snow
            out[l + 1] = 255f * facing * clear * albedo * exp(-far / ridge.reach) * open
        }
    }

    fun release() {
        for (i in ridges.indices) {
            // A hardware display list may still hold the bitmaps, so leave recycling to Android.
            bitmaps[i] = null
            reliefs[i] = null
            inks[i] = IntArray(0)
            lit[i] = IntArray(0)
        }
    }

    companion object {
        /** Where land meets water or plain, as a fraction of the height. */
        const val SHORE = 0.752f
        private const val LEFT = -140f
        private const val STEP = 2f
        private const val SLICE = 3.5f
        private const val COLS = 640
        private const val TOE = 24
        private const val SLICES = 88
        /** Rise per slice from looking slightly down on the land. */
        private const val TILT = 0.24f
        private const val LEVELS = 768
        private const val RIM = 6
        private val SHOULDER = IntArray(1200) { Light3.shoulder(it.toFloat()) }
        private val SHADOW_STEPS = floatArrayOf(5f, 11f, 20f, 34f, 55f, 85f)
    }
}
