package dev.sush.phosphor.render

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import dev.sush.phosphor.render.RenderKit.Companion.alpha
import dev.sush.phosphor.render.RenderKit.Companion.fraction
import dev.sush.phosphor.render.RenderKit.Companion.mix
import dev.sush.phosphor.render.RenderKit.Companion.smooth
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/**
 * A landscape of recorded traces, like a spectrogram seen from low over its front edge. The
 * live trace is written at the front; every earlier one recedes toward the horizon. Each trace is
 * a solid ridge that hides what is behind it, and characters run along its crest and down its face.
 */
internal class AsciiAfterimage(private val k: RenderKit, private val glyphs: AsciiGlyphs) {
    /** Two mesh rows per ridge, crest then foot, farthest ridge first. */
    private val ridges = Surface3(COLS, LINES * 2)
    private val fill = Paint()
    private val crest = FloatArray(LINES * COLS)
    private val rise = FloatArray(LINES * COLS)
    private val foot = FloatArray(LINES)
    private val size = FloatArray(LINES)
    private val shift = FloatArray(LINES)
    private val horizon = FloatArray(COLS)

    fun draw(canvas: Canvas, f: Frame) {
        val h = f.h
        val t = f.t * 0.5f
        val reveal = smooth(f.reveal)
        val phase = t * RATE - floor(t * RATE)
        val id = floor(t * RATE).toInt()
        val skyline = h * 0.335f + f.shiftY(0.15f)
        val front = h * 0.775f + f.shiftY(1.2f)
        val sweep = (t * 230f + 590f) % 1300f - 150f

        k.glow(canvas, k.glowB, 500f + f.shiftX(0.2f), skyline + h * 0.03f, 900f, h * 0.13f, (104 * reveal).toInt(), RenderKit.Mode.SCREEN)
        measure(f, t, phase, skyline, front)
        shade(f, phase, sweep, reveal)
        ridges.draw(canvas, fill)

        k.additive(glyphs.paint, true)
        characters(canvas, f, phase, id, sweep, reveal)
        glyphs.flush(canvas)
        k.reset(glyphs.paint)
        head(canvas, f, phase, sweep, reveal)
    }

    private fun screenX(col: Int) = -30f + 1060f * col / (COLS - 1)

    /** Project every ridge. The newest evolves live; once it recedes it keeps its recorded shape. */
    private fun measure(f: Frame, t: Float, phase: Float, skyline: Float, front: Float) {
        val music = f.music
        val blend = music?.blend ?: 0f
        val tall = min(f.h * 0.15f, 300f) * 2f.pow(1.9f * f.composition)
        for (line in 0 until LINES) {
            val m = line + phase
            val s = 1f / (1f + m * STEP)
            // The live trace rises into place as the previous one leaves the front edge.
            val grow = if (line == 0) 0.04f + 0.96f * smooth(m * 2.2f) else 1f
            size[line] = s
            foot[line] = skyline + (front - skyline) * s
            shift[line] = f.shiftX(0.3f + 1.5f * s)
            val tau = t - max(0f, m - 1f) / RATE
            for (col in 0 until COLS) {
                val x = (screenX(col) - 500f - shift[line]) / s
                var level = if (blend < 1f) ambient(x, tau, f) * (1f - blend) else 0f
                if (blend > 0f) {
                    // Mirror the spectrum outside the front row's width so the far ridges stay full.
                    val u = abs(x / 1000f + 0.5f) % 2f
                    level += checkNotNull(music).level(line, if (u > 1f) 2f - u else u) * blend
                }
                val at = line * COLS + col
                rise[at] = level
                crest[at] = foot[line] - (level * tall * grow + 5f) * s
            }
        }
    }

    /** Pulses drift slowly along the trace and swell at their own pace. */
    private fun ambient(x: Float, tau: Float, f: Frame): Float {
        val at = x / PULSE
        val near = floor(at).toInt()
        var sum = 0f
        for (i in near - 1..near + 2) {
            val key = (i and 31) + f.seed
            val center = (i + 0.36f * sin(tau * (0.21f + 0.2f * fraction(key * 3 + 1)) + i * 2.1f)) * PULSE
            val width = 42f + 58f * fraction(key * 13 + 5)
            val height = 0.24f + 0.76f * (0.5f + 0.5f * sin(tau * (0.34f + 0.3f * fraction(key * 5 + 2)) + key * 1.7f))
            val d = (x - center) / width
            if (abs(d) < 3f) sum += height * exp(-d * d)
        }
        val ripple = 0.03f * sin(x * 0.043f + tau * 1.1f) + 0.025f * sin(x * 0.081f - tau * 0.7f)
        // Swells wider than a pulse gather them into ranges with quiet ground between.
        val range = 0.62f + 0.38f * sin(x * 0.0031f + tau * 0.23f + 1.1f) + 0.28f * sin(x * 0.0073f - tau * 0.17f)
        return (sum * 0.95f * range.coerceAtLeast(0.12f) + 0.06f + ripple).coerceAtLeast(0f) * (0.6f + 0.4f * f.amount)
    }

    private fun shade(f: Frame, phase: Float, sweep: Float, reveal: Float) {
        for (line in 0 until LINES) {
            val row = (LINES - 1 - line) * 2
            val age = (line + phase) / LINES
            val haze = age * age * 0.5f
            val ink = mix(f.c1, f.c2, age * 1.15f)
            val mist = mix(f.c0, f.c2, 0.24f)
            val base = mix(mix(f.c0, Color.BLACK, 0.35f), mist, haze)
            for (col in 0 until COLS) {
                val at = line * COLS + col
                val hot = if (line == 0) heat(screenX(col), sweep) else 0f
                val glow = ((0.07f + 0.46f * rise[at].coerceAtMost(1.1f)) * (1f - 0.5f * age) + 0.25f * hot) * reveal *
                    (if (line == 0) smooth(phase * 3f) else 1f)
                val top = row * COLS + col
                ridges.screen[top * 2] = screenX(col); ridges.screen[top * 2 + 1] = crest[at]
                ridges.screen[(top + COLS) * 2] = screenX(col); ridges.screen[(top + COLS) * 2 + 1] = foot[line] + 3f
                ridges.colors[top] = mix(base, ink, glow)
                ridges.colors[top + COLS] = base
            }
        }
    }

    /** The scanning head leaves a cooling stretch behind it. */
    private fun heat(x: Float, sweep: Float): Float {
        val behind = ((sweep - x) % 1300f + 1300f) % 1300f
        return exp(-behind / 230f)
    }

    private fun characters(canvas: Canvas, f: Frame, phase: Float, id: Int, sweep: Float, reveal: Float) {
        horizon.fill(f.h * 2f)
        for (line in 0 until LINES) {
            val s = size[line]
            val age = (line + phase) / LINES
            // A new trace fades in at the front, old ones dissolve before they reach the horizon.
            val life = (if (line == 0) smooth(phase * 3f) else 1f) * smooth((1f - age) * 3f) *
                smooth(reveal * 1.6f - age * 0.6f)
            val ink = mix(f.c1, f.c2, age * 1.15f)
            val w = CELL_W * s; val high = CELL_H * s
            val half = ceil(530f / w).toInt()
            for (i in -half..half) {
                val x = 500f + shift[line] + i * w
                val p = (x + 30f) * (COLS - 1) / 1060f
                if (p < 1f || p >= COLS - 2f) continue
                val col = p.toInt()
                val u = p - col
                val at = line * COLS + col
                val y = crest[at] + (crest[at + 1] - crest[at]) * u
                val hidden = horizon[col] + (horizon[col + 1] - horizon[col]) * u
                if (y > hidden - high * 0.15f) continue
                val level = rise[at] + (rise[at + 1] - rise[at]) * u
                val slope = (crest[at + 2] - crest[at - 1]) / (3f * 1060f / (COLS - 1))
                val hot = if (line == 0) heat(x, sweep) else 0f
                val grain = fraction((i + 400) * 131 + (id - line) * 977)
                val lum = ((0.5f + 0.75f * level + 0.5f * hot) * life * (1f - 0.35f * age)).coerceAtMost(1f)
                if (lum < 0.05f) continue
                val index = when {
                    slope < -0.55f -> AsciiGlyphs.SLASH
                    slope > 0.55f -> AsciiGlyphs.BACKSLASH
                    level < 0.12f -> AsciiGlyphs.UNDERSCORE
                    else -> (2.5f + level * 6f + grain).toInt().coerceAtMost(AsciiGlyphs.RAMP - 1)
                }
                val color = mix(ink, Color.WHITE, (level - 0.3f) * 0.8f + hot * 0.7f)
                glyphs.add(canvas, index, x, y - high * 0.1f, w * 1.15f, high * 1.15f, alpha(color, (255f * lum).toInt()))
                // Characters thin out down the face of the ridge, as far as nearer ridges leave it open.
                val floor = min(foot[line], hidden) - high * 0.5f
                var step = 1
                while (step <= DEEP && s > 0.3f) {
                    val fy = y + step * high * 0.92f
                    if (fy > floor) break
                    val left = (1f - step / (DEEP + 1f)) * (0.14f + 0.66f * level + 0.4f * hot) * life * (0.55f + 0.45f * fraction((i + 400) * 37 + step * 311 + (id - line) * 59))
                    if (left > 0.05f) glyphs.add(canvas, (left * 11f).toInt().coerceIn(0, AsciiGlyphs.RAMP - 1), x, fy, w, high,
                        alpha(mix(ink, color, 0.4f), (235f * left).toInt()))
                    step++
                }
                // The front trace reflects in the dark floor before it.
                if (line == 0) for (r in 1..3) {
                    val drop = foot[0] + (r - 0.3f) * high * 0.9f
                    val dim = lum * (0.36f - 0.09f * r)
                    glyphs.add(canvas, index, x, drop, w, high * 0.8f, alpha(ink, (255f * dim).toInt()))
                }
            }
            for (col in 0 until COLS) horizon[col] = min(horizon[col], crest[line * COLS + col])
        }
    }

    /** The bright point that writes the live trace, stepping down as a new trace takes over. */
    private fun head(canvas: Canvas, f: Frame, phase: Float, sweep: Float, reveal: Float) {
        k.glow(canvas, k.glowA, sweep - 90f, foot[0], 620f, 70f, (70 * reveal).toInt(), RenderKit.Mode.SCREEN)
        val p = (sweep + 30f) * (COLS - 1) / 1060f
        if (p < 0f || p >= COLS - 1f) return
        val col = p.toInt()
        val live = crest[col] + (crest[col + 1] - crest[col]) * (p - col)
        val last = crest[COLS + col] + (crest[COLS + col + 1] - crest[COLS + col]) * (p - col)
        val y = last + (live - last) * smooth(phase * 3f)
        k.glow(canvas, k.glowA, sweep - 40f, y + 20f, 270f, 130f, (125 * reveal).toInt(), RenderKit.Mode.SCREEN)
        k.glow(canvas, k.glowWhite, sweep, y, 26f, 26f, (220 * reveal).toInt(), RenderKit.Mode.SCREEN)
    }

    private companion object {
        const val COLS = 118
        const val LINES = 19
        const val RATE = 0.42f
        const val STEP = 0.2f
        const val PULSE = 215f
        const val CELL_W = 21f
        const val CELL_H = 26f
        const val DEEP = 7
    }
}
