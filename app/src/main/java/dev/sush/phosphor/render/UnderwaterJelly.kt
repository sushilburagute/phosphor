package dev.sush.phosphor.render

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import dev.sush.phosphor.render.RenderKit.Companion.alpha
import dev.sush.phosphor.render.RenderKit.Companion.fraction
import dev.sush.phosphor.render.RenderKit.Companion.mix
import dev.sush.phosphor.render.RenderKit.Companion.smooth
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

/** Where one jelly swims this frame, in artwork units and radians. */
internal class JellyPose {
    var x = 0f; var y = 0f
    var radius = 100f
    /** Lean in the picture plane, and toward (negative) or away from (positive) the viewer. */
    var roll = 0f; var pitch = 0f
    /** Pulse position in cycles, and the slower wave clock of the trailing parts in radians. */
    var beat = 0f; var wave = 0f
    /** Sideways drag on the trailing parts, against the direction of travel. */
    var drag = 0f
    var id = 0
    /** Water between the jelly and the viewer: 0 is clear, 1 has lost all contrast. */
    var fog = 0f
    var glow = 1f
    var near = 0; var deep = 0; var water = 0
}

/**
 * One translucent medusa: a surface of revolution whose profile squeezes and flares, drawn as a
 * far wall, the organs and arms inside it, and a near wall. Vertex alpha carries absorption and
 * vertex color carries emission, so the layers hide and light each other in a single pass.
 */
internal class UnderwaterJelly(private val k: RenderKit) {
    private val bell = Array(2) { Surface3(COLS, ROWS) }
    // The last column of every strand is a gap: hidden, so the mesh skips the water between them.
    private val arms = Surface3(ARMS * ARM_COLS, ARM_ROWS).apply { gaps(this, ARM_COLS) }
    private val threads = Surface3(THREADS * 4, THREAD_ROWS).apply { gaps(this, 4) }
    private val skin = Paint(Paint.ANTI_ALIAS_FLAG)
    private val pen = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
    }
    private val path = Path()
    private val spineX = FloatArray(ARM_ROWS + 1)
    private val spineY = FloatArray(ARM_ROWS + 1)
    private val spineS = FloatArray(ARM_ROWS + 1)
    private val beads = FloatArray(LOBES * 2)

    // Orientation and projection of the jelly being drawn. One unit is its relaxed radius.
    private var sr = 0f; private var cr = 1f; private var sp = 0f; private var cp = 1f
    private var cx = 0f; private var cy = 0f; private var size = 1f
    private var ox = 0f; private var oy = 0f; private var oz = 0f
    private var sx = 0f; private var sy = 0f; private var ss = 1f
    private var beat = 0f
    private var pr = 0f; private var py = 0f

    private fun gaps(mesh: Surface3, every: Int) {
        for (at in 0 until mesh.count) mesh.hidden[at] = at % mesh.cols % every == every - 1
    }

    private fun turn(x: Float, y: Float, z: Float) {
        val up = y * cp - z * sp
        oz = y * sp + z * cp
        ox = x * cr - up * sr
        oy = x * sr + up * cr
    }

    private fun project(x: Float, y: Float, z: Float) {
        ss = EYE / (EYE + z).coerceAtLeast(0.4f) * size
        sx = cx + x * ss
        sy = cy - y * ss
    }

    /** Squeeze at height [v]: a quick stroke and a slow refill, running from the crown to the rim. */
    fun squeeze(phase: Float, v: Float): Float {
        val p = phase - 0.16f * v
        val u = p - kotlin.math.floor(p)
        return if (u < 0.32f) smooth(u / 0.32f) else 1f - smooth((u - 0.32f) / 0.68f)
    }

    /** Profile of the bell from crown (0) to rim (1) into [pr] and [py]. */
    private fun profile(v: Float) {
        val c = squeeze(beat, v)
        val a = v * (1.66f + 0.10f * c)
        val flare = 1f + (0.13f - 0.40f * c) * v * v * v
        pr = Math.pow(sin(a).toDouble().coerceAtLeast(0.0), 0.88).toFloat() * flare * (1f - 0.06f * c)
        py = (0.76f + 0.24f * c) * cos(a) + 0.10f * c
    }

    fun draw(canvas: Canvas, p: JellyPose) {
        sr = sin(p.roll); cr = cos(p.roll); sp = sin(p.pitch); cp = cos(p.pitch)
        cx = p.x; cy = p.y; size = p.radius; beat = p.beat
        wall(canvas, p, 0)
        ribs(canvas, p, 0)
        threads(canvas, p)
        arms(canvas, p)
        organs(canvas, p)
        wall(canvas, p, 1)
        ribs(canvas, p, 1)
        k.reset(skin); k.reset(pen)
    }

    /** Emission [r],[g],[b] over absorption [body] as one source-over color. */
    private fun ink(r: Float, g: Float, b: Float, body: Float): Int {
        val a = max(body, max(r, max(g, b))).coerceIn(0f, 1f)
        if (a < 0.004f) return 0
        val s = 255f / a
        return ((a * 255f).toInt() shl 24) or ((r * s).toInt().coerceIn(0, 255) shl 16) or
            ((g * s).toInt().coerceIn(0, 255) shl 8) or (b * s).toInt().coerceIn(0, 255)
    }

    private fun wall(canvas: Canvas, p: JellyPose, side: Int) {
        val mesh = bell[side]
        val near = side == 1
        val pulse = p.beat - kotlin.math.floor(p.beat)
        val clear = (1f - p.fog) * p.glow
        val nr = Color.red(p.near) / 255f; val ng = Color.green(p.near) / 255f; val nb = Color.blue(p.near) / 255f
        val dr = Color.red(p.deep) / 255f; val dg = Color.green(p.deep) / 255f; val db = Color.blue(p.deep) / 255f
        val wr = Color.red(p.water) / 255f; val wg = Color.green(p.water) / 255f; val wb = Color.blue(p.water) / 255f
        for (j in 0 until ROWS) {
            val v = j / (ROWS - 1f)
            profile(v)
            val r = pr; val y = py
            profile(v + 0.02f)
            var tr = pr - r; var ty = py - y
            val n = 1f / sqrt(tr * tr + ty * ty).coerceAtLeast(1e-5f)
            tr *= n; ty *= n
            val edge = v * v * v * v * v * v
            // The wall is thick jelly at the crown and thins to a bright hem.
            val crown = exp(-v * v * 5f)
            val sweep = exp(-((v - pulse * 1.5f) * 6f).let { it * it })
            for (i in 0 until COLS) {
                val phi = PI.toFloat() * i / (COLS - 1)
                val c = cos(phi); val s = if (near) -sin(phi) else sin(phi)
                val lobe = cos(phi * LOBES + PI.toFloat())
                val rr = r * (1f + 0.025f * lobe * edge)
                turn(rr * c, y - 0.024f * edge * (1f + lobe), rr * s)
                val x0 = ox; val y0 = oy; val z0 = oz
                // Shallow gutters along the canals turn the surface as they pass under the light.
                val gutter = sin(phi * LOBES + PI.toFloat()) * 0.22f * smooth(v * 2.2f)
                val ax = -ty * c - gutter * s * (if (near) -1f else 1f)
                val az = -ty * s + gutter * c * (if (near) -1f else 1f)
                turn(ax, tr, az)
                val m = 1f / sqrt(ox * ox + oy * oy + oz * oz).coerceAtLeast(1e-5f)
                val nx = ox * m; val ny = oy * m; val nz = oz * m
                val at = j * COLS + i
                project(x0, y0, z0)
                mesh.screen[at * 2] = sx; mesh.screen[at * 2 + 1] = sy
                val vx = -x0; val vy = -y0; val vz = -EYE - z0
                val vn = 1f / sqrt(vx * vx + vy * vy + vz * vz)
                val toward = (nx * vx + ny * vy + nz * vz) * vn
                val facing = abs(toward)
                // A tipped bell shows some of its back half from outside, so go by the normal.
                val outer = smooth(toward * 5f + 0.5f)
                val rim = (1f - facing).let { it * it * it }
                val key = max(0f, nx * -0.42f + ny * 0.80f + nz * -0.43f)
                val h = max(0f, nx * -0.30f + ny * 0.62f + nz * -0.72f)
                val gloss = (h * h * h).let { it * it * it }.let { it * it }
                val ripple = 0.5f + 0.5f * lobe
                val skinLight = 0.015f + 0.60f * rim + 0.13f * key * key + 0.03f * crown + 0.07f * ripple * smooth(v * 2f) + 0.12f * sweep
                val insideLight = 0.12f * smooth(v * 1.6f) + 0.36f * rim + 0.04f * crown + 0.10f * ripple * v + 0.12f * sweep
                val light = insideLight + (skinLight - insideLight) * outer
                val white = 0.05f * rim + (0.32f * gloss + 0.24f * rim * rim + 0.10f * edge) * outer
                val body = 0.42f + 0.2f * rim - 0.26f * outer
                val hue = (0.30f + 0.62f * v - 0.35f * key).coerceIn(0f, 1f)
                val veil = p.fog * 0.16f
                mesh.colors[at] = ink(
                    ((nr + (dr - nr) * hue) * light + white) * clear + wr * veil,
                    ((ng + (dg - ng) * hue) * light + white) * clear + wg * veil,
                    ((nb + (db - nb) * hue) * light + white) * clear + wb * veil, body)
            }
        }
        k.normal(skin)
        mesh.draw(canvas, skin)
    }

    /** Radial canals and the hem as crisp lines that follow the same surface. */
    private fun ribs(canvas: Canvas, p: JellyPose, side: Int) {
        val near = side == 1
        val clear = (1f - p.fog) * p.glow
        k.additive(pen, true)
        pen.shader = null
        pen.color = mix(p.near, Color.WHITE, 0.25f)
        pen.strokeWidth = (size * 0.010f).coerceAtLeast(0.7f)
        // Canals surface gradually out of the thick crown: each pass starts farther down.
        for (pass in 0 until 3) {
            val from = 0.32f + 0.15f * pass
            path.rewind()
            for (q in 0 until LOBES / 2) {
                val phi = PI.toFloat() * (q + 0.5f) / (LOBES / 2)
                for (j in 0..RIB_STEPS) {
                    surface(phi, from + (0.99f - from) * j / RIB_STEPS, near)
                    if (j == 0) path.moveTo(sx, sy) else path.lineTo(sx, sy)
                }
            }
            pen.alpha = ((if (near) 34f else 17f) * clear).toInt()
            canvas.drawPath(path, pen)
        }
        path.rewind()
        var n = 0
        for (i in 0..HEM_STEPS) {
            surface(PI.toFloat() * i / HEM_STEPS, 1f, near)
            if (i == 0) path.moveTo(sx, sy) else path.lineTo(sx, sy)
            if (i % (HEM_STEPS / LOBES * 2) == HEM_STEPS / LOBES) { beads[n++] = sx; beads[n++] = sy }
        }
        pen.color = mix(p.near, p.deep, 0.35f)
        pen.alpha = ((if (near) 52f else 26f) * clear).toInt()
        pen.strokeWidth = size * 0.055f
        canvas.drawPath(path, pen)
        pen.color = mix(p.near, Color.WHITE, 0.55f)
        pen.alpha = ((if (near) 205f else 84f) * clear).toInt()
        pen.strokeWidth = (size * 0.013f).coerceAtLeast(0.8f)
        canvas.drawPath(path, pen)
        pen.alpha = ((if (near) 235f else 105f) * clear).toInt()
        pen.strokeWidth = size * if (near) 0.040f else 0.030f
        canvas.drawPoints(beads, 0, n, pen)
    }

    private fun surface(phi: Float, v: Float, near: Boolean) {
        profile(v)
        val edge = v * v * v * v * v * v
        val lobe = cos(phi * LOBES + PI.toFloat())
        val r = pr * (1f + 0.025f * lobe * edge)
        turn(r * cos(phi), py - 0.024f * edge * (1f + lobe), if (near) -r * sin(phi) else r * sin(phi))
        project(ox, oy, oz)
    }

    /** Four horseshoe gonads around a glowing stomach. They light the bell from inside. */
    private fun organs(canvas: Canvas, p: JellyPose) {
        val clear = (1f - p.fog) * p.glow
        val c = squeeze(p.beat, 0.4f)
        turn(0f, 0.34f + 0.14f * c, 0f)
        project(ox, oy, oz)
        val flash = 0.72f + 0.28f * c
        k.glow(canvas, k.glowWhite, sx, sy, ss * 0.40f, ss * 0.30f, (38f * clear * flash).toInt(), RenderKit.Mode.ADD)
        k.additive(pen, true)
        for (o in 0 until 4) {
            val around = o * PI.toFloat() / 2f + 0.5f + p.id
            path.rewind()
            for (i in 0..ORGAN_STEPS) {
                val a = around + (i / ORGAN_STEPS.toFloat() - 0.5f) * 5.2f
                // Pinched toward the stomach, like four petals.
                val out = 0.33f - 0.20f * cos(a - around)
                val x = out * cos(around) - 0.19f * sin(a - around) * sin(around)
                val z = out * sin(around) + 0.19f * sin(a - around) * cos(around)
                turn(x, 0.46f + 0.16f * c - 0.7f * (x * x + z * z), z)
                project(ox, oy, oz)
                if (i == 0) path.moveTo(sx, sy) else path.lineTo(sx, sy)
            }
            // Stacked soft strokes give the tissue a round, glowing cross section.
            for (layer in 0 until 5) {
                pen.color = mix(p.deep, Color.WHITE, 0.09f * layer)
                pen.alpha = ((15f + 8f * layer) * clear * flash).toInt()
                pen.strokeWidth = size * (0.185f - 0.040f * layer)
                canvas.drawPath(path, pen)
            }
        }
    }

    /**
     * A point [u] of the way down a trailing strand of length [len] that starts at (x, y, z) in
     * turned space. It leaves along the bell axis and gives in to drag, and its waves travel down.
     */
    private fun trail(p: JellyPose, x: Float, y: Float, z: Float, len: Float, u: Float, q: Float, loose: Float) {
        val bend = u * u * 0.55f
        val straight = (u - bend) * len
        val hang = bend * len
        val w = p.wave
        val s1 = sin(u * 5.4f - w + q) * 0.30f * u * loose
        val s2 = sin(u * 12.5f - w * 1.7f + q * 2.3f) * 0.075f * u * loose
        val s3 = cos(u * 4.6f - w * 0.8f + q * 1.6f) * 0.34f * u * loose
        ox = x + sr * cp * straight + p.drag * hang + s1 + s2
        oy = y - cr * cp * straight - hang * 0.94f + s2 * 0.4f
        oz = z - sp * straight + s3
        project(ox, oy, oz)
    }

    /** One point more than there are rows, so every row has a direction. */
    private fun spine(p: JellyPose, x: Float, y: Float, z: Float, len: Float, q: Float, loose: Float, rows: Int) {
        for (j in 0..rows) {
            trail(p, x, y, z, len, j / (rows - 1f), q, loose)
            spineX[j] = sx; spineY[j] = sy; spineS[j] = ss
        }
    }

    private fun threads(canvas: Canvas, p: JellyPose) {
        val clear = (1f - p.fog) * p.glow
        val mesh = threads
        val nr = Color.red(p.near) / 255f; val ng = Color.green(p.near) / 255f; val nb = Color.blue(p.near) / 255f
        val dr = Color.red(p.deep) / 255f; val dg = Color.green(p.deep) / 255f; val db = Color.blue(p.deep) / 255f
        val fade = squeeze(p.beat, 1f)
        for (n in 0 until THREADS) {
            val key = p.id * 131 + n * 7
            val phi = 2f * PI.toFloat() * (n + 0.35f * fraction(key)) / THREADS
            surface(if (phi < PI) phi else 2f * PI.toFloat() - phi, 0.985f, phi >= PI)
            val x = ox; val y = oy; val z = oz
            val q = fraction(key + 1) * 6.28f
            val len = (2.1f + 2.5f * fraction(key + 2)) * (1f - 0.08f * fade)
            val thick = 0.0085f + 0.0125f * fraction(key + 3).let { it * it }
            val pace = p.wave * (0.055f + 0.03f * fraction(key + 4)) + fraction(key + 5)
            // Strands on the far side are dimmer: more jelly and water in front of them.
            val near = 0.5f - 0.5f * (z / 1.1f).coerceIn(-1f, 1f)
            spine(p, x, y, z, len, q, 1f, THREAD_ROWS)
            for (j in 0 until THREAD_ROWS) {
                val u = j / (THREAD_ROWS - 1f)
                val ax = spineX[j]; val ay = spineY[j]; val scale = spineS[j]
                val tx = spineX[j + 1] - ax; val ty = spineY[j + 1] - ay
                val m = 1f / sqrt(tx * tx + ty * ty).coerceAtLeast(1e-4f)
                val half = (scale * thick * (1f - 0.78f * u)).coerceAtLeast(0.8f) * 1.7f
                val at = (j * THREADS + n) * 4
                mesh.screen[at * 2] = ax - ty * m * half; mesh.screen[at * 2 + 1] = ay + tx * m * half
                mesh.screen[at * 2 + 2] = ax; mesh.screen[at * 2 + 3] = ay
                mesh.screen[at * 2 + 4] = ax + ty * m * half; mesh.screen[at * 2 + 5] = ay - tx * m * half
                val run = u - (pace - kotlin.math.floor(pace)) * 1.3f + 0.15f
                val pulse = exp(-run * run * 420f)
                val fall = (1f - u) * smooth(u * 9f + 0.25f)
                val light = (0.16f + 0.42f * near) * fall * (0.6f + 0.4f * fraction(key + 6))
                val hue = (0.25f + 0.75f * u).coerceAtMost(1f)
                val spark = pulse * 0.85f * (0.35f + 0.65f * near) * (1f - u * 0.6f)
                mesh.colors[at] = 0; mesh.colors[at + 2] = 0
                mesh.colors[at + 1] = ink(
                    ((nr + (dr - nr) * hue) * (light + spark) + spark * 0.55f) * clear,
                    ((ng + (dg - ng) * hue) * (light + spark) + spark * 0.55f) * clear,
                    ((nb + (db - nb) * hue) * (light + spark) + spark * 0.55f) * clear, 0f)
            }
        }
        k.normal(skin)
        mesh.draw(canvas, skin)
    }

    /** Frilled oral arms: twisting ribbons that are bright along both ruffled edges. */
    private fun arms(canvas: Canvas, p: JellyPose) {
        val clear = (1f - p.fog) * p.glow
        val mesh = arms
        val nr = Color.red(p.near) / 255f; val ng = Color.green(p.near) / 255f; val nb = Color.blue(p.near) / 255f
        val dr = Color.red(p.deep) / 255f; val dg = Color.green(p.deep) / 255f; val db = Color.blue(p.deep) / 255f
        val stride = ARMS * ARM_COLS
        for (n in 0 until ARMS) {
            val key = p.id * 71 + n * 13 + 900
            val around = n * 2f * PI.toFloat() / ARMS + 0.7f + p.id
            turn(0.13f * cos(around), 0.22f, 0.13f * sin(around))
            val x = ox; val y = oy; val z = oz
            val q = fraction(key) * 6.28f + n
            val len = 1.75f + 0.95f * fraction(key + 1)
            val pace = p.wave * 0.07f + fraction(key + 2)
            spine(p, x, y, z, len, q, 0.72f, ARM_ROWS)
            for (j in 0 until ARM_ROWS) {
                val u = j / (ARM_ROWS - 1f)
                val ax = spineX[j]; val ay = spineY[j]; val scale = spineS[j]
                val tx = spineX[j + 1] - ax; val ty = spineY[j + 1] - ay
                val m = 1f / sqrt(tx * tx + ty * ty).coerceAtLeast(1e-4f)
                // The ribbon twists as it hangs, so its width opens and closes toward the viewer.
                val twist = u * 5.5f - p.wave * 0.35f + q
                val open = 0.35f + 0.65f * abs(cos(twist))
                val wide = scale * (0.05f + 0.20f * smooth(u * 4f)) * (1f - u * u * 0.92f) * open
                val run = u - (pace - kotlin.math.floor(pace)) * 1.3f + 0.15f
                val pulse = exp(-run * run * 120f)
                val fall = (1f - smooth((u - 0.45f) / 0.55f)) * (0.35f + 0.65f * smooth(u * 2.6f))
                val at = j * stride + n * ARM_COLS
                for (i in 0 until ARM_COLS) {
                    val e = (i * 2f / (ARM_COLS - 2) - 1f).coerceAtMost(1f)
                    val side = abs(e)
                    // Ruffles grow toward the edges, which are longer than the middle of the ribbon.
                    val frill = (sin(u * 52f - p.wave * 1.2f + q + e * 1.9f) + 0.6f * sin(u * 83f + q * 3f - e * 2.6f)) * side * side * 0.34f
                    val across = wide * (e + frill * 0.55f)
                    val along = wide * frill * 0.35f
                    val o = at + i
                    mesh.screen[o * 2] = ax - ty * m * across + tx * m * along
                    mesh.screen[o * 2 + 1] = ay + tx * m * across + ty * m * along
                    if (side > 0.99f) { mesh.colors[o] = 0; continue }
                    val lip = smooth((side - 0.28f) / 0.35f)
                    val shade = 0.5f + 0.5f * sin(twist + e * 1.3f + frill * 5f)
                    val light = (0.08f + 0.13f * shade + 0.34f * lip * (0.55f + frill * 1.6f).coerceIn(0f, 1f)) * fall
                    val white = (0.14f * lip * shade + 0.30f * pulse * lip) * fall
                    val hue = (0.85f - 0.7f * u - 0.2f * lip).coerceIn(0f, 1f)
                    mesh.colors[o] = ink(
                        ((nr + (dr - nr) * hue) * (light + pulse * 0.25f * fall) + white) * clear,
                        ((ng + (dg - ng) * hue) * (light + pulse * 0.25f * fall) + white) * clear,
                        ((nb + (db - nb) * hue) * (light + pulse * 0.25f * fall) + white) * clear, 0.26f * fall)
                }
            }
        }
        k.normal(skin)
        mesh.draw(canvas, skin)
    }

    private companion object {
        const val COLS = 33
        const val ROWS = 17
        const val LOBES = 16
        const val RIB_STEPS = 9
        const val HEM_STEPS = 96
        const val ORGAN_STEPS = 20
        const val ARMS = 4
        const val ARM_COLS = 10
        const val ARM_ROWS = 84
        const val THREADS = 26
        const val THREAD_ROWS = 34
        /** Viewing distance in bell radii: close enough for the near rim to look nearer. */
        const val EYE = 4.2f
    }
}
