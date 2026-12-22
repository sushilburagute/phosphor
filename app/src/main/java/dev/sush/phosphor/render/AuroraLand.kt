package dev.sush.phosphor.render

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import dev.sush.phosphor.render.RenderKit.Companion.fraction
import dev.sush.phosphor.render.RenderKit.Companion.mix
import dev.sush.phosphor.render.RenderKit.Companion.smooth
import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.tan

/**
 * The fjord under the aurora. Air, rock and water all take their light from the sky map that
 * [AuroraCurtains] fills, so a brightening fold is seen again on the snow and in the water.
 */
internal class AuroraLand(private val k: RenderKit, private val curtains: AuroraCurtains) {
    private val stars = AuroraStars(k)
    private val terrain = AuroraTerrain(floatArrayOf(60f, 500f, 940f), arrayOf(
        AuroraTerrain.Ridge(intArrayOf(211, 254, 340, 217, 276, 166, 110, 144, 106, 183, 278, 215, 292, 231),
            0.28f, 0f, 460f, -110f, 1000f, 1f, 83),
        AuroraTerrain.Ridge(intArrayOf(174, 205, 176, 104, 87, 68, 44, 71, 105, 158, 203, 188, 132, 108),
            0.715f, 0f, 430f, -80f, 800f, 0.7f, 200, 0.7f),
        AuroraTerrain.Ridge(intArrayOf(98, 71, 52, 33, 19, 12, 8, 13, 22, 41, 54, 98, 122, 92),
            1.15f, 0f, 400f, -40f, 700f, 0.25f, 317, 0.36f),
    ))
    private val air = ReliefBuffer()
    private val water = ReliefBuffer()
    private val plain = Paint(Paint.FILTER_BITMAP_FLAG)
    private val softLow = FloatArray(AuroraCurtains.SKY_COLS * AuroraCurtains.SKY_ROWS)
    private val softHigh = FloatArray(AuroraCurtains.SKY_COLS * AuroraCurtains.SKY_ROWS)

    fun draw(canvas: Canvas, f: Frame) {
        curtains.prepare(f, canvas.supportsVertices())
        sky(canvas, f)
        stars.draw(canvas, f, AuroraTerrain.SHORE)
        curtains.draw(canvas)
        relight(f)
        terrain.expose()
        for (layer in 0 until terrain.count) terrain.draw(canvas, layer)
        fjord(canvas, f)
    }

    /** Night air: a faint glow on the horizon and light scattered around the curtains. */
    private fun sky(canvas: Canvas, f: Frame) {
        curtains.soften(curtains.low, softLow, 5)
        curtains.soften(curtains.high, softHigh, 5)
        curtains.soften(softLow, softLow, 4)
        curtains.soften(softHigh, softHigh, 4)
        val cols = AuroraCurtains.SKY_COLS; val rows = AuroraCurtains.SKY_ROWS
        air.ensure(cols, rows)
        val top = mix(f.c0, Color.BLACK, 0.78f)
        val glow = mix(f.c0, f.c2, 0.20f)
        for (row in 0 until rows) {
            val v = (row + 0.5f) / rows
            val low = exp((v - 1f) * 5.5f)
            val r = Color.red(top) + (Color.red(glow) - Color.red(top)) * low
            val g = Color.green(top) + (Color.green(glow) - Color.green(top)) * low
            val b = Color.blue(top) + (Color.blue(glow) - Color.blue(top)) * low
            for (col in 0 until cols) {
                val at = row * cols + col
                val a = softLow[at] * 0.42f; val c = softHigh[at] * 0.42f
                val dither = fraction(at * 7 + 3) - 0.5f
                air.pixels[at] = rgb(r + Color.red(f.c1) * a + Color.red(f.c2) * c + dither,
                    g + Color.green(f.c1) * a + Color.green(f.c2) * c + dither,
                    b + Color.blue(f.c1) * a + Color.blue(f.c2) * c + dither)
            }
        }
        air.commit()
        air.draw(canvas, 0f, 0f, 1000f, f.h * AuroraTerrain.SHORE + 60f, plain)
    }

    /** Sum the sky map around each lamp position and pass it on to the rock. */
    private fun relight(f: Frame) {
        terrain.place(f, mix(f.c0, f.c2, 0.32f), f.c2, AIR)
        val cols = AuroraCurtains.SKY_COLS
        for (lamp in 0 until 3) {
            var sum = 0f; var weight = 0f
            for (col in 0 until cols) {
                val x = (col + 0.5f) / cols
                val w = max(0f, 1f - abs(x - (0.06f + 0.44f * lamp)) / 0.44f)
                if (w == 0f) continue
                weight += w
                var row = 0
                while (row < AuroraCurtains.SKY_ROWS) {
                    sum += w * (softLow[row * cols + col] + softHigh[row * cols + col])
                    row += 4
                }
            }
            val strength = sum / weight * 4f / AuroraCurtains.SKY_ROWS
            terrain.light(lamp, (strength * strength * 42f).let { it / (1f + 0.55f * it) } * f.reveal, mix(mix(f.c1, f.c2, 0.15f), Color.WHITE, 0.30f))
        }
    }

    /**
     * Water as a mirror on a real plane. Every pixel looks down at the surface, waves tilt it,
     * and the reflected ray lands on lit rock or on the sky map. Grazing water far away
     * reflects almost everything; near water shows its dark depth.
     */
    private fun fjord(canvas: Canvas, f: Frame) {
        val shore = f.h * AuroraTerrain.SHORE + f.shiftY(1.15f)
        val bottom = f.h + 8f
        val rows = ((bottom - shore) / 4.4f).toInt().coerceIn(24, 130)
        val cols = 160
        water.ensure(cols, rows)
        val deep = mix(f.c0, Color.BLACK, 0.82f)
        val cellW = 1000f / cols
        val skyH = f.h * AuroraTerrain.SHORE
        val t = f.sky * 2.2f
        for (row in 0 until rows) {
            val y = shore + (bottom - shore) * (row + 0.5f) / rows
            val down = atan((y - shore + tan(AuroraCurtains.LOOK_UP) * curtains.focal) / curtains.focal) - AuroraCurtains.LOOK_UP
            val far = 1f / tan(down.coerceAtLeast(0.004f))
            val fresnel = 0.20f + 0.75f * (1f - sin(down)).let { it * it * it * it }
            // Waves keep about the same size on screen, so step through distance on a log scale.
            // Close to the shore even those are finer than a row and average out.
            val reach = ln(far)
            val calm = smooth(down * 16f)
            val chop = smooth((down - 0.05f) * 7f)
            val mirror = down * 1.35f
            for (col in 0 until cols) {
                val x = (col + 0.5f) * cellW
                val wx = (x - 500f) * 0.001f
                val a = sin(reach * 23f + wx * 9f + t) + 0.7f * sin(reach * 39f - wx * 17f + t * 1.4f + 1f)
                val b = sin(reach * 61f + wx * 31f - t * 1.9f + a) + sin(reach * 47f - wx * 52f + t * 1.1f)
                val slope = (a * 0.014f * calm + b * 0.007f * chop) * (0.4f + 2f * down)
                val up = (mirror + slope).coerceAtLeast(0.002f)
                val my = skyH + (tan(AuroraCurtains.LOOK_UP - up) - tan(AuroraCurtains.LOOK_UP)) * curtains.focal
                val mx = x + a * 5f * calm + b * 4f * chop
                val rock = terrain.probe(mx, my)
                val r: Float; val g: Float; val u: Float
                if (rock != 0) {
                    r = Color.red(rock).toFloat(); g = Color.green(rock).toFloat(); u = Color.blue(rock).toFloat()
                } else {
                    val lo = sample(curtains.low, mx, my / skyH) * 1.7f + sample(softLow, mx, my / skyH) * 0.6f
                    val hi = sample(curtains.high, mx, my / skyH) * 1.7f + sample(softHigh, mx, my / skyH) * 0.6f
                    val base = mix(f.c0, Color.BLACK, 0.4f)
                    r = Color.red(base) + Color.red(f.c1) * lo + Color.red(f.c2) * hi
                    g = Color.green(base) + Color.green(f.c1) * lo + Color.green(f.c2) * hi
                    u = Color.blue(base) + Color.blue(f.c1) * lo + Color.blue(f.c2) * hi
                }
                val m = fresnel * (1f + slope * 9f)
                val dither = fraction(row * 173 + col * 11) - 0.5f
                water.pixels[row * cols + col] = rgb(Color.red(deep) * (1f - fresnel) + r * m + dither,
                    Color.green(deep) * (1f - fresnel) + g * m + dither, Color.blue(deep) * (1f - fresnel) + u * m + dither)
            }
        }
        water.commit()
        water.draw(canvas, 0f, shore, 1000f, bottom, plain)
        // Mist lying on the far water separates it from the shore.
        val mist = 90f * minOf(1f, f.h / 1450f)
        k.glow(canvas, k.glowA, 520f + 60f * sin(f.sky * 0.4f), shore, 820f, mist * 0.55f, (34f * f.reveal).toInt(), RenderKit.Mode.ADD)
        k.glow(canvas, k.glowB, 250f - 50f * sin(f.sky * 0.3f), shore - mist * 0.25f, 560f, mist * 0.8f, (46f * f.reveal).toInt(), RenderKit.Mode.ADD)
    }

    private fun sample(map: FloatArray, x: Float, v: Float): Float {
        val cols = AuroraCurtains.SKY_COLS; val rows = AuroraCurtains.SKY_ROWS
        val fx = (x / 1000f * cols - 0.5f).coerceIn(0f, cols - 1.001f)
        val fy = (v * rows - 0.5f).coerceIn(0f, rows - 1.001f)
        val c = fx.toInt(); val r = fy.toInt()
        val u = fx - c; val w = fy - r
        val at = r * cols + c
        return (map[at] * (1f - u) + map[at + 1] * u) * (1f - w) + (map[at + cols] * (1f - u) + map[at + cols + 1] * u) * w
    }

    private fun rgb(r: Float, g: Float, b: Float) =
        -0x1000000 or (Light3.shoulder(r) shl 16) or (Light3.shoulder(g) shl 8) or Light3.shoulder(b)

    fun release() {
        terrain.release()
        air.release()
        water.release()
    }

    private companion object {
        val AIR = floatArrayOf(0.42f, 0.20f, 0.05f)
    }
}
