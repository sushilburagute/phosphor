package dev.sush.phosphor.render

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import androidx.core.graphics.withClip
import dev.sush.phosphor.render.RenderKit.Companion.alpha
import dev.sush.phosphor.render.RenderKit.Companion.fraction
import dev.sush.phosphor.render.RenderKit.Companion.mix
import dev.sush.phosphor.render.RenderKit.Companion.smooth
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * A long exposure of a turning sky. The trails lie on a real dome around the viewer, so circles
 * near the pole open into wide sweeps at the edges of the lens. Below it, three ranges of a lit
 * height field stand over a lake that mirrors them.
 */
internal class OrbitExposure(private val orbit: OrbitKit) {
    private val k = orbit.k
    private val camera = Camera3()
    private val sky = ReliefBuffer()
    // Trail segments sorted by ink and brightness, first for the sky and then for the lake.
    private val lines = Array(2 * INKS * LEVELS) { FloatArray(4 * 2400) }
    private val counts = IntArray(lines.size)
    private val arc = Array(PASSES) { Path() }

    private val ranges = Array(3) { OrbitRange(it) }
    private var landKey = 0
    private val lake = ReliefBuffer()

    // The pole and two axes across it, and the dome point last computed by [aim].
    private val pole = FloatArray(3)
    private val east = FloatArray(3)
    private val north = FloatArray(3)
    private var sx = 0f; private var sy = 0f

    fun draw(canvas: Canvas, f: Frame) {
        val h = f.h
        val horizon = h * (0.71f - 0.26f * f.composition)
        val reveal = smooth(f.reveal)
        val drift = sin(f.t * 0.13f) * f.amount
        val cx = 382f + 470f * f.depth + f.variation(605) * 146f + drift * 32f
        val cy = horizon - minOf(h * 0.27f, 560f)
        // The last light above the shore warms as the trails brighten.
        val heat = if (f.liveColors) 0.5f + 0.5f * sin(f.t * 0.35f) * f.amount else 0.24f
        val glowX = SUN + f.shiftX(0.2f) + drift * 30f
        turnTo(f, cx, cy, horizon)

        air(canvas, f, horizon, reveal, heat, glowX)
        trails(f, horizon, reveal)
        canvas.withClip(0f, 0f, 1000f, horizon) {
            orbit.stars(this, f, 95, 0f, horizon, 0.14f)
            expose(this, f, 0, reveal)
            heroes(this, f, horizon, reveal)
        }
        land(f, horizon)
        for (i in ranges.indices) {
            val range = ranges[i]
            range.draw(canvas, k.fill, f.shiftX(range.near), horizon + f.shiftY(0.1f * range.near), reveal, (0.45f + 0.75f * heat) * reveal)
        }
        water(canvas, f, horizon, reveal, heat, glowX)
    }

    /** Point the pole at ([cx], [cy]) and build two axes across it. */
    private fun turnTo(f: Frame, cx: Float, cy: Float, horizon: Float) {
        camera.set(0f, 0f, 0f, -f.shiftX(1f) * 0.0009f, f.shiftY(1f) * 0.0006f, FOCAL, 500f, horizon)
        val x = (cx - 500f) / FOCAL; val y = (horizon - cy) / FOCAL
        val n = 1f / sqrt(x * x + y * y + 1f)
        pole[0] = x * n; pole[1] = y * n; pole[2] = n
        val m = 1f / sqrt(pole[0] * pole[0] + pole[2] * pole[2])
        east[0] = pole[2] * m; east[1] = 0f; east[2] = -pole[0] * m
        north[0] = pole[1] * east[2] - pole[2] * east[1]
        north[1] = pole[2] * east[0] - pole[0] * east[2]
        north[2] = pole[0] * east[1] - pole[1] * east[0]
        camera.project(pole[0], pole[1], pole[2], 0.05f)
        sx = camera.x; sy = camera.y
    }

    /** Project the dome point at [polar] radians from the pole and [angle] around it. */
    private fun aim(polar: Float, angle: Float): Boolean {
        val r = sin(polar); val c = cos(polar)
        val e = r * cos(angle); val n = r * sin(angle)
        return camera.project(pole[0] * c + east[0] * e + north[0] * n, pole[1] * c + north[1] * n,
            pole[2] * c + east[2] * e + north[2] * n, 0.12f)
    }

    /** Scattered light behind the trails: a cool bloom at the pole and embers low over the pass. */
    private fun air(canvas: Canvas, f: Frame, horizon: Float, reveal: Float, heat: Float, glowX: Float) {
        sky.ensure(SKY_W, SKY_H)
        val scale = minOf(f.h, 2200f)
        val night = f.c0
        for (j in 0 until SKY_H) {
            val y = horizon * j / (SKY_H - 1f)
            val up = (horizon - y) / scale
            val band = exp(-up * 9f)
            val low = exp(-up * 21f)
            for (i in 0 until SKY_W) {
                val x = 1000f * i / (SKY_W - 1f)
                val dx = (x - sx) / 520f; val dy = (y - sy) / (scale * 0.24f)
                val bloom = exp(-dx * dx - dy * dy)
                val away = (x - glowX) / 330f; val far = away * 0.45f
                val ember = low * exp(-away * away) * (0.42f + 0.5f * heat) + band * exp(-far * far) * (0.24f + 0.14f * heat)
                val cool = 0.14f * bloom + 0.21f * band
                val color = mix(mix(night, f.c1, cool), f.c2, ember)
                sky.pixels[j * SKY_W + i] = if (reveal >= 1f) color else mix(Color.BLACK, color, reveal)
            }
        }
        sky.commit()
        k.reset(k.fill)
        sky.draw(canvas, 0f, 0f, 1000f, horizon, k.fill)
    }

    /** Project every trail once and file its pieces by brightness, along with their reflections. */
    private fun trails(f: Frame, horizon: Float, reveal: Float) {
        counts.fill(0)
        val count = (140 + 260 * f.detail).toInt()
        val spin = f.t * SKY_RATE * PI_F / 180f
        for (i in 0 until count) {
            // Lower detail drops trails but leaves the others where they were.
            val id = i * TRAILS / count
            val seed = id * 31 + 157 + f.seed
            val u = (id + fraction(seed + 11)) / TRAILS
            val polar = 0.012f + 1.14f * u.pow(1.15f)
            val sweep = 0.45f + 2.2f * fraction(seed + 1)
            val start = fraction(seed) * TURN + spin
            val tone = fraction(seed + 5)
            val ink = if (tone > 0.73f) 2 else if (tone > 0.5f) 1 else 0
            val level = (0.20f + 0.80f * fraction(seed + 3).pow(1.6f)) * (0.86f + 0.14f * sin(u * 17f - f.t * 0.36f) * f.amount)
            val steps = (sweep / (0.036f + 0.06f * (1f - u))).toInt()
            var lastX = 0f; var lastY = 0f; var lastPush = 0f; var pen = false
            for (n in 0..steps) {
                val q = n / steps.toFloat()
                if (!aim(polar, start + sweep * q)) { pen = false; continue }
                val x = camera.x; val y = camera.y
                val below = horizon + (horizon - y) * MIRROR
                val wet = below > horizon && below < f.h
                val push = if (wet) swell(x, below, horizon, f) else 0f
                if (pen && x > -60f && x < 1060f && y > -60f && y < horizon + 30f) {
                    // Air near the horizon swallows the trails.
                    val clear = 0.25f + 0.75f * smooth((horizon - y) / (f.h * 0.16f))
                    val shade = level * clear * (0.22f + 0.78f * q * q) * smooth(q * 6f)
                    file(ink, shade, lastX, lastY, x, y)
                    if (wet) {
                        // Only the faces of the waves that lean this way show the trail.
                        val lean = (push / (1.5f + (below - horizon) * 0.03f) + 0.5f).coerceIn(0f, 1.4f)
                        val lastBelow = horizon + (horizon - lastY) * MIRROR
                        file(ink + INKS, shade * lean * 0.85f, lastX + lastPush, lastBelow, x + push, below)
                    }
                }
                lastX = x; lastY = y; lastPush = push; pen = true
            }
        }
    }

    private fun file(ink: Int, shade: Float, x0: Float, y0: Float, x1: Float, y1: Float) {
        val level = (shade * LEVELS + 0.35f).toInt().coerceAtMost(LEVELS - 1)
        if (shade < 0.03f) return
        val slot = ink * LEVELS + level
        val at = counts[slot]
        val into = lines[slot]
        if (at + 4 > into.size) return
        into[at] = x0; into[at + 1] = y0; into[at + 2] = x1; into[at + 3] = y1
        counts[slot] = at + 4
    }

    private fun expose(canvas: Canvas, f: Frame, from: Int, reveal: Float) {
        val s = k.stroke
        k.additive(s, true)
        s.strokeCap = Paint.Cap.BUTT
        for (ink in 0 until INKS) for (level in 0 until LEVELS) {
            val slot = (from + ink) * LEVELS + level
            if (counts[slot] == 0) continue
            val pulse = if (f.liveColors) 0.5f + 0.5f * sin(0.43f * f.t + (ink * 4 + level) * 0.68f) * f.amount else 0f
            val hue = when (ink) {
                0 -> mix(f.c1, f.c2, 0.36f * pulse)
                1 -> mix(f.c1, Color.WHITE, 0.55f)
                else -> mix(f.c2, Color.WHITE, 0.12f)
            }
            val bright = (level + 0.4f) / LEVELS
            s.color = mix(hue, Color.WHITE, 0.30f * bright)
            s.alpha = ((if (from == 0) 240f else 112f) * bright * (0.63f + 0.37f * f.amount) * reveal).toInt()
            s.strokeWidth = (if (from == 0) 1.25f else 1.7f) + 1.5f * bright
            canvas.drawLines(lines[slot], 0, counts[slot], s)
        }
        s.strokeCap = Paint.Cap.ROUND
        k.reset(s)
    }

    /** The brightest stars burn wide arcs, drawn as vectors so that their heads stay crisp. */
    private fun heroes(canvas: Canvas, f: Frame, horizon: Float, reveal: Float) {
        val s = k.stroke
        k.additive(s, true)
        val count = (10 + 20 * f.detail).toInt()
        s.strokeCap = Paint.Cap.BUTT
        for (i in 0 until count) {
            val seed = i * 61 + 77 + f.seed
            val polar = 0.05f + 0.92f * fraction(seed).pow(0.8f)
            val sweep = 0.35f + 1.35f * fraction(seed + 1)
            val start = fraction(seed + 2) * TURN + f.t * SKY_RATE * PI_F / 180f
            val warm = fraction(seed + 3) < 0.30f
            val pulse = if (f.liveColors) 0.5f + 0.5f * sin(0.43f * f.t + i * 0.68f) * f.amount else 0f
            val hue = if (warm) mix(f.c2, Color.WHITE, 0.15f) else mix(mix(f.c1, Color.WHITE, 0.35f), f.c2, 0.4f * pulse)
            val weight = 1.6f + 3.2f * fraction(seed + 4).pow(2f)
            // Each pass starts nearer the head, so the light builds up without visible joints.
            for (path in arc) path.rewind()
            var pen = false
            var seen = false
            for (n in 0..ARC_STEPS) {
                if (!aim(polar, start + sweep * n / ARC_STEPS)) { pen = false; continue }
                for (c in 0 until PASSES) {
                    val first = c * ARC_STEPS / (PASSES + 1)
                    if (n < first) break
                    if (pen && n > first) arc[c].lineTo(camera.x, camera.y) else arc[c].moveTo(camera.x, camera.y)
                }
                pen = true
                seen = seen || (camera.x > -20f && camera.x < 1020f && camera.y > -20f && camera.y < horizon + 20f)
            }
            if (!seen) continue
            for (c in 0 until PASSES) {
                val glow = c / (PASSES - 1f)
                s.color = mix(hue, Color.WHITE, 0.45f * glow)
                s.alpha = ((22f + 26f * glow) * reveal).toInt()
                s.strokeWidth = weight * (0.7f + 0.3f * glow)
                canvas.drawPath(arc[c], s)
            }
        }
        s.strokeCap = Paint.Cap.ROUND
        k.reset(s)
    }

    /** Sideways push of the ripples at a point of the lake. They shorten toward the far shore. */
    private fun swell(x: Float, y: Float, horizon: Float, f: Frame): Float {
        val d = (y - horizon).coerceAtLeast(1f)
        val row = 900f / (d + 26f)
        val time = f.t * 0.9f
        return (sin(row * 9f + time + x * 0.004f) + 0.7f * sin(row * 21f - time * 1.3f + x * 0.011f)) * (1.5f + d * 0.030f) *
            (0.35f + 0.65f * f.amount)
    }

    private fun land(f: Frame, horizon: Float) {
        val rise = minOf(f.h * 0.14f + 32f, 335f)
        val key = (((f.c0 * 31 + f.c1) * 31 + f.c2) * 31 + f.seed) * 31 + rise.toInt()
        if (key == landKey) return
        landKey = key
        for (range in ranges) range.bake(f, rise)
    }

    /** The lake: mirrored ranges and glow bent by perspective ripples, then loose glints. */
    private fun water(canvas: Canvas, f: Frame, horizon: Float, reveal: Float, heat: Float, glowX: Float) {
        val depth = f.h - horizon
        if (depth <= 4f) return
        lake.ensure(LAKE_W, LAKE_H)
        val deep = mix(f.c0, Color.BLACK, 0.35f)
        for (j in 0 until LAKE_H) {
            val y = horizon + depth * (j + 0.5f) / LAKE_H
            val d = y - horizon
            val near = d / depth
            for (i in 0 until LAKE_W) {
                val x = 1000f * (i + 0.5f) / LAKE_W
                val push = swell(x, y, horizon, f)
                val lx = x + push
                val up = d / MIRROR + push * (1.2f + 2.2f * near)
                var color = 0
                var solid = 0f
                for (n in 2 downTo 0) {
                    val range = ranges[n]
                    if (range.covers(lx - f.shiftX(range.near), up)) {
                        color = mix(range.sample(lx - f.shiftX(range.near), up), deep, 0.30f + 0.12f * near)
                        solid = 0.94f
                        break
                    }
                }
                val slope = (push / (1.5f + d * 0.03f)).coerceIn(-1.7f, 1.7f)
                val away = (lx - glowX) / (190f + 260f * near)
                val ember = exp(-away * away) * exp(-up / (f.h * 0.10f)) * (0.55f + 0.6f * heat)
                val pale = exp(-up / (f.h * 0.20f)) * 0.30f
                val facing = 0.72f + 0.28f * slope
                if (solid == 0f) {
                    val glow = (ember * 0.85f + pale) * facing
                    color = mix(deep, mix(f.c1, f.c2, (ember / (ember + pale + 0.01f)).coerceIn(0f, 1f)), glow.coerceIn(0f, 0.85f))
                    solid = 0.90f
                } else color = mix(color, f.c2, (ember * 0.35f * max(0f, slope)).coerceIn(0f, 0.6f))
                lake.pixels[j * LAKE_W + i] = alpha(mix(Color.BLACK, color, reveal), (255f * solid).toInt())
            }
        }
        lake.commit()
        k.reset(k.fill)
        lake.draw(canvas, 0f, horizon, 1000f, f.h, k.fill)
        canvas.withClip(0f, horizon, 1000f, f.h) { expose(this, f, INKS, reveal) }
        k.glow(canvas, k.glowA, 500f, horizon, 800f, 7f, (120 * reveal).toInt(), RenderKit.Mode.SCREEN)
        k.glow(canvas, k.glowB, glowX, horizon + 2f, 330f, 6f, ((90f + 110f * heat) * reveal).toInt(), RenderKit.Mode.SCREEN)
        glints(canvas, f, horizon, reveal, glowX)
    }

    private fun glints(canvas: Canvas, f: Frame, horizon: Float, reveal: Float, glowX: Float) {
        val p = k.stroke
        k.luminous(p, true)
        val lines = (70 + 110 * f.detail).toInt()
        for (i in 0 until lines) {
            val distance = (fraction(i * 37 + 5) + f.t * f.amount * 0.02f) % 1f
            val y = horizon + 5f + distance * distance * (f.h - horizon)
            val ripple = sin(f.t * 1.2f + distance * 24f + i * 2.3f) * f.amount
            val warmSide = fraction(i * 5 + 3) < 0.6f
            val spread = (fraction(i * 23 + 89) - 0.5f) * (if (warmSide) 210f + 420f * distance else 1050f)
            val x = (if (warmSide) glowX else 500f) + spread + ripple * (6f + distance * 20f)
            val span = (4f + distance * 40f) * (0.35f + fraction(i + 23))
            p.color = if (warmSide) mix(f.c2, Color.WHITE, 0.25f) else mix(f.c1, Color.WHITE, 0.3f)
            p.alpha = ((if (warmSide) 165f else 62f) * smooth(distance * 12f) * smooth((1f - distance) * 4f) * (1f - distance * 0.7f) *
                reveal * (0.6f + 0.4f * ripple)).toInt().coerceIn(0, 255)
            p.strokeWidth = 1.1f + distance * 1.9f
            canvas.drawLine(x - span, y, x + span, y, p)
        }
        k.reset(p)
    }

    fun release() {
        sky.release()
        lake.release()
        landKey = 0
        for (range in ranges) range.release()
    }

    private companion object {
        const val PI_F = PI.toFloat()
        const val TURN = 2f * PI_F
        const val FOCAL = 820f
        const val SKY_RATE = 5f
        const val SUN = 700f
        const val MIRROR = 0.86f
        const val TRAILS = 400
        const val INKS = 3
        const val LEVELS = 5
        const val SKY_W = 48
        const val SKY_H = 110
        const val PASSES = 6
        const val ARC_STEPS = 42
        const val LAKE_W = 128
        const val LAKE_H = 150
    }
}
