package dev.sush.phosphor.render

import android.graphics.Bitmap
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
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin

/**
 * A ring world seen from just outside its near edge. The plain is flat underfoot, and its far
 * side curls up into a wave that hangs over the viewer. Angle 0 is the nearest point of the ring
 * and grows clockwise, so a quarter turn is the left side and half a turn is the far side.
 */
internal class OrbitRingfall(private val orbit: OrbitKit) {
    private val k = orbit.k
    private val camera = Camera3()
    private val bokeh = Bokeh()
    private var ink: Bitmap? = null
    private var inkKey = 0
    private var sheets: Array<OrbitSheet>? = null
    private var rim: Surface3? = null
    private val dots = Array(DOT_SIZES * DOT_INKS) { FloatArray(4096) }
    private val dotCounts = IntArray(dots.size)

    // The surface point last computed by [place].
    private var wx = 0f; private var wy = 0f; private var wz = 0f; private var climb = 0f
    private var centerX = 0f; private var centerZ = 0f
    private var bankSin = 0f; private var bankCos = 1f
    private var crest = 0f; private var reach = 1f

    fun draw(canvas: Canvas, f: Frame) {
        val h = f.h
        val reveal = smooth(f.reveal)
        orbit.black(canvas, f)
        orbit.stars(canvas, f, 170, 0f, h * 0.7f, 0.12f)
        aim(f)

        val paint = k.fill
        val image = ink(f)
        val halves = sheets ?: Array(2) { OrbitSheet(BANDS, CELLS, ROWS) }.also { sheets = it }
        for (side in 0..1) plain(canvas, f, halves[side], image, side, reveal)
        k.reset(paint)
        beads(canvas, f, reveal)
        edge(canvas, f, reveal)
        walker(canvas, f)
        motes(canvas, f, reveal)
    }

    private fun aim(f: Frame) {
        val h = f.h
        val focal = 900f
        val distance = 470f
        val horizon = h * 0.475f
        val eye = distance * (h * 0.325f) / focal
        val sway = sin(f.t * 0.13f) * f.amount
        val bank = 0.10f + 0.62f * f.composition + 0.35f * f.variation(311) + 0.02f * sway
        bankSin = sin(bank); bankCos = cos(bank)
        centerX = 190f + 260f * f.variation(907)
        centerZ = distance + RADIUS
        crest = 2.3f + 0.10f * sin(f.t * 0.17f) * f.amount
        reach = 1f
        camera.set(-f.shiftX(0.9f), eye * (1f + 0.0016f * f.shiftY(1f)), 0f, -f.shiftX(1f) * 0.0006f, 0f, focal, 500f, horizon + f.shiftY(0.3f))
    }

    /** Raise the plain at radius [u] (0..1) and an angle given by its sine and cosine and [curl]. */
    private fun place(u: Float, s: Float, c: Float, curl: Float) {
        val length = RADIUS * (INNER + (1f - INNER) * u) + curl * curl * EXTRA * u * u
        var out = length
        climb = 0f
        val bend = length - FLAT
        if (curl > 0.001f && bend > 0f) {
            val rate = curl / CURVE
            val turn = bend * rate
            out = FLAT + sin(turn) / rate
            climb = (1f - cos(turn)) / rate
        }
        val x = -s * out
        wx = centerX + x * bankCos
        wy = climb + x * bankSin
        wz = centerZ - c * out
    }

    /** How strongly the ring is curled up at angle [a]. */
    private fun curl(a: Float) = smooth(1f - abs(a - crest) / if (a < crest) 1.7f else 2.3f)

    private fun plain(canvas: Canvas, f: Frame, sheet: OrbitSheet, image: Bitmap, side: Int, reveal: Float) {
        val sign = if (side == 0) 1f else -1f
        for (j in 0 until ROWS) {
            val a = PI_F + sign * rowAngle(j)
            val s = sin(a); val c = cos(a); val curl = curl(a)
            for (i in 0 until sheet.cols) {
                val at = j * sheet.cols + i
                val u = sheet.radius(i)
                place(u, s, c, curl)
                sheet.hidden[at] = !camera.project(wx, wy, wz, 60f)
                if (sheet.hidden[at]) { sheet.screen[at * 2] = 0f; sheet.screen[at * 2 + 1] = 0f; sheet.colors[at] = 0; continue }
                sheet.screen[at * 2] = camera.x
                sheet.screen[at * 2 + 1] = camera.y
                val haze = exp(-camera.z / 2600f)
                val height = climb / CURVE
                val light = (0.30f + 1.0f * haze) * (1f - 0.55f * smooth(height * 0.62f)) * reveal
                val edge = smooth(u * 5f) * if (curl > 0f) smooth((1f - u) * (3f + 60f * (1f - curl))) else 1f
                val v = (255f * light).toInt().coerceIn(0, 255)
                sheet.colors[at] = alpha(Color.rgb(v, v, v), (255f * edge).toInt())
            }
        }
        sheet.draw(canvas, k.fill, image, { b -> turn(f, b) }, { j -> (PI_F + sign * rowAngle(j)) / TURN }, ::warp)
    }

    private fun warp(u: Float) = u.pow(1.5f)
    private fun rowAngle(j: Int) = PI_F * (j / (ROWS - 1f))
    // Inner bands orbit faster, as real rings do.
    private fun turn(f: Frame, band: Int) = -f.t * (0.012f + 0.03f * (1f - band / (BANDS - 1f)).pow(1.6f)) % 1f

    /** Grains of light on the near tracks. Farther away they fade into the continuous lines. */
    private fun beads(canvas: Canvas, f: Frame, reveal: Float) {
        dotCounts.fill(0)
        val tracks = (26 + 44 * f.detail).toInt()
        for (i in 0 until tracks + WALL_TRACKS) {
            val onWall = i >= tracks
            val order = if (onWall) 70 + i - tracks else i * 41 % 70
            // Every track has its own spacing, or the grains line up into a radial grid.
            val step = 0.0098f * (1f + 0.7f * fraction(order + 333)) / (0.45f + 0.55f * f.detail)
            val grains = (TURN / step).toInt()
            val u = if (onWall) 1f else 0.42f + 0.57f * ((order + fraction(order * 7 + 90)) / 70f).pow(0.8f)
            val warm = onWall || ember(u) > 0.35f || fraction(order + 611) > 0.86f
            val inkSlot = if (warm) 2 else if (fraction(order + 71) > 0.72f) 1 else 0
            val shift = turn(f, (u * BANDS).toInt().coerceAtMost(BANDS - 1)) * grains
            val first = kotlin.math.floor(shift)
            for (n in 0 until grains) {
                val id = n - first.toInt()
                val a = (n - 0.5f * grains + shift - first) * step
                if (abs(a) > if (onWall) 1.3f else 2.5f) continue
                // Dropped grains keep the rows from reading as a printed screen.
                if (fraction(order * 613 + ((id % grains) + grains) % grains) < 0.22f) continue
                val around = if (a < 0f) a + TURN else a
                place(u, sin(a), cos(a), curl(around))
                if (onWall) wy -= WALL * (0.42f + 0.16f * (order - 70))
                if (!camera.project(wx, wy, wz, 80f)) continue
                val x = camera.x; val y = camera.y
                if (x < -8f || x > 1008f || y < -8f || y > f.h + 8f) continue
                val size = camera.scale * 2.1f
                if (size < 1.5f) continue
                val slot = inkSlot * DOT_SIZES + ((size - 1.5f) * 1.5f).toInt().coerceIn(0, DOT_SIZES - 1)
                val at = dotCounts[slot]
                if (at + 2 > dots[slot].size) continue
                dots[slot][at] = x; dots[slot][at + 1] = y
                dotCounts[slot] = at + 2
            }
        }
        val p = k.dots
        k.additive(p, true)
        for (slot in dots.indices) {
            if (dotCounts[slot] == 0) continue
            val size = slot % DOT_SIZES
            p.color = when (slot / DOT_SIZES) {
                0 -> mix(f.c1, Color.WHITE, 0.25f)
                1 -> mix(f.c1, Color.WHITE, 0.8f)
                else -> mix(f.c2, Color.WHITE, 0.15f)
            }
            p.alpha = ((70f + 38f * size) * reveal).toInt().coerceAtMost(255)
            p.strokeWidth = 1.7f + size * 0.68f
            canvas.drawPoints(dots[slot], 0, dotCounts[slot], p)
        }
        k.reset(p)
    }

    /** The lip nearest the viewer: the light on the plain turns white, then spills down the outer wall. */
    private fun edge(canvas: Canvas, f: Frame, reveal: Float) {
        val mesh = rim ?: Surface3(LIP_COLS, LIP.size).also { rim = it }
        val breath = 1f + 0.10f * sin(f.t * 0.45f) * f.amount
        for (j in LIP.indices) {
            val q = LIP[j]
            val color = when {
                q < 0.30f -> mix(f.c1, Color.WHITE, 0.25f + q)
                q < 0.58f -> Color.WHITE
                q < 0.66f -> mix(f.c2, Color.WHITE, 0.55f)
                q < 0.80f -> f.c2
                else -> mix(f.c0, f.c2, 0.62f)
            }
            val cover = LIP_COVER[j]
            for (i in 0 until LIP_COLS) {
                val a = -1.5f + 2.35f * i / (LIP_COLS - 1f)
                val s = sin(a); val c = cos(a)
                if (q <= 0.5f) place(0.88f + 0.24f * q, s, c, 0f) else {
                    val fall = (q - 0.5f) * 2f
                    place(1f, s, c, 0f)
                    val round = sin(minOf(fall * 5f, 1.57f))
                    wx -= s * 6f * round; wz -= c * 6f * round
                    wy -= WALL * fall
                }
                val at = j * LIP_COLS + i
                mesh.set(i, j, wx, wy, wz)
                // The sun side of the ring burns brightest where the walker crosses it.
                val along = exp(-(a - 0.12f) * (a - 0.12f) * 1.1f)
                mesh.colors[at] = alpha(color, (255f * cover * (0.25f + 0.75f * along) * smooth((0.85f - a) * 6f) * breath * reveal).toInt())
            }
        }
        mesh.project(camera)
        mesh.draw(canvas, k.fill)
        k.reset(k.fill)
    }

    private fun walker(canvas: Canvas, f: Frame) {
        val a = 0.30f + 0.10f * sin(f.t * 0.05f) * f.amount
        place(0.985f, sin(a), cos(a), 0f)
        if (!camera.project(wx, wy, wz)) return
        val x = camera.x; val y = camera.y
        // The light stands beyond the ring, so the shadow falls toward the viewer, over the lip.
        orbit.shadow(canvas, x, y + 1f, -64f, 25f, 6f, 13f, 190)
        orbit.walker(canvas, x, y + 1f, minOf(58f, f.h * 0.1f), f.t * 3.1f * smooth(f.amount * 4f), 1f, Color.BLACK)
    }

    /** A few defocused grains drift between the lens and the ring. */
    private fun motes(canvas: Canvas, f: Frame, reveal: Float) {
        val count = (6 + 8 * f.detail).toInt()
        for (i in 0 until count) {
            val near = 0.35f + 0.65f * fraction(i * 19 + 5)
            val x = fraction(i * 31 + 17) * 1100f - 50f + sin(f.t * 0.21f + i) * 26f * f.amount + f.shiftX(1.5f + near)
            val y = f.h * (0.80f + 0.19f * fraction(i * 13 + 7)) + cos(f.t * 0.17f + i * 2f) * 18f * f.amount + f.shiftY(1.2f + near)
            val warm = fraction(i + 77) < 0.45f
            bokeh.draw(canvas, k, if (warm) 1 else 0, if (warm) f.c2 else f.c1, x, y, 8f * near, 13f * near * near, (255f * reveal).toInt())
        }
    }

    /** Ink the tracks once per palette: uneven density, two ember zones and a few hot rings. */
    private fun ink(f: Frame): Bitmap {
        val key = ((f.c0 * 31 + f.c1) * 31 + f.c2) * 31 + f.seed
        ink?.let { if (inkKey == key) return it }
        inkKey = key
        val noise = SpaceNoise(611 + (f.seed and 1023))
        val strip = OrbitInk(1360, 128)
        strip.wash(f.c0) { 0.9f }
        strip.wash(mix(f.c0, f.c1, 0.75f)) { x -> val u = x.pow(1f / 1.5f); 0.42f * smooth(noise.fractal(u * 21f, 3f) * 2.6f - 0.8f) }
        strip.wash(f.c2) { x -> 0.20f * ember(x.pow(1f / 1.5f)) }
        var u = 0.004f
        var i = 0
        while (u < 0.998f) {
            val seed = i * 37 + 1201 + f.seed
            val dense = smooth(noise.fractal(u * 17f, 9f) * 2.8f - 0.9f)
            val rare = fraction(seed)
            val hot = rare > 0.965f
            val warm = ember(u) > fraction(seed + 5) * 0.9f + 0.1f || fraction(seed + 6) > 0.95f
            val color = when {
                warm -> mix(f.c2, Color.WHITE, if (hot) 0.55f else fraction(seed + 7) * 0.3f)
                hot -> mix(f.c1, Color.WHITE, 0.85f)
                else -> mix(f.c1, Color.WHITE, fraction(seed + 7).pow(2f) * 0.75f)
            }
            val level = if (hot) 1.5f else (0.12f + 0.75f * dense) * (0.25f + fraction(seed + 8).pow(2f))
            strip.track(warp(u), 1f + fraction(seed + 9).pow(3f) * 4f + if (hot) 2f else 0f, color, level, seed, 1 + i % 4, 0.55f)
            u += (0.0011f + 0.0052f * fraction(seed + 10)) * (1.7f - 1.1f * dense)
            i++
        }
        return strip.develop().also { ink = it }
    }

    private fun ember(u: Float) = max(smooth(1f - abs(u - 0.46f) / 0.05f), smooth(1f - abs(u - 0.80f) / 0.035f))

    fun release() {
        ink = null
        sheets = null
        rim = null
        bokeh.release()
    }

    private companion object {
        const val PI_F = PI.toFloat()
        const val TURN = 2f * PI_F
        const val RADIUS = 1000f
        const val INNER = 0.10f
        const val FLAT = 420f
        const val CURVE = 1250f
        const val EXTRA = 3400f
        const val BANDS = 9
        const val CELLS = 4
        const val ROWS = 60
        const val LIP_COLS = 48
        const val WALL = 74f
        const val WALL_TRACKS = 9
        /** Rows across the lip: up to .5 on the plain, then down the wall, with their opacity. */
        val LIP = floatArrayOf(0f, 0.16f, 0.30f, 0.38f, 0.43f, 0.47f, 0.53f, 0.57f, 0.60f, 0.67f, 0.80f, 1f)
        val LIP_COVER = floatArrayOf(0f, 0.10f, 0.36f, 0.62f, 0.82f, 0.94f, 1f, 1f, 1f, 0.92f, 0.60f, 0f)
        const val DOT_SIZES = 5
        const val DOT_INKS = 3
    }
}
