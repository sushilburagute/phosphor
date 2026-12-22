package dev.sush.phosphor.render

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import dev.sush.phosphor.render.RenderKit.Companion.alpha
import dev.sush.phosphor.render.RenderKit.Companion.mix
import dev.sush.phosphor.render.RenderKit.Companion.smooth
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Thick sheets of film, fanned out from a burn behind the lower left corner. Light runs through
 * each sheet and escapes at its cut edge, where it splits into a spectrum; the faces stay dark.
 */
internal class LeakFilm(private val k: RenderKit) {
    private val face = SilkMesh(COLS, FACE)
    private val lip = SilkMesh(COLS, LIP)
    private val spill = SilkMesh(COLS, 8)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val solid = PorterDuffXfermode(PorterDuff.Mode.SRC)
    /** Film response from unexposed black through red and apricot to a bleached white. */
    private val film = IntArray(256)
    /** The cut edge from the outside in, ordered by wavelength. */
    private val spectrum = IntArray(LIP)
    private val hsv = FloatArray(3)
    private var paletteKey = 0L
    /** Edge of every sheet, then the back border of the last one: four control points each. */
    private val curves = FloatArray((SHEETS + 1) * 8)

    fun draw(canvas: Canvas, f: Frame) {
        preparePalette(f)
        val t = f.t * f.amount
        place(f, t)
        val exposure = 2f.pow(f.composition * 2.4f) * smooth(f.reveal)
        for (i in 0 until SHEETS) sheet(canvas, f, i, t, exposure)
        k.reset(paint)
    }

    private fun preparePalette(f: Frame) {
        val key = (f.c0.toLong() * 31 + f.c1) * 31 + f.c2
        if (key == paletteKey) return
        paletteKey = key
        val black = mix(f.c0, Color.BLACK, 0.80f)
        val stops = intArrayOf(black, mix(black, f.c1, 0.22f), mix(black, f.c1, 0.68f), f.c1,
            mix(f.c1, f.c2, 0.55f), f.c2, mix(f.c2, Color.WHITE, 0.82f))
        val at = floatArrayOf(0f, 0.16f, 0.40f, 0.60f, 0.74f, 0.87f, 1f)
        var s = 0
        for (i in film.indices) {
            val v = i / 255f
            while (s < at.size - 2 && v > at[s + 1]) s++
            film[i] = mix(stops[s], stops[s + 1], (v - at[s]) / (at[s + 1] - at[s]))
        }
        val violet = hue(f.c1, -92f)
        val blue = hue(f.c2, 182f)
        val bands = intArrayOf(violet, violet, blue, mix(blue, Color.WHITE, 0.55f), Color.WHITE,
            mix(f.c2, Color.WHITE, 0.45f), f.c2, mix(f.c1, f.c2, 0.45f), f.c1)
        for (i in 0 until LIP) spectrum[i] = bands[i.coerceAtMost(bands.size - 1)]
    }

    private fun hue(color: Int, turn: Float): Int {
        Color.colorToHSV(color, hsv)
        hsv[0] = (hsv[0] + turn + 720f) % 360f
        hsv[1] = hsv[1].coerceAtLeast(0.35f) * 0.92f
        hsv[2] = 1f
        return Color.HSVToColor(hsv)
    }

    /** All edges leave the burn together and bend upward like pages caught mid-turn. */
    private fun place(f: Frame, t: Float) {
        for (i in 0..SHEETS) {
            val q = i / (SHEETS - 1f)
            val at = i * 8
            val sway = 0.018f * sin(t * 0.31f + i * 0.8f) * f.amount + f.variation(610 + i) * 0.05f
            val bend = f.variation(601) * 0.12f + 0.02f * sin(t * 0.19f) * f.amount
            val endX = if (q < 0.5f) 0.40f + q * 1.55f else 1.175f
            val endY = if (q < 0.5f) 0.10f + 0.40f * q * q + 0.10f * q else 0.25f + (q - 0.5f) * 1.12f
            curves[at] = -0.16f; curves[at + 1] = 0.735f + 0.045f * q + sway * 0.3f
            curves[at + 2] = 0.16f + 0.16f * q; curves[at + 3] = 0.765f + 0.075f * q + sway * 0.6f
            curves[at + 4] = endX - 0.10f + 0.03f * q + bend; curves[at + 5] = endY + 0.34f - 0.20f * q + sway
            curves[at + 6] = endX + sway * 0.8f; curves[at + 7] = endY + sway
        }
        for (c in curves.indices) curves[c] *= if (c and 1 == 0) 1000f else f.h
    }

    private fun sheet(canvas: Canvas, f: Frame, index: Int, t: Float, exposure: Float) {
        val unit = sqrt(1000f * f.h) / 1472f
        val q = index / (SHEETS - 1f)
        val depth = 0.25f + 1.15f * q
        val shiftX = f.shiftX(depth); val shiftY = f.shiftY(depth)
        // The middle of the stack is in focus; the nearest and farthest sheets are not.
        val blur = smooth((abs(q - 0.42f) - 0.24f) / 0.36f)
        val thick = (9f + 20f * q) * unit
        val spread = thick * (1f + blur * 3.4f)
        val a = index * 8; val b = a + 8
        val s = face.surface; val e = lip.surface; val o = spill.surface
        val hotX = -40f + 60f * sin(t * 0.23f) * f.amount; val hotY = f.h * 0.79f
        for (i in 0 until COLS) {
            val u = i / (COLS - 1f)
            val x = bezier(a, u); val y = bezier(a + 1, u)
            val step = 0.012f
            var tx = bezier(a, u + step) - bezier(a, u - step); var ty = bezier(a + 1, u + step) - bezier(a + 1, u - step)
            val tn = 1f / sqrt(tx * tx + ty * ty).coerceAtLeast(1e-3f)
            tx *= tn; ty *= tn
            // Outward is up and to the left, toward the sheet behind.
            val ox = ty; val oy = -tx
            val dx = bezier(b, u) - ox * 70f * unit - x; val dy = bezier(b + 1, u) - oy * 70f * unit - y
            val length = sqrt(dx * dx + dy * dy)
            val fromHot = sqrt((x - hotX) * (x - hotX) + (y - hotY) * (y - hotY)) / (1000f * unit)
            // Light ebbs along the sheet; slow swells travel outward from the burn.
            val swell = 1f + 0.30f * sin(fromHot * 5.2f - t * 0.55f + index * 1.4f) * f.amount
            val guided = exposure * swell * (1.9f * exp(-fromHot * 2.1f) + 0.16f)

            for (j in 0 until FACE) {
                val v = j / (FACE - 1f)
                val w = v * v
                val d = length * w / unit
                val px = x + dx * w; val py = y + dy * w
                val r = sqrt((px - hotX) * (px - hotX) + (py - hotY) * (py - hotY)) / (1000f * unit)
                // Edge light leaking back in, one internal reflection, and the burn seen through the film.
                val near = exp(-d / (26f + 34f * blur)) * 0.62f + exp(-d / 150f) * 0.30f
                val mirror = d - (58f + 70f * q)
                val echo = 0.16f * exp(-mirror * mirror / (90f + 1500f * blur))
                val glow = 0.95f * exp(-r * r * 26f) + 0.15f * exp(-r * 3.4f)
                val curl = 0.65f + 0.35f * sin(u * 4.2f + d * 0.006f + index * 1.1f + t * 0.2f)
                val light = guided * (near + echo) + exposure * glow * curl
                val at = j * COLS + i
                s.screen[at * 2] = px + shiftX; s.screen[at * 2 + 1] = py + shiftY
                s.colors[at] = film[(255f * (1f - exp(-light * 1.25f))).toInt().coerceIn(0, 255)]
            }

            // The cut edge shows the thickness of the sheet, outermost row first.
            val bright = guided * (1f - 0.62f * blur)
            for (j in 0 until LIP) {
                val v = j / (LIP - 1f)
                val at = j * COLS + i
                val reach = spread * (1f - v)
                e.screen[at * 2] = x + ox * reach + shiftX; e.screen[at * 2 + 1] = y + oy * reach + shiftY
                val c = spectrum[j]
                val gain = bright * (0.55f + 1.5f * exp(-(v - 0.52f) * (v - 0.52f) * 26f))
                val cover = if (j == 0) 0f else if (blur < 0.05f) 1f else 1f - blur + blur * smooth(v * 1.4f)
                e.colors[at] = if (j == LIP - 1) s.colors[i]
                    else Color.argb((255f * cover).toInt(), lit(Color.red(c), gain), lit(Color.green(c), gain), lit(Color.blue(c), gain))
            }
            for (j in 0 until o.rows) {
                val v = j / (o.rows - 1f)
                val at = j * COLS + i
                val reach = spread * 0.5f + (90f + 120f * q) * unit * v
                o.screen[at * 2] = x + ox * reach + shiftX; o.screen[at * 2 + 1] = y + oy * reach + shiftY
                o.colors[at] = alpha(Color.BLACK, (170f * (1f - v) * (1f - v)).toInt())
            }
        }
        paint.shader = null
        paint.color = Color.WHITE
        if (index > 0) spill.draw(canvas, paint)
        // Light thrown onto the sheet behind.
        for (i in 0 until COLS) {
            val c = e.colors[(LIP - 3) * COLS + i]
            for (j in 0 until o.rows) {
                val v = j / (o.rows - 1f)
                o.colors[j * COLS + i] = alpha(c, (74f * (1f - v).pow(3)).toInt())
            }
        }
        k.additive(paint, true)
        spill.draw(canvas, paint)
        k.normal(paint)
        paint.xfermode = solid
        face.draw(canvas, paint)
        paint.xfermode = null
        lip.draw(canvas, paint)
    }

    private fun lit(channel: Int, gain: Float) = Light3.shoulder(channel * gain + 60f * (gain - 1f).coerceAtLeast(0f))

    private fun bezier(at: Int, u: Float): Float {
        val w = 1f - u
        return w * w * w * curves[at] + 3f * w * w * u * curves[at + 2] + 3f * w * u * u * curves[at + 4] + u * u * u * curves[at + 6]
    }

    fun release() { paletteKey = 0L }

    private companion object {
        const val SHEETS = 6
        const val COLS = 56
        const val FACE = 26
        const val LIP = 10
    }
}
