package dev.sush.phosphor.render

import android.graphics.Canvas
import android.graphics.Color
import dev.sush.phosphor.render.RenderKit.Companion.alpha
import dev.sush.phosphor.render.RenderKit.Companion.fraction
import dev.sush.phosphor.render.RenderKit.Companion.mix
import dev.sush.phosphor.render.RenderKit.Companion.smooth
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.pow
import kotlin.math.sin

/**
 * A bowl of light behind a lone walker. Its rings all touch at the horizon, where the ground
 * curls up into a wall and then leans back over the viewer. Angle 0 is that shared point and
 * half a turn is the far lip, so the near sides of the rings crowd into one blazing line.
 */
internal class OrbitThreshold(private val orbit: OrbitKit) {
    private val k = orbit.k
    private val camera = Camera3()
    private val bokeh = Bokeh()
    private val lanes = Surface3(LANE_COLS, LANE_ROWS)
    private val shafts = Surface3(SHAFT_COLS, SHAFT_FADE.size)
    private val rim = Surface3(RIM_COLS, RIM.size)
    private val sheen = Surface3(SHEEN_COLS, SHEEN_FADE.size)
    private val noise = SpaceNoise(4021)
    private val curlSin = FloatArray(CURL_STEPS + 1) { sin(it * LEAN * 1.3f / CURL_STEPS) }
    private val curlCos = FloatArray(CURL_STEPS + 1) { cos(it * LEAN * 1.3f / CURL_STEPS) }
    private val rowPlace = FloatArray(ROWS)
    private val points = Array(3) { FloatArray(2048) }
    private val counts = IntArray(3)
    private val floorPoints = Array(FLOOR_SIZES * INKS) { FloatArray(1024) }
    private val floorCounts = IntArray(floorPoints.size)

    private var wide = 1f; private var tall = 1f
    private var wx = 0f; private var wy = 0f; private var wz = 0f

    init {
        // Rows crowd and thin out like the grooves of a record instead of marching evenly.
        var u = 0f
        for (i in 0 until ROWS) { u += 0.35f + 1.5f * noise.fractal(i * 0.37f, 2f).pow(2f) * 2f; rowPlace[i] = u }
        for (i in 0 until ROWS) rowPlace[i] = 0.05f + 0.95f * rowPlace[i] / u
    }

    fun draw(canvas: Canvas, f: Frame) {
        val h = f.h
        val reveal = smooth(f.reveal)
        val base = h * 0.805f + f.shiftY(0.35f)
        orbit.black(canvas, f)
        orbit.stars(canvas, f, 200, 0f, h * 0.46f, 0.2f)
        orbit.meteor(canvas, f, 23f, 9f, h * 0.02f, h * 0.24f)

        // The eye stays low, so the floor runs to the horizon and the bowl towers over it.
        val drop = FOCAL * EYE / FOOT
        camera.set(f.shiftX(0.9f) + sin(f.t * 0.18f) * 26f * f.amount, EYE, 0f, 0f, 0f, FOCAL, 500f, base - drop)
        wide = (0.86f + 0.95f * (f.depth + 0.35f)) * (1f + 0.35f * f.variation(289))
        tall = h / 2167f * (1f + 1.05f * f.composition + 0.3f * f.variation(77))

        glow(canvas, base, h, reveal)
        lanes(canvas, f, reveal)
        rows(canvas, f, reveal)
        shafts(canvas, f, base, reveal)
        rim(canvas, f, reveal)
        sheen(canvas, f, base, reveal)
        floor(canvas, f, base, reveal)
        walker(canvas, f)
    }

    /** A point of the bowl: ring [u], with the sine and cosine of the angle around it. */
    private fun place(u: Float, s: Float, c: Float) {
        val r = u * CURVE * LEAN * 0.5f
        val along = r * (1f - c)
        val at = (along / CURVE / (LEAN * 1.3f) * CURL_STEPS).coerceIn(0f, CURL_STEPS - 0.01f)
        val i = at.toInt(); val q = at - i
        wx = r * s * wide
        // The shared edge itself sweeps up to both sides, like the lip of a dish.
        wy = CURVE * (1f - (curlCos[i] + (curlCos[i + 1] - curlCos[i]) * q)) * tall + sag(wx) / (1f + along * 0.004f)
        wz = FOOT + CURVE * (curlSin[i] + (curlSin[i + 1] - curlSin[i]) * q)
    }

    private fun sag(x: Float) = 0.00036f * x * x * tall / (1f + abs(x) * 0.0006f)

    private fun glow(canvas: Canvas, base: Float, h: Float, reveal: Float) {
        k.glow(canvas, k.glowA, 500f, base, 900f, h * 0.17f, (120 * reveal).toInt(), RenderKit.Mode.SCREEN)
    }

    /** Translucent sheets between the dot rows, white-hot where the rings meet, ember outside. */
    private fun lanes(canvas: Canvas, f: Frame, reveal: Float) {
        val pulse = if (f.liveColors) 0.5f + 0.5f * sin(f.t * 0.41f) * f.amount else 0f
        for (j in 0 until LANE_ROWS) {
            val u = 0.03f + 1.13f * j / (LANE_ROWS - 1f)
            val groove = smooth(noise.fractal(u * 23f, 5f) * 2.7f - 0.75f)
            val outer = smooth((u - 0.80f) / 0.13f)
            val fade = smooth((1.16f - u) * 5f)
            val wave = 0.5f + 0.5f * cos(u * 12.56f - f.t * 1.18f)
            val ground = mix(f.c1, f.c2, 0.35f * pulse * wave)
            for (i in 0 until LANE_COLS) {
                val a = laneAngle(i)
                place(u, sin(a), cos(a))
                lanes.set(i, j, wx, wy, wz)
                val heat = exp(-a * a * 0.85f)
                val hot = heat * smooth(u * 2.2f)
                val cool = mix(ground, Color.WHITE, hot * 0.95f)
                val color = if (outer > 0f) mix(cool, mix(f.c2, Color.WHITE, 0.12f * (1f - outer)), outer * (0.35f + 0.65f * smooth(heat * 3f))) else cool
                val far = 1f - 0.8f * smooth((abs(a) - 1.2f) / 1.9f)
                val cover = (0.06f + 0.36f * groove) * far * (1f - 0.5f * outer) + 0.80f * hot * (1f - 0.35f * outer)
                lanes.colors[j * LANE_COLS + i] = alpha(color, (255f * cover * fade * reveal).toInt())
            }
        }
        lanes.project(camera)
        k.normal(k.fill)
        lanes.draw(canvas, k.fill)
        k.reset(k.fill)
    }

    // Columns gather near the shared point, where the light changes fastest.
    private fun laneAngle(i: Int): Float {
        val q = 2f * i / (LANE_COLS - 1f) - 1f
        return PI_F * q * (0.45f + 0.55f * abs(q))
    }

    private fun rows(canvas: Canvas, f: Frame, reveal: Float) {
        val p = k.dots
        k.additive(p, true)
        val pulse = if (f.liveColors) 0.5f + 0.5f * sin(f.t * 0.41f) * f.amount else 0f
        for (row in 0 until ROWS) {
            val u = rowPlace[row]
            val r = u * CURVE * LEAN * 0.5f
            val gap = (10f + 9f * fraction(row * 7 + 3)) * (1.7f - 0.7f * f.detail)
            val dots = (2f * PI_F * r * wide / gap).toInt().coerceIn(24, 900)
            val step = 2f * PI_F / dots
            val start = f.t * (0.035f + 0.05f * fraction(row + 40)) * (if (row % 3 == 0) -1f else 1f)
            val beacon = f.t * 0.9f - u * 8.4f + fraction(row + 9) * 2f
            val stepSin = sin(step); val stepCos = cos(step)
            var s = sin(start); var c = cos(start)
            counts.fill(0)
            for (d in 0 until dots) {
                val ns = s * stepCos + c * stepSin
                c = c * stepCos - s * stepSin
                s = ns
                if (fraction(row * 977 + d) < 0.10f) continue
                place(u, s, c)
                if (!camera.project(wx, wy, wz, 40f)) continue
                val x = camera.x; val y = camera.y
                if (x < -6f || x > 1006f || y < -6f) continue
                // Packets of brighter grains travel around the rings.
                val lit = s * cos(beacon) + c * sin(beacon) > 0.90f
                val slot = if (lit) 2 else if (c > 0.55f) 1 else 0
                val at = counts[slot]
                if (at + 2 > 2048) continue
                points[slot][at] = x; points[slot][at + 1] = y
                counts[slot] = at + 2
            }
            val wave = smooth(0.5f + 0.5f * cos(u * 12.56f - f.t * 1.18f))
            val warm = maxOf(pulse * wave * 0.8f, smooth((u - 0.82f) * 7f), if (fraction(row * 3 + 1) > 0.88f) 0.9f else 0f)
            val tint = mix(mix(f.c1, Color.WHITE, 0.25f + 0.35f * fraction(row + 5)), f.c2, warm)
            val fade = smooth(u * 6f) * (1f - 0.55f * smooth((u - 0.45f) * 2f)) * (0.45f + 0.55f * fraction(row * 5 + 2))
            val width = (1.7f + 0.09f * gap) * (0.8f + 0.5f * u) * (1.4f - 0.4f * f.detail)
            for (slot in 0..2) {
                if (counts[slot] == 0) continue
                p.color = if (slot == 0) tint else mix(tint, Color.WHITE, if (slot == 1) 0.35f else 0.55f)
                p.alpha = (255f * reveal * fade * (if (slot == 2) 1f else 0.72f)).toInt().coerceIn(0, 255)
                p.strokeWidth = if (slot == 2) width * 1.3f else width
                canvas.drawPoints(points[slot], 0, counts[slot], p)
            }
        }
        k.reset(p)
    }

    /** Slow shafts of scattered light that fan out from the horizon behind the walker. */
    private fun shafts(canvas: Canvas, f: Frame, base: Float, reveal: Float) {
        val cx = 500f - f.shiftX(0.2f)
        val reach = 650f * minOf(tall, f.h / 2167f)
        for (i in 0 until SHAFT_COLS) {
            val q = 2f * i / (SHAFT_COLS - 1f) - 1f
            val a = q * 1.25f
            val n = noise.sample(q * 9f + 20f, f.t * 0.11f * (0.4f + f.amount)) * 0.65f +
                noise.sample(q * 23f + 7f, 9f - f.t * 0.08f * (0.4f + f.amount)) * 0.35f
            val strength = smooth(n * 3.2f - 1.35f) * smooth((1f - abs(q)) * 3f) * (0.30f + 0.70f * smooth(abs(q) * 3f))
            val stretch = 0.65f + 0.6f * n
            for (j in SHAFT_FADE.indices) {
                val d = j / (SHAFT_FADE.size - 1f)
                val at = j * SHAFT_COLS + i
                shafts.screen[at * 2] = cx + q * 330f + sin(a) * d * reach * stretch
                shafts.screen[at * 2 + 1] = base - cos(a) * d * reach * stretch
                shafts.colors[at] = alpha(mix(f.c1, Color.WHITE, 0.55f), (150f * strength * SHAFT_FADE[j] * reveal).toInt())
            }
        }
        k.luminous(k.fill, true)
        shafts.draw(canvas, k.fill)
        k.reset(k.fill)
    }

    /** The shared edge: white-hot along the top, with an ember skirt that deepens to the sides. */
    private fun rim(canvas: Canvas, f: Frame, reveal: Float) {
        val breath = 1f + 0.12f * sin(f.t * 0.5f) * f.amount
        for (i in 0 until RIM_COLS) {
            val x = 640f * (2f * i / (RIM_COLS - 1f) - 1f)
            camera.project(x, sag(x), FOOT)
            val sx = camera.x; val sy = camera.y
            val side = abs(sx - 500f) / 500f
            for (j in RIM.indices) {
                val at = j * RIM_COLS + i
                val offset = RIM[j]
                rim.screen[at * 2] = sx
                rim.screen[at * 2 + 1] = sy + if (offset < 0f) offset * (22f + 20f * side) else offset * (30f + 58f * side * side)
                val color = when (j) {
                    0, 1 -> mix(f.c1, Color.WHITE, 0.45f)
                    2, 3 -> Color.WHITE
                    4 -> mix(f.c2, Color.WHITE, 0.45f)
                    5 -> f.c2
                    else -> mix(f.c0, f.c2, 0.75f)
                }
                rim.colors[at] = alpha(color, (255f * RIM_COVER[j] * (if (j > 3) breath else 1f) * (1f - 0.35f * side) * reveal).toInt().coerceAtMost(255))
            }
        }
        k.normal(k.fill)
        rim.draw(canvas, k.fill)
        k.reset(k.fill)
    }

    /** The floor mirrors the horizon as a long broken streak that narrows toward the viewer. */
    private fun sheen(canvas: Canvas, f: Frame, base: Float, reveal: Float) {
        val depth = f.h - base
        for (j in SHEEN_FADE.indices) {
            val d = (j / (SHEEN_FADE.size - 1f)).pow(1.7f)
            for (i in 0 until SHEEN_COLS) {
                val q = 2f * i / (SHEEN_COLS - 1f) - 1f
                val at = j * SHEEN_COLS + i
                sheen.screen[at * 2] = 500f + q * 620f
                sheen.screen[at * 2 + 1] = base + 2f + d * depth * 0.62f
                val streak = noise.sample(q * 26f + 40f, d * 3f - f.t * 0.3f * f.amount + 30f)
                val core = exp(-q * q * (3f + 26f * d))
                sheen.colors[at] = alpha(mix(f.c2, mix(f.c1, Color.WHITE, 0.3f), smooth(d * 2.4f)),
                    (165f * SHEEN_FADE[j] * core * (0.35f + streak) * reveal).toInt().coerceAtMost(255))
            }
        }
        k.luminous(k.fill, true)
        sheen.draw(canvas, k.fill)
        k.reset(k.fill)
    }

    /** Grains on the floor: fine at the horizon, sharp in the middle, wide soft discs up close. */
    private fun floor(canvas: Canvas, f: Frame, base: Float, reveal: Float) {
        floorCounts.fill(0)
        val travel = f.t * (0.05f + 0.55f * f.amount)
        val first = floor(travel).toInt()
        val part = travel - first
        val across = 23
        for (row in FLOOR_ROWS - 1 downTo 0) {
            // Equal steps in log depth keep the carpet even from the horizon to the lens.
            val q = (row + 1 - part) / FLOOR_ROWS
            if (q <= 0f) continue
            val id = row + first
            for (col in -across..across) {
                val seed = id * 131 + col * 17 + 9000
                if (fraction(seed) < 0.24f) continue
                val z = NEAR * (FOOT / NEAR).pow(q + (fraction(seed + 1) - 0.5f) * 0.03f)
                val lane = col * 21f + (fraction(seed + 2) - 0.5f) * 8f
                if (!camera.project(lane, 0f, z, 20f)) continue
                val x = camera.x; val y = camera.y
                if (x < -30f || x > 1030f || y > f.h + 30f) continue
                val tint = fraction(seed + 3)
                val warmth = if (f.liveColors) 0.16f * sin(q * 9f - f.t * 1.18f) * f.amount else 0f
                val ink = if (tint < 0.36f + warmth) 2 else if (tint > 0.93f) 1 else 0
                val size = camera.scale * (0.85f + 0.7f * fraction(seed + 4))
                val blur = (camera.scale - 2.6f).coerceAtLeast(0f) * 1.9f
                val shine = 0.45f + 0.55f * exp(-(x - 500f) * (x - 500f) / 42000f)
                if (blur > 1.5f) {
                    bokeh.draw(canvas, k, ink, inkColor(f, ink), x, y, size, blur, (330f * shine * reveal * smooth(q * 9f)).toInt())
                    continue
                }
                val slot = ink * FLOOR_SIZES + ((size - 0.9f) * 1.3f).toInt().coerceIn(0, FLOOR_SIZES - 1)
                val at = floorCounts[slot]
                if (at + 2 > floorPoints[slot].size) continue
                floorPoints[slot][at] = x; floorPoints[slot][at + 1] = y
                floorCounts[slot] = at + 2
            }
        }
        val p = k.dots
        k.additive(p, true)
        for (slot in floorPoints.indices) {
            if (floorCounts[slot] == 0) continue
            val size = slot % FLOOR_SIZES
            p.color = inkColor(f, slot / FLOOR_SIZES)
            p.alpha = ((120f + 34f * size) * reveal).toInt().coerceAtMost(255)
            p.strokeWidth = 1.9f + size * 1.25f
            canvas.drawPoints(floorPoints[slot], 0, floorCounts[slot], p)
        }
        k.reset(p)
    }

    private fun inkColor(f: Frame, ink: Int) = when (ink) {
        0 -> f.c1
        1 -> mix(f.c1, Color.WHITE, 0.8f)
        else -> f.c2
    }

    private fun walker(canvas: Canvas, f: Frame) {
        if (!camera.project(0f, 0f, FOOT * 0.86f)) return
        val x = camera.x; val y = camera.y
        // Backlit, so the shadow stretches down the floor toward the viewer and widens.
        orbit.shadow(canvas, x, y + 1f, 0f, f.h * 0.075f, 11f, 40f, 210)
        orbit.walker(canvas, x, y + 1f, minOf(62f, f.h * 0.1f), f.t * 3.1f * smooth(f.amount * 4f), 0.7f, Color.BLACK)
    }

    fun release() = bokeh.release()

    private companion object {
        const val PI_F = PI.toFloat()
        const val FOCAL = 900f
        const val EYE = 62f
        const val FOOT = 900f
        const val NEAR = 118f
        const val CURVE = 900f
        /** How far the bowl curls over, in radians, at its far lip. */
        const val LEAN = 2.45f
        const val CURL_STEPS = 256
        const val ROWS = 46
        const val LANE_COLS = 49
        const val LANE_ROWS = 56
        const val SHAFT_COLS = 72
        val SHAFT_FADE = floatArrayOf(0.85f, 1f, 0.72f, 0.42f, 0.16f, 0f)
        const val RIM_COLS = 41
        /** Rows across the shared edge, above it to below it, with their opacity. */
        val RIM = floatArrayOf(-1f, -0.45f, -0.14f, 0.05f, 0.16f, 0.34f, 0.62f, 1f)
        val RIM_COVER = floatArrayOf(0f, 0.42f, 0.96f, 1f, 1f, 0.92f, 0.55f, 0f)
        const val SHEEN_COLS = 48
        val SHEEN_FADE = floatArrayOf(0f, 0.8f, 0.52f, 0.36f, 0.24f, 0.14f, 0.06f, 0f)
        const val FLOOR_ROWS = 44
        const val FLOOR_SIZES = 4
        const val INKS = 3
    }
}
