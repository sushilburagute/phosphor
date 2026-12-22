package dev.sush.phosphor.render

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import dev.sush.phosphor.render.RenderKit.Companion.alpha
import dev.sush.phosphor.render.RenderKit.Companion.mix
import dev.sush.phosphor.render.RenderKit.Companion.smooth
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Fluted glass: a luminous bar and two spheres stand behind a ribbed pane. The scene behind is
 * lit into two small fields, the far bar and the nearer spheres. Every rib is a cylindrical
 * lens, so each pixel column looks along the ray its normal bends, farther aside for farther
 * objects, and separately for red, green and blue. Flutes only bend light sideways, which means
 * field and pane can share rows: a pane pixel costs one horizontal lookup per channel.
 */
internal class GlassScene(private val k: RenderKit) {
    private val pane = ReliefBuffer()
    private var rows = 0

    // Light behind the glass: far r, g, b, then near r, g, b (premultiplied) and coverage.
    private var light = Array(7) { FloatArray(0) }

    // Per pixel column of the pane: where each channel looks, and how the surface treats it.
    private val farAt = Array(3) { FloatArray(MAX_COLS) }
    private val nearAt = Array(3) { FloatArray(MAX_COLS) }
    private val clear = FloatArray(MAX_COLS)
    private val focus = FloatArray(MAX_COLS)
    private val gleam = FloatArray(MAX_COLS)
    private val sheen = FloatArray(MAX_COLS)

    private val seams = FloatArray(MAX_RIBS * 4)
    private val lips = FloatArray(MAX_RIBS * 4)
    private var ribs = 0
    private var seamShader: Shader? = null
    private var lipShader: Shader? = null
    private var shaderKey = 0L

    private val ground = FloatArray(3)
    private val warm = FloatArray(3)
    private val cool = FloatArray(3)
    private val core = FloatArray(3)

    // The bar, as a segment with a radius.
    private var ax = 0f; private var ay = 0f; private var bx = 0f; private var by = 0f
    private var barRadius = 1f
    private var unit = 1f

    /** [lenses] belonged to a retired scene and is ignored. */
    @Suppress("UNUSED_PARAMETER")
    fun draw(canvas: Canvas, f: Frame, lenses: Boolean) {
        split(f.c0, ground); split(f.c1, warm); split(f.c2, cool)
        split(mix(f.c1, Color.WHITE, 0.6f), core)
        val nextRows = (f.h / 20f).toInt().coerceIn(24, 110)
        if (nextRows != rows) {
            rows = nextRows
            light = Array(7) { FloatArray(FIELD * rows) }
        }
        illuminate(f)
        flute(f)
        pane.ensure((280 + 680 * f.detail).toInt().coerceAtMost(MAX_COLS), rows)
        columns(f)
        refract(f)
        k.reset(k.fill)
        pane.draw(canvas, 0f, 0f, 1000f, f.h, k.fill)
        edges(canvas, f)
    }

    // region Light behind the glass

    private fun illuminate(f: Frame) {
        val h = f.h
        val t = f.t * PACE
        val a = f.amount
        unit = min(1f, h / 1200f)
        val lean = 0.05f * sin(t * 0.31f) * a + 0.22f * f.variation(41)
        val slide = 36f * sin(t * 0.43f) * a + 130f * f.variation(43) + f.shiftX(0.5f)
        val lift = f.shiftY(0.5f) + h * 0.012f * sin(t * 0.37f + 1f) * a
        // At rest this slope crosses each launcher row in the gap between two icons.
        ax = -150f + slide; ay = h * (0.298f - lean) + lift
        bx = 840f + slide; by = h * (0.788f + lean * 0.3f) + lift
        barRadius = 38f * unit
        val far0 = light[0]; val far1 = light[1]; val far2 = light[2]
        val dx = bx - ax; val dy = by - ay
        val length2 = dx * dx + dy * dy
        val inv = 1f / sqrt(length2)
        val power = smooth(f.reveal * 1.2f)
        val breath = 1f + 0.05f * sin(t * 0.7f) * a
        for (j in 0 until rows) {
            val y = rowY(j, h)
            // Quiet behind the clock and the dock; the far wall fades there.
            val v = y / h
            val calm = 0.16f + 0.84f * smooth((v - 0.2f) / 0.2f) * (1f - smooth((v - 0.8f) / 0.1f))
            for (i in 0 until FIELD) {
                val x = FIELD_X + i * FIELD_STEP
                val px = x - ax; val py = y - ay
                val along = (px * dx + py * dy) / length2
                val s = along.coerceIn(0f, 1f)
                val ex = px - s * dx; val ey = py - s * dy
                val d = sqrt(ex * ex + ey * ey)
                val side = (px * dy - py * dx) * inv
                val q = d / barRadius
                // A cylinder of light: hottest along its upper flank, dying to an ember underneath,
                // with a soft defocused edge.
                val across = side / barRadius
                val body = 1f - smooth((q - 0.62f) / 0.8f)
                val lit = across - 0.22f
                val hot = exp(-lit * lit * 3.4f) * body
                val near = exp(-d / (125f * unit))
                val wide = exp(-(d * d) / (330f * 330f * unit * unit))
                // The wall behind it catches violet above the bar and a dying ember below.
                val above = smooth(0.5f + side / (150f * unit))
                val violet = (wide * (0.20f + 0.40f * above) + near * 0.16f) * calm * (1f - body)
                val ember = near * 0.26f * calm + body * (0.36f + 0.28f * smooth(0.5f + across * 0.6f)) + hot * 0.18f
                val white = hot * 0.15f
                val o = j * FIELD + i
                far0[o] = (ground[0] * 0.6f + (cool[0] * violet + (warm[0] * ember + core[0] * white) * breath) * power)
                far1[o] = (ground[1] * 0.6f + (cool[1] * violet + (warm[1] * ember + core[1] * white) * breath) * power)
                far2[o] = (ground[2] * 0.6f + (cool[2] * violet + (warm[2] * ember + core[2] * white) * breath) * power)
            }
        }
        for (n in 3..6) light[n].fill(0f)
        // The large sphere floats above the bar, the small one hangs in front and below it.
        ball(f, 690f + 46f * sin(t * 0.29f + 0.6f) * a + 150f * f.variation(47) + f.shiftX(0.85f),
            h * (0.468f + 0.012f * cos(t * 0.41f) * a) + f.shiftY(0.85f), 246f * unit, 24f, power)
        ball(f, 236f + 38f * sin(t * 0.36f + 2.2f) * a + 120f * f.variation(53) + f.shiftX(1.05f),
            h * (0.70f + 0.014f * sin(t * 0.47f) * a) + f.shiftY(1.05f), 118f * unit, 17f, power)
    }

    /** One satin sphere lit by the nearest point of the bar, with a violet rim from the wall. */
    private fun ball(f: Frame, cx: Float, cy: Float, r: Float, blur: Float, power: Float) {
        val dx = bx - ax; val dy = by - ay
        val s = (((cx - ax) * dx + (cy - ay) * dy) / (dx * dx + dy * dy)).coerceIn(0f, 1f)
        var lx = ax + s * dx - cx; var ly = ay + s * dy - cy
        val reach = sqrt(lx * lx + ly * ly).coerceAtLeast(1f)
        // The bar stands a little in front of the sphere's middle, so the lit cap faces us.
        val lift = 0.42f
        val n = 1f / sqrt(1f + lift * lift)
        lx = lx / reach * n; ly = ly / reach * n
        val lz = lift * n
        val near0 = light[3]; val near1 = light[4]; val near2 = light[5]; val cover = light[6]
        val outer = r + blur
        val j0 = ((cy - outer) / f.h * rows - 0.5f).toInt().coerceIn(0, rows - 1)
        val j1 = ((cy + outer) / f.h * rows + 0.5f).toInt().coerceIn(0, rows - 1)
        val i0 = ((cx - outer - FIELD_X) / FIELD_STEP).toInt().coerceIn(0, FIELD - 1)
        val i1 = ((cx + outer - FIELD_X) / FIELD_STEP + 1f).toInt().coerceIn(0, FIELD - 1)
        for (j in j0..j1) {
            val y = rowY(j, f.h) - cy
            for (i in i0..i1) {
                val x = FIELD_X + i * FIELD_STEP - cx
                val d = sqrt(x * x + y * y)
                if (d >= outer) continue
                val a = 1f - smooth((d - r + blur) / (2f * blur))
                val nx = x / r; val ny = y / r
                val nz = sqrt((1f - nx * nx - ny * ny).coerceAtLeast(0f))
                val facing = nx * lx + ny * ly + nz * lz
                val diffuse = smooth((facing + 0.12f) / 1.12f)
                val gloss = facing.coerceAtLeast(0f).let { it * it }.let { it * it }.let { it * it }
                val limb = (1f - nz).let { it * it * it }
                val back = limb * (0.5f - 0.5f * (nx * lx + ny * ly)) * 0.75f
                val sky = (0.10f + 0.12f * (0.5f - 0.5f * ny)) * (1f - 0.75f * diffuse)
                val lit = diffuse * 0.57f + gloss * 0.16f
                val o = j * FIELD + i
                val keep = 1f - a
                near0[o] = near0[o] * keep + a * (ground[0] * 0.5f + (warm[0] * lit + core[0] * gloss * 0.30f + cool[0] * (sky + back)) * power)
                near1[o] = near1[o] * keep + a * (ground[1] * 0.5f + (warm[1] * lit + core[1] * gloss * 0.30f + cool[1] * (sky + back)) * power)
                near2[o] = near2[o] * keep + a * (ground[2] * 0.5f + (warm[2] * lit + core[2] * gloss * 0.30f + cool[2] * (sky + back)) * power)
                cover[o] = cover[o] * keep + a
            }
        }
    }

    // endregion

    // region The pane

    /** Lay out ribs from wide to narrow, as in a pane that turns away toward the right. */
    private fun flute(f: Frame) {
        val shift = f.shiftX(1.35f)
        val spacing = 1f + 1.24f * f.composition
        var x = -96f * spacing + shift
        ribs = 0
        while (x < 1010f && ribs < MAX_RIBS - 1) {
            val u = ((x - shift) / 1000f).coerceIn(0f, 1f)
            seams[ribs * 4] = x
            ribs++
            x += (27f + 57f * (1f - u) * (1f - u)) * spacing
        }
        seams[ribs * 4] = x
    }

    private fun columns(f: Frame) {
        val w = pane.width
        val step = 1000f / w
        // The reflected window sits up and to the left; it slides over a rib as the view moves.
        val view = f.shiftX(1f) / 64f + 0.10f * sin(f.t * PACE * 0.5f) * f.amount
        var rib = 0
        for (c in 0 until w) {
            val x = (c + 0.5f) * step
            while (rib < ribs - 1 && x >= seams[(rib + 1) * 4]) rib++
            val left = seams[rib * 4]
            val width = seams[(rib + 1) * 4] - left
            val u = ((x - left) / width * 2f - 1f).coerceIn(-1f, 1f)
            val slope = u * (0.72f + 0.28f * u * u)
            val depth = 1f - 0.22f * (x / 1000f)
            for (channel in 0..2) {
                // Blue bends more than red. The offset grows with the slope, so fringes widen
                // toward the seams and vanish in the middle of a rib.
                val bend = slope * (1f + DISPERSION * (channel - 1)) * depth
                farAt[channel][c] = column(x - bend * FAR)
                nearAt[channel][c] = column(x - bend * NEAR)
            }
            val edge = abs(u)
            val e2 = edge * edge
            val fresnel = 0.03f + 0.55f * e2 * e2 * e2
            val groove = smooth((1f - edge) * width / 7f)
            clear[c] = (1f - fresnel) * (0.22f + 0.78f * groove) * (1f - 0.16f * u)
            // Cylinders gather light toward the middle of the rib.
            focus[c] = exp(-(u + 0.12f) * (u + 0.12f) * 14f) * 0.26f
            val at = -0.44f + 0.30f * view - 0.10f * (x / 1000f)
            val span = (1.5f / width * 2f).coerceAtLeast(0.045f)
            val g = (u - at) / span
            gleam[c] = exp(-g * g)
            sheen[c] = groove * (0.10f + 0.9f * fresnel) * (0.7f - 0.6f * u)
        }
    }

    private fun column(x: Float) = ((x - FIELD_X) / FIELD_STEP).coerceIn(0f, FIELD - 1.001f)

    private fun refract(f: Frame) {
        val w = pane.width
        val out = pane.pixels
        val cover = light[6]
        val power = 0.3f + 0.7f * smooth(f.reveal)
        val drift = 0.03f * sin(f.t * PACE * 0.33f) * f.amount + f.shiftY(1f) / f.h
        for (j in 0 until rows) {
            val v = rowY(j, f.h) / f.h
            val o = j * FIELD
            // The reflected window is a tall soft patch; the rest of the pane mirrors a dim room.
            val p = (v - 0.45f - drift) / 0.24f
            val window = exp(-p * p) * 66f * power
            val room = (0.20f + 0.16f * exp(-p * p)) * power
            for (c in 0 until w) {
                var argb = 0xFF
                for (channel in 0..2) {
                    val fx = farAt[channel][c]
                    val fi = fx.toInt(); val fu = fx - fi
                    val far = light[channel]
                    val back = far[o + fi] + (far[o + fi + 1] - far[o + fi]) * fu
                    val nx = nearAt[channel][c]
                    val ni = nx.toInt(); val nu = nx - ni
                    val near = light[3 + channel]
                    val front = near[o + ni] + (near[o + ni + 1] - near[o + ni]) * nu
                    val a = cover[o + ni] + (cover[o + ni + 1] - cover[o + ni]) * nu
                    val seen = front + back * (1f - a)
                    // The caustic only shows where there is light to gather.
                    val value = seen * clear[c] * (1f + focus[c] * seen / 150f) +
                        gleam[c] * window * (0.45f + 0.55f * core[channel] / 255f) + sheen[c] * room * cool[channel]
                    argb = (argb shl 8) or Light3.shoulder(value)
                }
                out[j * w + c] = argb
            }
        }
        pane.commit()
    }

    /** Crisp vectors where ribs meet: a dark groove and, right beside it, a lit lip. */
    private fun edges(canvas: Canvas, f: Frame) {
        val h = f.h
        val key = (f.c1.toLong() * 31 + f.c2) * 31 + h.toBits()
        if (key != shaderKey || seamShader == null) {
            shaderKey = key
            val lip = mix(f.c2, mix(f.c1, Color.WHITE, 0.5f), 0.5f)
            seamShader = LinearGradient(0f, 0f, 0f, h, intArrayOf(0x70000000, 0xC8000000.toInt(), 0x90000000.toInt()),
                null, Shader.TileMode.CLAMP)
            lipShader = LinearGradient(0f, 0f, 0f, h, intArrayOf(alpha(lip, 22), alpha(lip, 92), alpha(lip, 120), alpha(lip, 18)),
                floatArrayOf(0f, 0.42f, 0.72f, 1f), Shader.TileMode.CLAMP)
        }
        for (n in 0 until ribs) {
            val x = seams[n * 4]
            seams[n * 4 + 1] = -2f; seams[n * 4 + 2] = x; seams[n * 4 + 3] = h + 2f
            lips[n * 4] = x + 2.4f; lips[n * 4 + 1] = -2f; lips[n * 4 + 2] = x + 2.4f; lips[n * 4 + 3] = h + 2f
        }
        val p = k.stroke
        k.normal(p)
        p.strokeCap = Paint.Cap.BUTT
        p.shader = seamShader
        p.alpha = 255
        p.strokeWidth = 2.6f
        canvas.drawLines(seams, 0, ribs * 4, p)
        p.shader = lipShader
        p.alpha = (255f * (0.25f + 0.75f * smooth(f.reveal))).toInt()
        p.strokeWidth = 1.3f
        canvas.drawLines(lips, 0, ribs * 4, p)
        p.strokeCap = Paint.Cap.ROUND
        k.reset(p)
    }

    // endregion

    private fun rowY(j: Int, h: Float) = (j + 0.5f) * h / rows

    private fun split(color: Int, out: FloatArray) {
        out[0] = Color.red(color).toFloat(); out[1] = Color.green(color).toFloat(); out[2] = Color.blue(color).toFloat()
    }

    fun release() {
        pane.release()
        light = Array(7) { FloatArray(0) }
        rows = 0
        seamShader = null; lipShader = null; shaderKey = 0
    }

    private companion object {
        /** Objects behind glass should drift, never churn, even at the fastest setting. */
        const val PACE = 0.6f
        const val MAX_COLS = 960
        const val MAX_RIBS = 96
        const val FIELD = 144
        const val FIELD_X = -220f
        const val FIELD_STEP = 1440f / (FIELD - 1)
        /** Sideways ray travel at the edge of a rib, for the bar and for the nearer spheres. */
        const val FAR = 118f
        const val NEAR = 58f
        const val DISPERSION = 0.11f
    }
}
