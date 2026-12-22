package dev.sush.phosphor.render

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import dev.sush.phosphor.render.RenderKit.Companion.alpha
import dev.sush.phosphor.render.RenderKit.Companion.fraction
import dev.sush.phosphor.render.RenderKit.Companion.mix
import dev.sush.phosphor.render.RenderKit.Companion.smooth
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * A ring of light, a bay and a city share one camera that stands on a hill. The horizon is the
 * eye line, so everything above it hangs in the sky and everything below lies on the ground.
 */
internal class OrbitSkyline(private val orbit: OrbitKit) {
    private val k = orbit.k
    private val camera = Camera3()
    private val ring = SkylineRing()
    private val city = SkylineCity(k)
    private val lens = Bokeh()
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG)
    private val blade = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.BUTT }
    private val path = Path()
    // Cool shades first, then the same shades for blades that catch the embers of the low arm.
    private val grass = Array(SHADES * 2) { FloatArray(BLADES * 8) }
    private val filled = IntArray(SHADES * 2)
    private var shaderKey = 0L
    private var shaderHeight = 0f
    private var air: Shader? = null
    private var haze: Shader? = null
    private var hill: Shader? = null

    fun draw(canvas: Canvas, f: Frame) {
        val h = f.h
        val eyeLine = h * EYE_LINE
        val horizon = eyeLine + f.shiftY(.25f)
        // A short screen needs a wider lens to keep the whole hook in view.
        val focal = 1000f * minOf(1f, h / 1900f).pow(.76f)
        camera.set(-f.shiftX(.62f), f.shiftY(.3f), 0f, 0f, 0f, focal, 500f, horizon)
        val glow = .1f + .9f * smooth(f.reveal)
        shaders(f, eyeLine)

        ink.shader = air
        canvas.drawRect(0f, 0f, 1000f, horizon + 4f, ink)
        orbit.stars(canvas, f, 230, 0f, horizon, .1f)
        ring.place(f, focal)
        ring.draw(canvas, k, f, camera, glow)

        // Air near the horizon scatters the light of the low arm.
        val low = f.shiftX(.4f)
        k.glow(canvas, k.glowA, 560f + low, horizon, 720f, h * .055f, (80 * glow).toInt(), RenderKit.Mode.SCREEN)
        k.glow(canvas, k.glowB, 900f + low, horizon - h * .012f, 520f, h * .052f, (150 * glow).toInt(), RenderKit.Mode.SCREEN)
        city.draw(canvas, f, camera, focal, horizon, ring, glow)
        ink.shader = haze
        ink.alpha = (255 * (.35f + .65f * glow)).toInt()
        canvas.save()
        canvas.translate(0f, horizon - eyeLine)
        canvas.drawRect(0f, eyeLine - h * .06f, 1000f, eyeLine + h * .035f, ink)
        canvas.restore()
        ink.alpha = 255
        ink.shader = null
        spray(canvas, f, horizon, glow)
        hills(canvas, f, glow)
    }

    private fun shaders(f: Frame, eyeLine: Float) {
        val key = (f.c0.toLong() * 31 + f.c1) * 31 + f.c2
        if (air != null && key == shaderKey && f.h == shaderHeight) return
        shaderKey = key
        shaderHeight = f.h
        // Most of the sky is left at the ground color, which is close to black on an OLED panel.
        val night = mix(f.c0, Color.BLACK, .5f)
        air = LinearGradient(0f, 0f, 0f, eyeLine,
            intArrayOf(night, night, mix(f.c0, f.c1, .05f), mix(f.c0, f.c1, .17f), mix(f.c0, f.c1, .4f)),
            floatArrayOf(0f, .6f, .78f, .92f, 1f), Shader.TileMode.CLAMP)
        val mist = mix(f.c1, Color.WHITE, .3f)
        haze = LinearGradient(0f, eyeLine - f.h * .06f, 0f, eyeLine + f.h * .035f,
            intArrayOf(alpha(mist, 0), alpha(mist, 34), alpha(mist, 92), alpha(mist, 40), alpha(mist, 0)),
            floatArrayOf(0f, .4f, .63f, .78f, 1f), Shader.TileMode.CLAMP)
        hill = LinearGradient(0f, f.h * .86f, 0f, f.h * .97f,
            mix(f.c0, f.c1, .17f), mix(f.c0, Color.BLACK, .55f), Shader.TileMode.CLAMP)
    }

    /** Beads that have left the ring drift between the lens and the city, far out of focus. */
    private fun spray(canvas: Canvas, f: Frame, horizon: Float, glow: Float) {
        val drift = f.t * f.amount
        val count = (20 + 34 * f.detail).toInt()
        val reach = horizon * .3f
        for (i in 0 until count) {
            val near = fraction(i * 53 + 11 xor f.seed)
            val life = (fraction(i * 31 + 7 xor f.seed) + drift * (.012f + .02f * near)) % 1f
            val x = 1080f - life * (620f + 420f * near) + f.shiftX(1f + near)
            val fall = fraction(i * 17 + 3 xor f.seed)
            val y = horizon - reach * (.86f - .5f * near) * (1f - life * .5f) + reach * (fall - .35f) * 1.1f +
                14f * sin(drift * .6f + i) + f.shiftY(1f + near)
            val opacity = smooth(life * 6f) * smooth((1f - life) * 2.2f) * glow
            val tint = when (i % 5) { 0, 3 -> f.c2; 1 -> mix(f.c2, Color.WHITE, .6f); 2 -> mix(f.c1, Color.WHITE, .55f); else -> f.c1 }
            val size = .55f + near
            lens.draw(canvas, k, i % 5, tint, x, y, 4.6f * size, 1f + near * near * 14f, (255 * opacity).toInt())
        }
    }

    private fun crest(u: Float, h: Float, near: Boolean): Float {
        // On short screens the hill steps back, or it would cover the whole town.
        val low = .045f * (1f - (h / 1900f).coerceAtMost(1f))
        return if (near) h * (low + .872f + .07f * smooth(u * 1.05f + .06f) + .005f * sin(u * 9f + 1f))
        else h * (low + .93f - .022f * smooth((u - .3f) * 1.5f) + .003f * sin(u * 7f))
    }

    private fun hills(canvas: Canvas, f: Frame, glow: Float) {
        val h = f.h
        for (layer in 0..1) {
            val near = layer == 1
            val depth = if (near) 1.65f else 1.1f
            val dx = f.shiftX(depth); val dy = f.shiftY(depth * .5f)
            path.rewind()
            path.moveTo(-20f, h + 60f)
            for (i in 0..52) {
                val x = -20f + i * 20f
                path.lineTo(x, crest((x - dx) / 1000f, h, near) + dy)
            }
            path.lineTo(1020f, h + 60f)
            path.close()
            ink.shader = hill
            canvas.drawPath(path, ink)
            ink.shader = null
            meadow(canvas, f, near, dx, dy, glow)
        }
    }

    /** Blades rise from the crest and down the slope; the ones on the crest catch the ring. */
    private fun meadow(canvas: Canvas, f: Frame, near: Boolean, dx: Float, dy: Float, glow: Float) {
        filled.fill(0)
        val drift = f.t * f.amount
        val total = if (near) BLADES else BLADES / 2
        val count = (total * (.45f + .55f * f.detail)).toInt()
        val fit = minOf(1f, f.h / 1500f).pow(.6f) * if (near) 1f else .42f
        for (i in 0 until count) {
            val slope = fraction(i * 7 + 5).pow(1.5f)
            val u = fraction(i * 13 + if (near) 1 else 401) * 1.16f - .08f
            val x = u * 1000f + dx * (1f + slope * .3f)
            val y = crest(u, f.h, near) + slope * f.h * .06f + dy + 3f
            val gust = sin(u * 7f - drift * 1.1f + slope * 2f) + .45f * sin(u * 23f - drift * 2.3f + i)
            val tall = (17f + 21f * fraction(i * 11 + 9) + 22f * slope) * fit
            val lean = (.6f + .5f * (fraction(i * 5 + 2) - .5f) + .2f * gust * f.amount) * tall
            val shade = ((1f - slope * 1.5f) * 3.1f + fraction(i * 3 + 8) * 1.2f - .5f).toInt().coerceIn(0, SHADES - 1) +
                if (fraction(i * 19 + 3) < (u - .3f) * .95f) SHADES else 0
            val at = filled[shade]
            if (at + 8 > grass[shade].size) continue
            val into = grass[shade]
            val midX = x + lean * .35f; val midY = y - tall * .6f
            into[at] = x; into[at + 1] = y; into[at + 2] = midX; into[at + 3] = midY
            into[at + 4] = midX; into[at + 5] = midY; into[at + 6] = x + lean; into[at + 7] = y - tall
            filled[shade] = at + 8
        }
        blade.strokeWidth = if (near) 1.25f else 1f
        for (shade in 0 until SHADES * 2) {
            val rim = shade % SHADES / (SHADES - 1f)
            val light = if (shade < SHADES) mix(f.c1, Color.WHITE, .15f) else mix(f.c2, Color.WHITE, .12f)
            blade.color = mix(mix(f.c0, Color.BLACK, .3f), light, (.08f + .72f * rim * rim) * (.3f + .7f * glow))
            canvas.drawLines(grass[shade], 0, filled[shade], blade)
        }
    }

    fun release() {
        air = null; haze = null; hill = null
        lens.release()
        city.release()
    }

    private companion object {
        const val EYE_LINE = .714f
        const val BLADES = 2400
        const val SHADES = 5
    }
}

/** The tilted annulus. Tracks are a shaded mesh; beads ride on the same tracks above it. */
internal class SkylineRing {
    private val mesh = Surface3(RADIAL, ANGULAR)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val beads = SparkBatch(BEADS, TINTS * SIZES)
    private val red = FloatArray(RADIAL); private val green = FloatArray(RADIAL); private val blue = FloatArray(RADIAL)
    // The same profile without its fine tracks, as rough water sees it.
    private val broad = FloatArray(RADIAL * 3)
    private val streaks = FloatArray(STREAKS) { fraction(it * 71 + 5) }
    private val tints = IntArray(TINTS)
    private var paletteKey = 0L
    private var ready = false
    // World-space center, and the two in-plane axes of the ellipse.
    private var cx = 0f; private var cy = 0f; private var cz = 0f
    private var ax = 1f; private var ay = 0f
    private var bx = 0f; private var by = 1f; private var bz = 0f

    fun place(f: Frame, focal: Float) {
        val sweep = f.composition
        val wide = (1000f / focal).pow(.62f)
        val tilt = .885f + .16f * sweep + (.05f * f.offsetY + .03f * f.offsetX) * f.amount + .05f * f.variation(311)
        cx = (824f + 460f * sweep + 200f * f.variation(77)) * wide
        cy = 1392f + 150f * sweep
        cz = 2161f
        ax = SIZE * wide; ay = SIZE * (.117f + .12f * sweep)
        bx = SIZE * (-.04f + .1f * f.offsetX * f.amount) * wide
        by = SIZE * sin(tilt); bz = SIZE * cos(tilt)
        profile(f)
    }

    /** Cross section of the ring: ember tracks, a white-hot core with a cold fringe, blue dust. */
    private fun profile(f: Frame) {
        val key = (f.c0.toLong() * 31 + f.c1) * 31 + f.c2
        if (ready && key == paletteKey) return
        paletteKey = key; ready = true
        val ember = mix(f.c2, Color.BLACK, .06f)
        val amber = mix(f.c2, Color.WHITE, .55f)
        val frost = mix(f.c1, Color.WHITE, .5f)
        for (i in 0 until RADIAL) {
            val s = i / (RADIAL - 1f)
            val fine = fraction(i * 7 + 3)
            val broad = fraction(i / 5 * 13 + 1)
            val groove = .22f + .78f * fine * (.5f + .5f * broad)
            val inner = band(s, .02f, .1f, .05f) * .2f * groove
            val coals = (band(s, .1f, .345f, .05f) * 1.05f + band(s, .46f, .67f, .035f) * 1.1f) * groove
            val core = band(s, .375f, .403f, .022f) * (.55f + .75f * fine)
            val fringe = band(s, .34f, .47f, .03f) * (.25f + .75f * fine) * .78f
            val glint = if (fine > .9f) band(s, .16f, .66f, .04f) * .9f else 0f
            val dust = band(s, .71f, .84f, .05f) * .34f * groove * (1.2f - s)
            fun sum(shift: Int): Float {
                fun part(color: Int, amount: Float) = (color ushr shift and 255) * amount
                return part(ember, coals) + part(amber, glint) + part(Color.WHITE, core) +
                    part(frost, fringe) + part(f.c1, inner + dust)
            }
            red[i] = sum(16); green[i] = sum(8); blue[i] = sum(0)
        }
        broad.fill(0f)
        for (i in 0 until RADIAL) for (n in -4..4) {
            val from = (i + n).coerceIn(0, RADIAL - 1)
            broad[i * 3] += red[from] / 9f
            broad[i * 3 + 1] += green[from] / 9f
            broad[i * 3 + 2] += blue[from] / 9f
        }
        tints[0] = Color.WHITE; tints[1] = frost; tints[2] = f.c1; tints[3] = amber; tints[4] = f.c2
    }

    private fun band(s: Float, from: Float, to: Float, soft: Float) =
        smooth((s - from) / soft + .5f) * smooth((to - s) / soft + .5f)

    fun draw(canvas: Canvas, k: RenderKit, f: Frame, camera: Camera3, glow: Float) {
        val turn = f.t * f.amount
        for (j in 0 until ANGULAR) {
            val angle = FROM + SPAN * j / (ANGULAR - 1)
            val c = cos(angle); val s = sin(angle)
            val dx = c * ax + s * bx; val dy = c * ay + s * by; val dz = s * bz
            // Far arcs sink into the air. Close ones come apart into the beads drawn below.
            val far = smooth((c + .55f) * .8f) * smooth(s * 3f)
            val close = smooth(-s * 1.1f) * smooth((c + .75f) * 1.1f)
            // The hook faces the light; the sheet dims as it turns edge-on.
            val strength = glow * (1.08f - .72f * far - .4f * close)
            for (i in 0 until RADIAL) {
                val r = INNER + (OUTER - INNER) * i / (RADIAL - 1)
                val at = j * RADIAL + i
                mesh.px[at] = cx + dx * r; mesh.py[at] = cy + dy * r + bank(r, c, s, turn); mesh.pz[at] = cz + dz * r
                val streak = streak(angle * 2.3f - turn * .5f * r.pow(-1.4f) + fraction(i / 2 * 19) * 40f)
                // On the low arm the outer tracks go first.
                val solid = 1f - close * smooth((i / (RADIAL - 1f) - .42f) * 4.5f) * .9f
                val light = strength * (.42f + .75f * streak) * solid
                mesh.colors[at] = -0x1000000 or (Light3.shoulder(red[i] * light) shl 16) or
                    (Light3.shoulder(green[i] * light) shl 8) or Light3.shoulder(blue[i] * light)
            }
        }
        mesh.project(camera)
        k.additive(paint, true)
        mesh.draw(canvas, paint)
        k.reset(paint)
        beads(canvas, k, f, camera, turn, glow)
    }

    /** The sheet is not flat: it banks into the hook and carries slow swells along the tracks. */
    private fun bank(r: Float, c: Float, s: Float, turn: Float) =
        SIZE * ((r - .74f) * (.2f * smooth(-c) - .1f * smooth(c)) + .011f * sin(r * 21f + c * 4f + s * 3f - turn * .5f))

    private fun streak(at: Float): Float {
        val left = floor(at)
        val u = at - left
        val i = left.toInt()
        val a = streaks[i and STREAKS - 1]
        return a + (streaks[i + 1 and STREAKS - 1] - a) * u * u * (3f - 2f * u)
    }

    private fun beads(canvas: Canvas, k: RenderKit, f: Frame, camera: Camera3, turn: Float, glow: Float) {
        beads.start()
        val count = (BEADS * (.35f + .65f * f.detail)).toInt()
        for (i in 0 until count) {
            val pick = fraction(i * 5 + 1 xor f.seed)
            // Most beads belong to the outer dust, which has no solid tracks under it.
            val s = if (i % 5 < 3) .64f + .52f * pick.pow(1.4f) else .14f + .54f * pick
            val lane = floor(s * LANES) / LANES
            val r = INNER + (OUTER - INNER) * lane
            val u = (fraction(i * 11 + 4 xor f.seed) + turn * .0135f * r.pow(-1.4f) * (.92f + .16f * fraction(i * 3 + 2))) % 1f
            val angle = FROM + SPAN * u
            val c = cos(angle); val sn = sin(angle)
            // The sheet has a little thickness, and frays where it passes the city.
            val fray = smooth(-sn * 1.1f) * smooth((c + .8f) * 1.1f)
            val lift = (fraction(i * 23 + 9) - .5f) * (12f + 210f * fray * (s - .25f).coerceAtLeast(0f))
            if (!camera.project(cx + (c * ax + sn * bx) * r, cy + (c * ay + sn * by) * r + bank(r, c, sn, turn) + lift, cz + sn * bz * r, 80f)) continue
            if (camera.x !in -10f..1010f || camera.y < -10f) continue
            val roll = fraction(i * 29 + 6)
            val tint = when {
                s > .69f -> if (roll < .28f) 0 else if (roll < .52f) 1 else if (roll < .84f) 2 else if (roll < .9f) 3 else 4
                s > .35f && s < .47f -> if (roll < .7f) 0 else 1
                else -> if (roll < .16f) 0 else if (roll < .55f) 3 else 4
            }
            val outer = 1f - smooth((s - .8f) * 2.4f) * .55f
            val twinkle = .75f + .25f * sin(turn * 2.2f + i)
            val size = camera.scale * (1.5f + 3.1f * roll * roll) * (1f + 1.5f * fray) * outer * twinkle
            val level = when { size < .5f -> 0; size < .9f -> 1; size < 1.5f -> 2; size < 2.4f -> 3; size < 3.7f -> 4; size < 5.4f -> 5; else -> 6 }
            beads.add(camera.x, camera.y, tint * SIZES + level)
        }
        beads.sort()
        for (tint in 0 until TINTS) for (level in 0 until SIZES) {
            beads.draw(canvas, tint * SIZES + level, WIDTHS[level], alpha(tints[tint], (glow * ALPHAS[level]).toInt()))
        }
        k.reset(paint)
    }

    /**
     * Light arriving along a ray from the eye, by intersecting it with the plane of the ring.
     * Adds red, green and blue to [into]; the water uses this for true reflections.
     */
    fun gather(rayX: Float, rayY: Float, weight: Float, into: FloatArray) {
        // Plane normal: A x B with A in the picture plane.
        val nx = ay * bz; val ny = -ax * bz; val nz = ax * by - ay * bx
        val facing = rayX * nx + rayY * ny + nz
        if (abs(facing) < 1e-3f) return
        val reach = (cx * nx + cy * ny + cz * nz) / facing
        if (reach <= 0f) return
        val v = (reach - cz) / bz
        val u = (reach * rayX - cx - v * bx) / ax
        val s = (hypot(u, v) - INNER) / (OUTER - INNER)
        if (s <= 0f || s >= .999f) return
        val i = (s * (RADIAL - 1)).toInt()
        for (c in 0..2) into[c] += broad[i * 3 + c] * weight
    }

    private companion object {
        const val RAD = (PI / 180).toFloat()
        const val FROM = 5f * RAD
        const val SPAN = 340f * RAD
        const val SIZE = 1797f
        const val INNER = .488f
        const val OUTER = 1.148f
        const val RADIAL = 176
        const val ANGULAR = 66
        const val BEADS = 7600
        const val LANES = 86f
        const val STREAKS = 256
        const val TINTS = 5
        const val SIZES = 7
        // The largest are out of focus: wide and thin.
        val WIDTHS = floatArrayOf(1.1f, 1.7f, 2.5f, 3.7f, 5.4f, 8.5f, 15f)
        val ALPHAS = intArrayOf(120, 170, 205, 225, 215, 150, 74)
    }
}

/** Points sorted by brush, so thousands of lights cost a handful of draw calls. */
internal class SparkBatch(capacity: Int, private val brushes: Int) {
    private val x = FloatArray(capacity); private val y = FloatArray(capacity)
    private val brush = ShortArray(capacity)
    private val sorted = FloatArray(capacity * 2)
    private val ends = IntArray(brushes + 1)
    private val pen = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private var size = 0

    fun start() { size = 0 }

    fun add(px: Float, py: Float, with: Int) {
        if (size == brush.size) return
        x[size] = px; y[size] = py; brush[size++] = with.toShort()
    }

    /** Group the points by brush. Call once after the last [add]. */
    fun sort() {
        ends.fill(0)
        for (i in 0 until size) ends[brush[i] + 1]++
        for (b in 1..brushes) ends[b] += ends[b - 1]
        // Fill each group from its end, which leaves ends[b + 1] at the start of group b.
        for (i in size - 1 downTo 0) {
            val at = --ends[brush[i] + 1]
            sorted[at * 2] = x[i]; sorted[at * 2 + 1] = y[i]
        }
    }

    /** With a [light] kit the points add up like lamps instead of covering each other. */
    fun draw(canvas: Canvas, with: Int, width: Float, color: Int, light: RenderKit? = null) {
        val from = ends[with + 1]
        val to = if (with + 2 <= brushes) ends[with + 2] else size
        if (to <= from || color ushr 24 == 0) return
        // Squares are cheaper and look the same at a pixel or so.
        pen.strokeCap = if (width < 1.8f) Paint.Cap.SQUARE else Paint.Cap.ROUND
        pen.strokeWidth = width
        pen.color = color
        light?.additive(pen, true)
        canvas.drawPoints(sorted, from * 2, (to - from) * 2, pen)
        light?.normal(pen)
    }
}
