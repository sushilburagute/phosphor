package dev.sush.phosphor.render

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import dev.sush.phosphor.render.RenderKit.Companion.fraction
import dev.sush.phosphor.render.RenderKit.Companion.mix
import dev.sush.phosphor.render.RenderKit.Companion.smooth
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Low tide: a rolling water surface seen from a low camera at blue hour. The mesh is spaced
 * evenly on screen, so near swells are smooth and far ones cost nothing. Each vertex mixes the
 * sky it mirrors (Fresnel), the light that shines through its crest, and the lit sand below the
 * shallows. Caustic filaments, brushed streaks and glints all lie on the same surface, so they
 * bend with the swells and vanish behind crests.
 */
internal class GradientWater(private val k: RenderKit) {
    private val camera = Camera3()
    private val bokeh = Bokeh()
    private var mesh: Surface3? = null
    private var rowZ = FloatArray(0)

    // Line segments sorted by brightness, so each level is one batched draw.
    private val lines = Array(LEVELS) { FloatArray(SEGMENTS * 4) }
    private val used = IntArray(LEVELS)
    private val joint = FloatArray(2)

    // Caustics: a baked net of light, and per vertex where to look it up and how bright it is.
    private val glowing = ReliefBuffer()
    private var net: FloatArray? = null
    private var netU = FloatArray(0)
    private var netV = FloatArray(0)
    private var netK = FloatArray(0)

    private var sky: Shader? = null
    private var skyKey = 0L

    private val deep = FloatArray(3)
    private val teal = FloatArray(3)
    private val dusk = FloatArray(3)
    private val pale = FloatArray(3)
    private val haze = FloatArray(3)

    // The swell: height and slope of the last [swell] call.
    private var high = 0f
    private var slopeX = 0f
    private var slopeZ = 0f
    private val fade = FloatArray(WAVES)
    private val phase = FloatArray(WAVES)

    private val sparks = FloatArray(SPARKS * 2)
    private val glare = FloatArray(SPARKS * 2)

    fun draw(canvas: Canvas, f: Frame) {
        val h = f.h
        val cols = (34 + 38 * f.detail).toInt()
        val rows = (84 + 46 * f.detail).toInt()
        val m = mesh?.takeIf { it.cols == cols && it.rows == rows } ?: build(cols, rows)
        val t = f.t * PACE
        val a = f.amount
        val power = smooth(f.reveal * 1.2f)
        val horizon = h * 0.285f + f.shiftY(0.25f)
        val eyeY = 250f + 350f * min(1f, h / 1900f)
        val eyeX = f.shiftX(2.4f) + 900f * f.variation(71)
        camera.set(eyeX, eyeY, 0f, 0f, 0f, FOCAL, 500f, horizon)

        colors(f)
        backdrop(canvas, f, horizon, power)

        for (w in 0 until WAVES) phase[w] = t * WAVE_SPEED[w] * (0.35f + a) + 6.28f * f.variation(83 + w)
        val poolV = 0.806f - 0.24f * f.composition + 0.005f * sin(t * 0.4f) * a
        val lampX = 0.16f + 0.5f * f.variation(79)
        for (j in 0 until rows) {
            // Denser rows far away, where perspective packs the swells together.
            val q = j / (rows - 1f)
            val y = 3f + (h * 1.14f - horizon) * q * (0.45f + 0.55f * q)
            val z = eyeY * FOCAL / y
            rowZ[j] = z
            val span = if (j == 0) z * 0.2f else rowZ[j - 1] - z
            // A wave fades out before the rows get too coarse to carry it.
            for (w in 0 until WAVES) fade[w] = (1.7f - 4.2f * span / LENGTH[w]).coerceIn(0f, 1f)
            val v = (horizon + y) / h
            val far = smooth((z - 900f) / 5200f)
            val dp = (v - poolV) / (if (v < poolV) 0.050f else 0.046f)
            val pool = exp(-dp * dp)
            val dock = 1f - smooth((v - 0.845f) / 0.05f) * 0.72f
            for (i in 0 until cols) {
                val x = eyeX + (i / (cols - 1f) * 1160f - 580f) * z / FOCAL
                swell(x, z)
                m.set(i, j, x, high, z)
                val at = j * cols + i
                val n = 1f / sqrt(slopeX * slopeX + 1f + slopeZ * slopeZ)
                val nx = -slopeX * n; val ny = n; val nz = -slopeZ * n
                // Toward the eye.
                var vx = eyeX - x; var vy = eyeY - high; var vz = -z
                val inv = 1f / sqrt(vx * vx + vy * vy + vz * vz)
                vx *= inv; vy *= inv; vz *= inv
                val facing = max(0f, nx * vx + ny * vy + nz * vz)
                val graze = (1f - facing).let { it * it }.let { it * it } * (1f - facing)
                val mirror = 0.04f + 0.80f * graze
                val rx = 2f * facing * nx - vx; val ry = 2f * facing * ny - vy
                // The sky is brightest low down, around the last light on the horizon.
                val low = exp(-max(0f, ry) * 4.2f)
                val aside = (rx - lampX) * 2.4f
                val lamp = low * exp(-aside * aside)
                val rise = smooth((high / HEIGHT + 0.15f) / 1.1f)
                // Backlight comes through the thin upper face that leans toward the viewer.
                val lean = smooth(slopeZ * 2.4f + 0.10f)
                val through = rise * rise * (0.25f + 0.75f * lean) * (1f - far)
                val edge = 0.75f + 0.25f * sin(x * 0.006f + z * 0.004f)
                val shallow = pool * edge * (0.45f + 0.55f * smooth(0.5f + high / HEIGHT * 0.6f))
                val trough = 0.62f + 0.38f * smooth((high / HEIGHT + 1f) / 1.2f)
                val lit = power * dock
                m.colors[at] = pack(far, trough, mirror, low, lamp, through, shallow, lit)
                // The slope of the surface shifts the net, and raised water focuses it.
                netU[at] = (x + slopeX * 90f) * 0.62f + t * 21f
                netV[at] = (z + slopeZ * 90f) * 0.62f - t * 13f
                netK[at] = pool * lit * (0.35f + 0.65f * rise) * (1f - graze)
            }
        }
        m.project(camera)
        m.draw(canvas, k.fill)
        filaments(canvas, f, m, poolV)
        k.reset(k.fill)
        brush(canvas, f, t, eyeX, eyeY, power)
        glints(canvas, f, t, eyeX, eyeY, lampX, poolV, power)
    }

    private fun build(cols: Int, rows: Int): Surface3 {
        val m = Surface3(cols, rows)
        mesh = m
        rowZ = FloatArray(rows)
        netU = FloatArray(m.count); netV = FloatArray(m.count); netK = FloatArray(m.count)
        return m
    }

    /** Peaked swells: squaring a raised sine sharpens the crests and flattens the troughs. */
    private fun swell(x: Float, z: Float) {
        high = 0f; slopeX = 0f; slopeZ = 0f
        val bend = 0.5f * sin(x * 0.0021f + z * 0.0013f)
        for (w in 0 until WAVES) {
            if (fade[w] <= 0f) continue
            val kx = WAVE_X[w]; val kz = WAVE_Z[w]
            val p = x * kx + z * kz + phase[w] + bend * (1f - w * 0.2f)
            val s = 0.5f + 0.5f * sin(p)
            val c = cos(p)
            val size = SIZE[w] * fade[w]
            high += size * (2f * s * s - 0.75f)
            val d = size * 2f * s * c
            slopeX += d * kx; slopeZ += d * kz
        }
    }

    private fun colors(f: Frame) {
        split(mix(f.c0, mix(f.c2, f.c1, 0.4f), 0.10f), deep)
        split(f.c1, teal)
        split(mix(f.c2, f.c1, 0.22f), dusk)
        split(mix(mix(f.c2, f.c1, 0.45f), Color.WHITE, 0.5f), pale)
        split(mix(f.c0, mix(f.c2, f.c1, 0.25f), 0.36f), haze)
    }

    private fun pack(far: Float, trough: Float, mirror: Float, low: Float, lamp: Float, through: Float, shallow: Float, lit: Float): Int {
        var argb = 0xFF
        for (c in 0..2) {
            val reflected = deep[c] * 0.5f + dusk[c] * low * 0.62f + pale[c] * lamp * 0.75f
            val body = deep[c] * trough + teal[c] * (through * 0.50f + shallow * 0.72f) + pale[c] * shallow * shallow * 0.16f
            val water = body * (1f - mirror) + reflected * mirror
            val value = (water + (haze[c] - water) * far) * lit + deep[c] * (1f - lit) * 0.4f
            argb = (argb shl 8) or Light3.shoulder(value)
        }
        return argb
    }

    private fun backdrop(canvas: Canvas, f: Frame, horizon: Float, power: Float) {
        val h = f.h
        val key = ((f.c0.toLong() * 31 + f.c1) * 31 + f.c2) * 31 + h.toBits()
        if (key != skyKey || sky == null) {
            skyKey = key
            val glow = mix(f.c0, mix(f.c2, f.c1, 0.25f), 0.36f)
            sky = LinearGradient(0f, 0f, 0f, h * 0.30f, intArrayOf(mix(f.c0, Color.BLACK, 0.6f), mix(f.c0, glow, 0.12f), glow),
                floatArrayOf(0f, 0.6f, 1f), Shader.TileMode.CLAMP)
        }
        val p = k.fill
        k.reset(p)
        p.shader = sky
        p.alpha = (255f * (0.3f + 0.7f * power)).toInt()
        canvas.drawRect(0f, 0f, 1000f, horizon + 40f, p)
        k.reset(p)
    }

    /** False when a nearer swell stands between a surface point and the eye. */
    private fun seen(x: Float, y: Float, z: Float, eyeX: Float, eyeY: Float): Boolean {
        for (n in 1..3) {
            val q = 1f - n * 60f / z.coerceAtLeast(240f)
            swell(eyeX + (x - eyeX) * q, z * q)
            if (high > eyeY + (y - eyeY) * q + 2f) return false
        }
        return true
    }

    /** Fine strokes along the crests, like the grain of brushed silk, bright where water mirrors the sky. */
    private fun brush(canvas: Canvas, f: Frame, t: Float, eyeX: Float, eyeY: Float, power: Float) {
        for (w in 0 until WAVES) fade[w] = if (w < 3) 1f else 0f
        used.fill(0)
        val count = (STREAKS * (0.4f + 0.6f * f.detail)).toInt()
        for (s in 0 until count) {
            val u = fraction(s * 11 + 71 + f.seed); val w = fraction(s * 19 + 37 + f.seed)
            val y = f.h * (0.085f + 0.55f * w * (0.4f + 0.6f * w))
            val z = eyeY * FOCAL / y
            val scale = z / FOCAL
            val span = 1500f * scale
            var x = (u * span + t * (5f + 9f * fraction(s * 3 + 9))) % span
            x += eyeX * 0.6f - span * 0.5f
            swell(x, z)
            if (!seen(x, high, z, eyeX, eyeY)) continue
            val length = (70f + 190f * fraction(s * 23 + 1)) * scale
            for (n in 0..STEPS) {
                val q = n / STEPS.toFloat() - 0.5f
                val px = x + q * length; val pz = z - q * length * 0.30f
                swell(px, pz)
                val vy = eyeY - high; val vx = eyeX - px
                val inv = 1f / sqrt((vx * vx + vy * vy + pz * pz) * (slopeX * slopeX + 1f + slopeZ * slopeZ))
                val facing = (-slopeX * vx + vy + slopeZ * pz) * inv
                if (!camera.project(px, high + 0.5f, pz)) break
                val x1 = camera.x; val y1 = camera.y
                if (n > 0 && facing > 0.03f) {
                    val graze = (1f - facing) * (1f - facing)
                    val taper = 1f - 4f * q * q
                    val lit = (graze * 0.75f + 0.45f * smooth(high / HEIGHT)) * (0.25f + 0.75f * taper) * (0.5f + 0.5f * u)
                    segment((lit * LEVELS).toInt(), joint[0], joint[1], x1, y1)
                }
                joint[0] = x1; joint[1] = y1
            }
        }
        val p = k.stroke
        k.additive(p, true)
        val tint = mix(mix(f.c2, f.c1, 0.4f), Color.WHITE, 0.35f)
        for (level in 0 until LEVELS) {
            if (used[level] == 0) continue
            p.color = tint
            p.alpha = ((10f + 21f * level) * power).toInt()
            p.strokeWidth = 1.2f + 0.14f * level
            canvas.drawLines(lines[level], 0, used[level] * 4, p)
        }
        k.reset(p)
    }

    private fun segment(level: Int, x0: Float, y0: Float, x1: Float, y1: Float) {
        val at = level.coerceIn(0, LEVELS - 1)
        if (used[at] >= SEGMENTS) return
        val into = lines[at]; val o = used[at]++ * 4
        into[o] = x0; into[o + 1] = y0; into[o + 2] = x1; into[o + 3] = y1
    }

    /**
     * Caustics on the sand. Every buffer column walks down the projected mesh from far to near,
     * so the filaments bend with the surface and nearer crests paint over what they hide.
     */
    private fun filaments(canvas: Canvas, f: Frame, m: Surface3, poolV: Float) {
        val texture = net ?: bakeNet().also { net = it }
        val top = f.h * (poolV - 0.16f); val bottom = f.h * (poolV + 0.13f)
        val w = (100 + 150 * f.detail).toInt()
        val cell = 1000f / w
        val rows = ((bottom - top) / cell).toInt().coerceAtLeast(8)
        glowing.ensure(w, rows)
        val out = glowing.pixels
        out.fill(0)
        val tint = mix(f.c1, Color.WHITE, 0.42f)
        for (c in 0 until w) {
            val place = (((c + 0.5f) * cell + 80f) / 1160f * (m.cols - 1)).coerceIn(0f, m.cols - 1.001f)
            val i = place.toInt(); val mix = place - i
            var y0 = 0f; var u0 = 0f; var v0 = 0f; var k0 = 0f
            for (j in 0 until m.rows) {
                val at = j * m.cols + i
                fun lerp(a: FloatArray) = a[at] + (a[at + 1] - a[at]) * mix
                val y1 = (m.screen[at * 2 + 1] + (m.screen[at * 2 + 3] - m.screen[at * 2 + 1]) * mix - top) / cell
                val u1 = lerp(netU); val v1 = lerp(netV); val k1 = lerp(netK)
                if (j > 0 && y1 > y0 && y1 >= 0f && y0 < rows) {
                    val from = (y0 + 0.5f).toInt().coerceAtLeast(0)
                    val to = (y1 + 0.5f).toInt().coerceAtMost(rows)
                    val step = 1f / (y1 - y0)
                    for (y in from until to) {
                        val q = (y + 0.5f - y0) * step
                        val power = k0 + (k1 - k0) * q
                        out[y * w + c] = if (power < 0.01f) 0 else
                            RenderKit.alpha(tint, (power * texel(texture, u0 + (u1 - u0) * q, v0 + (v1 - v0) * q)).toInt())
                    }
                }
                y0 = y1; u0 = u1; v0 = v1; k0 = k1
            }
        }
        glowing.commit()
        k.additive(k.fill, true)
        glowing.draw(canvas, 0f, top, 1000f, top + rows * cell, k.fill)
        k.reset(k.fill)
    }

    private fun texel(texture: FloatArray, u: Float, v: Float): Float {
        val fu = floor(u); val fv = floor(v)
        val a = u - fu; val b = v - fv
        val i = fu.toInt() and NET - 1; val j = fv.toInt() and NET - 1
        val i1 = i + 1 and NET - 1; val j1 = (j + 1 and NET - 1) * NET
        val row = j * NET
        val top = texture[row + i] + (texture[row + i1] - texture[row + i]) * a
        val low = texture[j1 + i] + (texture[j1 + i1] - texture[j1 + i]) * a
        return top + (low - top) * b
    }

    /** Light gathers on the borders between warped cells, thickest at the corners. Tiles, 0..255. */
    private fun bakeNet(): FloatArray {
        val turn = 6.2832f / NET
        return FloatArray(NET * NET) { n ->
            val i = n % NET; val j = n / NET
            val x = (i + 7f * sin(j * turn * 2f) + 4f * sin((i + j) * turn * 3f)) / NET * CELLS
            val y = (j + 7f * sin(i * turn * 2f + 1f) + 4f * cos((i - j) * turn * 3f)) / NET * CELLS
            var first = 9f; var second = 9f; var third = 9f
            val cx = floor(x).toInt(); val cy = floor(y).toInt()
            for (v in cy - 1..cy + 1) for (u in cx - 1..cx + 1) {
                val id = Math.floorMod(v, CELLS) * CELLS + Math.floorMod(u, CELLS)
                val dx = u + 0.1f + 0.8f * fraction(id * 3 + 401) - x
                val dy = v + 0.1f + 0.8f * fraction(id * 5 + 809) - y
                val d = sqrt(dx * dx + dy * dy)
                if (d < first) { third = second; second = first; first = d }
                else if (d < second) { third = second; second = d }
                else if (d < third) third = d
            }
            val value = (exp(-(second - first) * 10f) * 0.75f + exp(-(third - first) * 6f) * 0.7f).coerceAtMost(1f)
            value * value * 255f
        }
    }

    /** Sparks ride the crests: pin-sharp in the middle distance, wide discs near the lens. */
    private fun glints(canvas: Canvas, f: Frame, t: Float, eyeX: Float, eyeY: Float, lampX: Float, poolV: Float, power: Float) {
        for (w in 0 until WAVES) fade[w] = if (w < 3) 1f else 0f
        var n = 0
        var g = 0
        val count = (SPARKS * (0.45f + 0.55f * f.detail)).toInt()
        for (s in 0 until count) {
            val u = fraction(s * 7 + 11 + f.seed)
            // Spread over screen height rather than distance, so the far field is not a solid line.
            val y = f.h * (0.09f + 0.46f * fraction(s * 13 + 5 + f.seed))
            val z = eyeY * FOCAL / y
            val span = 1200f * z / FOCAL
            var x = (u * span + t * 6f) % span
            x += eyeX * 0.4f - span * 0.5f
            swell(x, z)
            if (high < HEIGHT * 0.12f || !seen(x, high, z, eyeX, eyeY)) continue
            swell(x, z)
            val flicker = sin(t * (1.6f + 2.4f * u) + s * 2.4f)
            if (flicker < 0.1f) continue
            if (!camera.project(x, high + 1f, z)) continue
            val aside = (camera.x - 500f - lampX * 700f) / 420f
            val v = camera.y / f.h
            val near = (v - poolV) / 0.09f
            val chance = max(exp(-aside * aside) * 0.8f, exp(-near * near))
            if (fraction(s * 29 + 3) > chance) continue
            if (n < SPARKS && flicker < 0.75f) { sparks[n * 2] = camera.x; sparks[n * 2 + 1] = camera.y; n++ }
            else if (g < SPARKS) { glare[g * 2] = camera.x; glare[g * 2 + 1] = camera.y; g++ }
        }
        val p = k.dots
        k.additive(p, true)
        p.color = mix(f.c1, Color.WHITE, 0.55f)
        p.alpha = (120f * power).toInt()
        p.strokeWidth = 2.6f
        canvas.drawPoints(sparks, 0, n * 2, p)
        p.color = mix(f.c1, Color.WHITE, 0.8f)
        p.alpha = (215f * power).toInt()
        p.strokeWidth = 3.6f
        canvas.drawPoints(glare, 0, g * 2, p)
        k.reset(p)
        for (s in 0 until DISCS) {
            val u = fraction(s * 17 + 211 + f.seed); val w = fraction(s * 23 + 307 + f.seed)
            val x = ((u * 1160f + t * (9f + 14f * w)) % 1160f) - 80f - f.shiftX(1.6f + w)
            val y = f.h * (poolV + 0.012f + 0.052f * w) + 14f * sin(t * 0.7f + s) - f.shiftY(1.4f)
            val beat = smooth(0.5f + 0.5f * sin(t * (0.7f + 0.8f * u) + s * 1.9f))
            bokeh.draw(canvas, k, s and 1, if (s and 1 == 0) mix(f.c1, Color.WHITE, 0.45f) else mix(f.c2, Color.WHITE, 0.45f),
                x, y, 7f, 9f + 20f * w, (330f * beat * power).toInt())
        }
    }

    private fun split(color: Int, out: FloatArray) {
        out[0] = Color.red(color).toFloat(); out[1] = Color.green(color).toFloat(); out[2] = Color.blue(color).toFloat()
    }

    fun release() {
        mesh = null
        rowZ = FloatArray(0); netU = FloatArray(0); netV = FloatArray(0); netK = FloatArray(0)
        net = null
        glowing.release()
        sky = null; skyKey = 0
        bokeh.release()
    }

    private companion object {
        const val PACE = 0.6f
        const val FOCAL = 1000f
        const val WAVES = 4
        /** Height of a typical crest. */
        const val HEIGHT = 62f
        val LENGTH = floatArrayOf(640f, 350f, 165f, 82f)
        val SIZE = floatArrayOf(44f, 15f, 4.6f, 1.6f)
        val WAVE_SPEED = floatArrayOf(0.85f, 1.15f, 1.7f, 2.4f)
        val TURN = floatArrayOf(0.42f, -0.50f, 0.15f, 0.85f)
        val WAVE_X = FloatArray(WAVES) { 6.2832f / LENGTH[it] * sin(TURN[it]) }
        val WAVE_Z = FloatArray(WAVES) { 6.2832f / LENGTH[it] * cos(TURN[it]) }
        const val LEVELS = 6
        const val SEGMENTS = 1400
        const val STREAKS = 620
        const val STEPS = 6
        const val NET = 256
        const val CELLS = 6
        const val SPARKS = 420
        const val DISCS = 12
    }
}
