package dev.sush.phosphor.render

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import dev.sush.phosphor.render.RenderKit.Companion.alpha
import dev.sush.phosphor.render.RenderKit.Companion.fraction
import dev.sush.phosphor.render.RenderKit.Companion.mix
import dev.sush.phosphor.render.RenderKit.Companion.smooth
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Terraced land in five planes and the plain in front of it. The plain is a perspective floor:
 * every point looks back toward the sun, and the crests it meets on the way decide its shade,
 * so shadows stretch toward the viewer and shorten as the sun climbs.
 */
internal class SolsticeLand(private val k: RenderKit) {
    private val terrain = AuroraTerrain(floatArrayOf(400f, 610f, 820f), arrayOf(
        // Two walls on the horizon, then buttes that stand on the plain, each one nearer.
        AuroraTerrain.Ridge(intArrayOf(170, 215, 262, 268, 232, 240, 180, 116, 84, 96, 150, 196, 226, 205),
            0.28f, 34f, 200f, -130f, 640f, 0f, 102, 2.3f),
        AuroraTerrain.Ridge(intArrayOf(150, 178, 150, 112, 118, 140, 104, 60, 44, 56, 92, 150, 168, 140),
            0.44f, 27f, 230f, 30f, 560f, 0f, 219, 1.5f),
        AuroraTerrain.Ridge(intArrayOf(150, 176, 168, 120, 60, 0, 0, 0, 0, 0, 0, 60, 130, 150),
            0.66f, 36f, 260f, 110f, 560f, 0f, 336, 1.9f, 22f),
        AuroraTerrain.Ridge(intArrayOf(0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 96, 204, 226),
            0.92f, 46f, 300f, 170f, 620f, 0f, 453, 1.7f, 56f),
        AuroraTerrain.Ridge(intArrayOf(236, 268, 214, 104, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0),
            1.2f, 58f, 360f, 230f, 760f, 0f, 570, 1.5f, 122f),
    ))
    private val floor = ReliefBuffer()
    private val noise = SpaceNoise(77)
    private val plain = Paint(Paint.FILTER_BITMAP_FLAG)
    private val pen = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val cornerX = FloatArray(CORNERS)
    private val cornerY = FloatArray(CORNERS)
    private val crests = Array(5) { FloatArray(CREST) }
    private val distance = FloatArray(5)

    /** The horizon behind the plain, in artwork units. */
    var shore = 0f; private set
    private var scale = 1f
    private var glow = 0
    private var reveal = 1f

    fun place(f: Frame, sunX: Float, glow: Int, warmth: Float, reveal: Float) {
        shore = f.h * AuroraTerrain.SHORE + f.shiftY(0.28f)
        scale = minOf(1f, f.h / 1450f)
        this.glow = glow
        this.reveal = reveal
        terrain.place(f, mix(f.c0, mix(f.c1, f.c2, 0.25f), 0.46f), f.c1, AIR)
        // Rounded so that a slowly drifting sun does not remix the rock on every frame.
        val step = (warmth * 16f).roundToInt() / 16f
        terrain.aim(sunX, 1.1f * reveal, mix(mix(f.c1, f.c2, 0.45f + 0.5f * step), Color.WHITE, 0.10f))
        terrain.expose()
        for (layer in crests.indices) {
            val foot = shore + FOOT[layer] * scale
            for (i in 0 until CREST) crests[layer][i] = foot - terrain.crest(layer, i * 1000f / (CREST - 1))
            distance[layer] = if (layer < 2) 60f else DROP / FOOT[layer]
        }
    }

    /** Top of the two horizon walls at [x]. */
    fun skyline(x: Float) = shore - max(crest(0, x), crest(1, x))

    private fun crest(layer: Int, x: Float): Float {
        val at = (x / 1000f * (CREST - 1)).coerceIn(0f, CREST - 1.001f)
        val i = at.toInt()
        return crests[layer][i] + (crests[layer][i + 1] - crests[layer][i]) * (at - i)
    }

    fun far(canvas: Canvas, f: Frame, sunX: Float, sunY: Float, reveal: Float) {
        terrain.draw(canvas, 0)
        // Bright haze pours through the saddle and eats the ridge line below the sun.
        k.glow(canvas, k.glowB, sunX, shore - 96f * scale, 340f, 84f * scale, (54f * reveal).toInt(), RenderKit.Mode.ADD)
        mist(canvas, f, 0)
        terrain.draw(canvas, 1)
        k.glow(canvas, k.glowB, sunX, shore - 34f * scale, 400f, 52f * scale, (30f * reveal).toInt(), RenderKit.Mode.ADD)
        mist(canvas, f, 1)
        floor(canvas, f, sunX, sunY)
        rocks(canvas, f, sunX, sunY)
        terrain.draw(canvas, 2)
    }

    fun near(canvas: Canvas, f: Frame) {
        mist(canvas, f, 2)
        terrain.draw(canvas, 3)
        terrain.draw(canvas, 4)
    }

    private fun mist(canvas: Canvas, f: Frame, layer: Int) {
        val x = 500f + sin(f.t * .21f + layer * 2.1f) * 330f * f.amount + f.shiftX(0.3f + 0.2f * layer)
        val shader = if (layer == 1) k.glowB else k.glowA
        k.glow(canvas, shader, x, shore - (46f - 30f * layer) * scale, 620f, 54f * scale, ((44f - 8f * layer) * reveal).toInt(), RenderKit.Mode.ADD)
    }

    /** Sunlight reaching the floor at screen x and distance [z], 0..1. */
    private fun sunlight(x: Float, z: Float, sunX: Float, elevation: Float): Float {
        var lit = 1f
        val wx = (x - sunX) * z
        for (layer in 1 until 5) {
            val far = distance[layer]
            if (z >= far - 0.05f) continue
            // Follow the ground toward the sun until it meets this plane.
            val at = sunX + wx / far
            if (at < -160f || at > 1160f) continue
            val height = crest(layer, at)
            if (height < 26f * scale && layer >= 2) continue
            val clearance = elevation * (1f - z / far) - height
            lit = minOf(lit, smooth(clearance / (16f + 26f * (1f - z / far)) + 0.5f))
        }
        return lit
    }

    /** Low swells and cracked beds under raking light. */
    private fun floor(canvas: Canvas, f: Frame, sunX: Float, sunY: Float) {
        val top = shore + 2f; val bottom = f.h + 6f
        val cols = 150
        val rows = ((bottom - top) / 4.6f).toInt().coerceIn(22, 118)
        floor.ensure(cols, rows)
        val elevation = shore - sunY
        val dark = mix(f.c0, Color.BLACK, 0.72f)
        val soil = mix(f.c0, f.c1, 0.20f)
        val hot = mix(glow, Color.WHITE, 0.12f)
        val drop = DROP * scale
        val sideways = f.shiftX(1.2f) * 0.012f
        for (row in 0 until rows) {
            val y = top + (row + 0.5f) * (bottom - top) / rows
            val z = drop / (y - top)
            val air = smooth((z - 3f) / 22f)
            // Detail finer than a row averages out into the distance.
            val detail = 1f / (1f + z * 0.16f)
            val near = (y - top) / (bottom - top)
            for (col in 0 until cols) {
                val x = (col + 0.5f) * 1000f / cols
                val wx = (x - 500f) * 0.0021f * z + sideways
                val h0 = ground(wx, z)
                val away = ground(wx, z + 0.05f) - h0
                val side = ground(wx + 0.05f, z) - h0
                // The sun is ahead and low: slopes that fall away from us toward it are lit.
                val toward = (sunX - x) * 0.0016f
                val rake = (0.26f - away * 15f * detail + side * 14f * toward * detail).coerceIn(0f, 1.5f)
                val lit = sunlight(x, z, sunX, elevation)
                val aisle = (x - sunX) / (150f + 330f * near)
                val path = 1f / (1f + aisle * aisle)
                val v = lit * rake * (0.30f + 0.70f * path) * (1.25f - 1.0f * near) * reveal
                val haze = air * (0.08f + 0.50f * path) * (0.35f + 0.65f * lit) * reveal
                val body = 0.45f + 0.5f * h0
                val dither = fraction(row * 157 + col * 11) - 0.5f
                floor.pixels[row * cols + col] = -0x1000000 or
                    (tone(dark, soil, hot, 16, body, v, haze, dither) shl 16) or
                    (tone(dark, soil, hot, 8, body, v, haze, dither) shl 8) or
                    tone(dark, soil, hot, 0, body, v, haze, dither)
            }
        }
        floor.commit()
        floor.draw(canvas, 0f, top, 1000f, bottom, plain)
    }

    private fun tone(dark: Int, soil: Int, hot: Int, shift: Int, body: Float, v: Float, haze: Float, dither: Float): Int {
        val d = dark ushr shift and 255; val s = soil ushr shift and 255; val c = hot ushr shift and 255
        return Light3.shoulder(d + (s - d) * body * 0.6f + c * (v + haze * 0.55f) + dither)
    }

    private fun ground(x: Float, z: Float): Float {
        val swell = noise.sample(x * 1.1f + 11f, z * 1.5f)
        val beds = noise.sample(x * 2.6f + swell, z * 5.2f + 30f)
        // Beds break along edges, so the floor steps instead of rolling. Wind ripples lie across.
        return swell * 0.42f + smooth((beds - 0.40f) / 0.20f) * 0.13f + noise.sample(x * 5f + swell * 3f, z * 17f) * 0.050f
    }

    /** Loose blocks with a lit rim and a shadow that points away from the sun. */
    private fun rocks(canvas: Canvas, f: Frame, sunX: Float, sunY: Float) {
        val elevation = (shore - sunY).coerceAtLeast(30f * scale)
        val drop = DROP * scale
        k.normal(pen)
        for (i in 0 until ROCKS) {
            val u = (i + 0.6f * fraction(i * 9 + 2)) / ROCKS
            val y = shore + (24f + 300f * u * u) * scale
            val z = drop / (y - shore)
            val x = fraction(i * 9 + 1) * 1080f - 40f + f.shiftX(0.5f + 0.7f * u)
            val tall = (3f + 30f * u) * (0.35f + 1.1f * fraction(i * 9 + 3).let { it * it }) * scale
            val wide = tall * (1.1f + 0.9f * fraction(i * 9 + 4))
            val lit = sunlight(x, z, sunX, elevation) * reveal
            if (lit > 0.05f) {
                // The shadow narrows to a point where the block no longer hides the sun.
                val reach = 1f + (tall * 3.2f / elevation).coerceIn(0.12f, 0.9f)
                pen.color = alpha(mix(f.c0, Color.BLACK, 0.7f), (70f * lit).toInt())
                for (part in 1..3) {
                    val run = 1f + (reach - 1f) * (0.4f + 0.2f * part)
                    val half = wide * (0.62f - 0.05f * part)
                    path.rewind()
                    path.moveTo(x - half, y + tall * 0.04f)
                    path.quadTo(x, y + tall * 0.16f, x + half, y + tall * 0.04f)
                    path.lineTo(sunX + (x - sunX) * run, shore + (y - shore) * run)
                    path.close()
                    canvas.drawPath(path, pen)
                }
            }
            // A jagged crown: the same few corners make the block, its lit flank and its rim.
            for (p in 0 until CORNERS) {
                val a = p / (CORNERS - 1f)
                val arch = sqrt(sin(a * 3.1416f).coerceAtLeast(0f))
                cornerX[p] = x + (a - 0.5f + 0.13f * (fraction(i * 31 + p) - 0.5f)) * wide * 1.15f
                cornerY[p] = y + tall * 0.05f - tall * arch * (0.68f + 0.42f * fraction(i * 37 + p * 3))
            }
            path.rewind()
            path.moveTo(cornerX[0], cornerY[0])
            for (p in 1 until CORNERS) path.lineTo(cornerX[p], cornerY[p])
            path.close()
            pen.color = mix(mix(f.c0, Color.BLACK, 0.55f), f.c1, 0.13f * (1f - u))
            canvas.drawPath(path, pen)
            if (lit > 0.05f) {
                val right = sunX > x
                val first = if (right) CORNERS / 2 else 1
                val last = if (right) CORNERS - 2 else CORNERS / 2
                pen.style = Paint.Style.STROKE
                pen.strokeWidth = 0.9f + tall * 0.05f
                pen.color = alpha(mix(glow, Color.WHITE, 0.30f), (200f * lit).toInt())
                path.rewind()
                path.moveTo(cornerX[first], cornerY[first])
                for (p in first + 1..last) path.lineTo(cornerX[p], cornerY[p])
                canvas.drawPath(path, pen)
                pen.style = Paint.Style.FILL
            }
        }
        k.reset(pen)
    }

    fun release() {
        terrain.release()
        floor.release()
    }

    private companion object {
        const val CREST = 129
        const val ROCKS = 34
        const val CORNERS = 8
        /** Screen distance below the horizon of a floor point one unit away. */
        const val DROP = 520f
        val AIR = floatArrayOf(0.46f, 0.30f, 0.16f, 0.07f, 0.02f)
        val FOOT = floatArrayOf(0f, 0f, 22f, 56f, 122f)
    }
}
