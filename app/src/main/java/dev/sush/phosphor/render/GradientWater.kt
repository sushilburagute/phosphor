package dev.sush.phosphor.render

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Shader
import dev.sush.phosphor.render.RenderKit.Companion.alpha
import dev.sush.phosphor.render.RenderKit.Companion.fraction
import dev.sush.phosphor.render.RenderKit.Companion.mix
import dev.sush.phosphor.render.RenderKit.Companion.smooth
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Low tide: a rolling water surface seen from a low camera at blue hour. The mesh is spaced
 * evenly on screen, so near swells are smooth and far ones cost nothing. Each vertex mixes the
 * sky it mirrors (Fresnel), the light that shines through its crest, and the lit sand below the
 * shallows. A streak texture brushes the surface along the flow, and a second textured mesh
 * lays caustic filaments on the pool.
 */
internal class GradientWater(private val k: RenderKit) {
    private val camera = Camera3()
    private val bokeh = Bokeh()
    private var mesh: Surface3? = null
    private var texture = FloatArray(0)
    private var indices = ShortArray(0)
    private var rowZ = FloatArray(0)

    // Caustics cover only the rows of the pool.
    private var webColors = IntArray(0)
    private var webTexture = FloatArray(0)

    private var streaks: BitmapShader? = null
    private var web: BitmapShader? = null
    private val brushed = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val filaments = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
        xfermode = PorterDuffXfermode(PorterDuff.Mode.ADD)
    }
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
        val rows = (56 + 74 * f.detail).toInt()
        val m = mesh?.takeIf { it.cols == cols && it.rows == rows } ?: build(cols, rows)
        textures()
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
        val poolV = 0.795f - 0.24f * f.composition + 0.005f * sin(t * 0.4f) * a
        val lampX = 0.16f + 0.5f * f.variation(79)
        val webDrift = t * 0.05f
        for (j in 0 until rows) {
            // Denser rows far away, where perspective packs the swells together.
            val q = j / (rows - 1f)
            val y = 3f + (h * 1.05f - horizon) * q * (0.45f + 0.55f * q)
            val z = eyeY * FOCAL / y
            rowZ[j] = z
            val span = if (j == 0) z * 0.2f else rowZ[j - 1] - z
            // A wave fades out before the rows get too coarse to carry it.
            for (w in 0 until WAVES) fade[w] = (1.7f - 4.2f * span / LENGTH[w]).coerceIn(0f, 1f)
            val v = (horizon + y) / h
            val far = smooth((z - 900f) / 5200f)
            val dp = (v - poolV) / (if (v < poolV) 0.060f else 0.052f)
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
                texture[at * 2] = (x * 0.92f + z * 0.38f) * 0.13f / (1f + z / 1800f) + t * 1.6f
                texture[at * 2 + 1] = ln(z) * 460f - x * 0.05f - high * 0.5f + t * 2.2f
                // Filaments are strongest where the pool is shallow and the surface focuses light.
                val focus = pool * lit * (0.35f + 0.65f * rise) * (1f - graze)
                webColors[at] = alpha(webTint, (255f * focus).toInt())
                webTexture[at * 2] = (x + slopeX * 90f) * 0.62f + webDrift * 420f
                webTexture[at * 2 + 1] = (z + slopeZ * 90f) * 0.62f - webDrift * 260f
            }
        }
        m.project(camera)
        if (canvas.supportsVertices()) {
            brushed.shader = streaks
            canvas.drawVertices(Canvas.VertexMode.TRIANGLES, m.screen.size, m.screen, 0, texture, 0,
                m.colors, 0, indices, 0, indices.size, brushed)
            val first = firstRow(poolV - 0.13f, horizon, h).coerceIn(0, rows - 2)
            val last = firstRow(poolV + 0.12f, horizon, h).coerceIn(first + 1, rows - 1)
            val from = first * (cols - 1) * 6
            filaments.shader = web
            canvas.drawVertices(Canvas.VertexMode.TRIANGLES, m.screen.size, m.screen, 0, webTexture, 0,
                webColors, 0, indices, from, (last - first) * (cols - 1) * 6, filaments)
        } else m.draw(canvas, k.fill)
        k.reset(k.fill)
        glints(canvas, f, t, eyeX, eyeY, lampX, poolV, power)
    }

    private fun firstRow(v: Float, horizon: Float, h: Float): Int {
        val z = FOCAL * camera(h) / (v * h - horizon).coerceAtLeast(3f)
        for (j in rowZ.indices) if (rowZ[j] <= z) return j
        return rowZ.size - 1
    }

    private fun camera(h: Float) = 250f + 350f * min(1f, h / 1900f)

    private fun build(cols: Int, rows: Int): Surface3 {
        val m = Surface3(cols, rows)
        mesh = m
        texture = FloatArray(m.count * 2); webTexture = FloatArray(m.count * 2)
        webColors = IntArray(m.count); rowZ = FloatArray(rows)
        indices = ShortArray((cols - 1) * (rows - 1) * 6)
        var n = 0
        for (j in 0 until rows - 1) for (i in 0 until cols - 1) {
            val a = j * cols + i
            indices[n++] = a.toShort(); indices[n++] = (a + 1).toShort(); indices[n++] = (a + cols + 1).toShort()
            indices[n++] = a.toShort(); indices[n++] = (a + cols + 1).toShort(); indices[n++] = (a + cols).toShort()
        }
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

    private var webTint = 0

    private fun colors(f: Frame) {
        split(mix(f.c0, mix(f.c2, f.c1, 0.4f), 0.10f), deep)
        split(f.c1, teal)
        split(mix(f.c2, f.c1, 0.22f), dusk)
        split(mix(mix(f.c2, f.c1, 0.45f), Color.WHITE, 0.5f), pale)
        split(mix(f.c0, mix(f.c2, f.c1, 0.25f), 0.36f), haze)
        webTint = mix(f.c1, Color.WHITE, 0.45f)
    }

    private fun pack(far: Float, trough: Float, mirror: Float, low: Float, lamp: Float, through: Float, shallow: Float, lit: Float): Int {
        var argb = 0xFF
        for (c in 0..2) {
            val reflected = deep[c] * 0.5f + dusk[c] * low * 0.62f + pale[c] * lamp * 0.75f
            val body = deep[c] * trough + teal[c] * (through * 0.50f + shallow * 0.72f) + pale[c] * shallow * shallow * 0.16f
            val water = body * (1f - mirror) + reflected * mirror
            val value = (water + (haze[c] - water) * far * 0.85f) * lit + deep[c] * (1f - lit) * 0.4f
            // The streak texture darkens a little, so lift the light to compensate.
            argb = (argb shl 8) or Light3.shoulder(value * 1.12f)
        }
        return argb
    }

    private fun backdrop(canvas: Canvas, f: Frame, horizon: Float, power: Float) {
        val h = f.h
        val key = ((f.c0.toLong() * 31 + f.c1) * 31 + f.c2) * 31 + h.toBits()
        if (key != skyKey || sky == null) {
            skyKey = key
            val glow = mix(f.c0, mix(f.c2, f.c1, 0.25f), 0.36f)
            sky = LinearGradient(0f, 0f, 0f, h * 0.30f, intArrayOf(f.c0, mix(f.c0, glow, 0.35f), glow),
                floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
        }
        val p = k.fill
        k.reset(p)
        p.shader = sky
        p.alpha = (255f * (0.3f + 0.7f * power)).toInt()
        canvas.drawRect(0f, 0f, 1000f, horizon + 40f, p)
        k.reset(p)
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
            val y = f.h * (0.045f + 0.50f * fraction(s * 13 + 5 + f.seed))
            val z = eyeY * FOCAL / y
            val span = 1200f * z / FOCAL
            var x = (u * span + t * 6f) % span
            x += eyeX * 0.4f - span * 0.5f
            swell(x, z)
            if (high < HEIGHT * 0.12f) continue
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

    // region Textures

    private fun textures() {
        if (streaks != null) return
        streaks = repeat(bakeStreaks())
        web = repeat(bakeWeb())
    }

    private fun repeat(b: Bitmap) = BitmapShader(b, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)

    /** Fine brushed strokes along u. Bundles of strokes share a tone and every stroke fades in and out. */
    private fun bakeStreaks(): Bitmap {
        val pixels = IntArray(STREAK_U * STREAK_V)
        for (j in 0 until STREAK_V) {
            val bundle = noise(j / 24f, STREAK_V / 24, 3) * 0.5f + noise(j / 6f, STREAK_V / 6, 11) * 0.3f + fraction(j * 31 + 7) * 0.2f
            for (i in 0 until STREAK_U) {
                val along = noise(i / 16f + (j / 2) * 0f, STREAK_U / 16, j / 3 * 101 + 17)
                val ink = smooth(bundle * 0.7f + along * 0.5f - 0.1f)
                val v = (178f + 77f * ink).toInt().coerceAtMost(255)
                pixels[j * STREAK_U + i] = Color.rgb(v, v, v)
            }
        }
        return Bitmap.createBitmap(pixels, STREAK_U, STREAK_V, Bitmap.Config.ARGB_8888)
    }

    /** Wrapped value noise along one axis. */
    private fun noise(x: Float, wrap: Int, seed: Int): Float {
        val i = floor(x).toInt()
        val a = fraction((i % wrap) * 157 + seed * 7919)
        val b = fraction(((i + 1) % wrap) * 157 + seed * 7919)
        return a + (b - a) * smooth(x - i)
    }

    /** Caustic web: light gathers on the borders between warped cells, thickest at the corners. */
    private fun bakeWeb(): Bitmap {
        val pixels = IntArray(WEB * WEB)
        val turn = 2f * PI.toFloat() / WEB
        for (j in 0 until WEB) for (i in 0 until WEB) {
            val x = (i + 7f * sin(j * turn * 2f) + 4f * sin((i + j) * turn * 3f)) / WEB * CELLS
            val y = (j + 7f * sin(i * turn * 2f + 1f) + 4f * cos((i - j) * turn * 3f)) / WEB * CELLS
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
            val line = exp(-(second - first) * 11f)
            val knot = exp(-(third - first) * 6f)
            val value = (line * 0.75f + knot * 0.7f).coerceAtMost(1f)
            pixels[j * WEB + i] = alpha(Color.WHITE, (value * value * 255f).toInt())
        }
        return Bitmap.createBitmap(pixels, WEB, WEB, Bitmap.Config.ARGB_8888)
    }

    // endregion

    private fun split(color: Int, out: FloatArray) {
        out[0] = Color.red(color).toFloat(); out[1] = Color.green(color).toFloat(); out[2] = Color.blue(color).toFloat()
    }

    fun release() {
        mesh = null
        texture = FloatArray(0); webTexture = FloatArray(0); webColors = IntArray(0)
        indices = ShortArray(0); rowZ = FloatArray(0)
        streaks = null; web = null; brushed.shader = null; filaments.shader = null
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
        private val TURN = floatArrayOf(0.42f, -0.50f, 0.15f, 0.85f)
        val WAVE_X = FloatArray(WAVES) { 6.2832f / LENGTH[it] * sin(TURN[it]) }
        val WAVE_Z = FloatArray(WAVES) { 6.2832f / LENGTH[it] * cos(TURN[it]) }
        const val STREAK_U = 128
        const val STREAK_V = 480
        const val WEB = 256
        const val CELLS = 6
        const val SPARKS = 420
        const val DISCS = 12
    }
}
