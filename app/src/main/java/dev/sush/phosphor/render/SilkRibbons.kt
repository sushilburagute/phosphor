package dev.sush.phosphor.render

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import dev.sush.phosphor.render.RenderKit.Companion.alpha
import dev.sush.phosphor.render.RenderKit.Companion.fraction
import dev.sush.phosphor.render.RenderKit.Companion.mix
import dev.sush.phosphor.render.RenderKit.Companion.smooth
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Two translucent ribbons wind around one axis that runs from close to the lens into the
 * distance. Each half turn swaps which ribbon is in front, so they are painted in two passes.
 */
internal class SilkRibbons(private val k: RenderKit) {
    private inner class Ribbon {
        val mesh = SilkMesh(COLS, ROWS)
        /** Center line in world units, its half width as seen from the front, and lens blur. */
        val x = FloatArray(ROWS); val y = FloatArray(ROWS); val z = FloatArray(ROWS)
        val span = FloatArray(ROWS)
        val blur = FloatArray(ROWS)
        /** Rows well off the frame, which need no light. */
        val outside = BooleanArray(ROWS)
        val light = FloatArray(COLS * ROWS)
        val face = FloatArray(3); val back = FloatArray(3); val shine = FloatArray(3)
    }

    private val ribbons = arrayOf(Ribbon(), Ribbon())
    private val camera = Camera3()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val pen = Paint(Paint.ANTI_ALIAS_FLAG)
    private val threads = Array(TONES) { FloatArray(THREADS * ROWS * 4) }
    private val used = IntArray(TONES)
    private val haze = FloatArray(3)
    private var eyeX = 0f
    private var eyeY = 0f

    fun draw(canvas: Canvas, f: Frame) {
        val h = f.h
        val unit = sqrt(1000f * h) / 1472f
        val t = f.t * f.amount
        val wake = smooth(f.reveal)
        // Unlit space stays nearly black, so the cloth is the only light in the frame.
        paint.shader = null
        paint.color = mix(f.c0, Color.BLACK, 0.62f)
        canvas.drawRect(0f, 0f, 1000f, h, paint)
        k.glow(canvas, k.glowB, 640f + f.shiftX(0.2f), h * 0.45f, 760f, h * 0.42f, (24 * wake).toInt())

        // The camera slides sideways and keeps looking at the middle of the ribbons.
        eyeX = f.offsetX * -150f; eyeY = f.offsetY * 110f
        camera.set(eyeX, eyeY, -EYE, atan(-eyeX / EYE), atan(eyeY / EYE), EYE, 500f + f.shiftX(0.6f), h * 0.5f + f.shiftY(0.6f))
        val turn = (1.06f + f.variation(501) * 0.4f) * 2f * PI.toFloat()
        val phase = 0.15f + t * 0.13f + f.variation(502) * 5f
        for (r in 0..1) shape(ribbons[r], f, r, unit, t, turn, phase + r * PI.toFloat())
        unpack(mix(f.c0, f.c2, 0.10f), haze)
        for (r in 0..1) shade(ribbons[r], ribbons[1 - r], f, r, unit, wake)

        for (front in 0..1) {
            var from = 0
            while (from < ROWS - 1) {
                val near = nearer(from, turn, phase)
                var to = from + 1
                while (to < ROWS - 1 && nearer(to, turn, phase) == near) to++
                val ribbon = ribbons[if (front == 1) near else 1 - near]
                ribbon.mesh.draw(canvas, paint, from = from, to = to)
                weave(canvas, ribbon, from, to)
                from = to
            }
        }
    }

    private fun nearer(row: Int, turn: Float, phase: Float) = if (cos(row / (ROWS - 1f) * turn + phase) > 0f) 0 else 1

    private fun shape(ribbon: Ribbon, f: Frame, index: Int, unit: Float, t: Float, turn: Float, phase: Float) {
        val s = ribbon.mesh.surface
        val twist = 0.55f + (f.composition + 0.5f) * 1.7f
        for (j in 0 until ROWS) {
            val u = j / (ROWS - 1f)
            // Aim the axis in screen space, then push it out to its real distance.
            val depth = (-520f + 1450f * u) * unit
            val spread = (depth + EYE) / EYE
            val angle = u * turn + phase
            val sway = 188f * unit * (0.80f + 0.45f * u)
            ribbon.x[j] = (-500f + 1800f * u - 500f) * spread + sin(angle) * sway * 0.82f
            ribbon.y[j] = (-0.90f + 0.635f * u + 0.5f) * f.h * spread + sin(angle) * sway * -0.95f
            ribbon.z[j] = depth - cos(angle) * 230f * unit
        }
        var px = -0.4f; var py = 1f; var pz = 0f
        for (j in 0 until ROWS) {
            val u = j / (ROWS - 1f)
            val a = (j - 1).coerceAtLeast(0); val b = (j + 1).coerceAtMost(ROWS - 1)
            var tx = ribbon.x[b] - ribbon.x[a]; var ty = ribbon.y[b] - ribbon.y[a]; var tz = ribbon.z[b] - ribbon.z[a]
            var n = 1f / sqrt(tx * tx + ty * ty + tz * tz)
            tx *= n; ty *= n; tz *= n
            // Carry one direction square to the path from row to row; it never flips over on a bend.
            val lean = px * tx + py * ty + pz * tz
            px -= tx * lean; py -= ty * lean; pz -= tz * lean
            n = 1f / sqrt(px * px + py * py + pz * pz).coerceAtLeast(1e-4f)
            px *= n; py *= n; pz *= n
            val qx = ty * pz - tz * py; val qy = tz * px - tx * pz; val qz = tx * py - ty * px
            val roll = twist * (u * 4.3f + 0.55f * sin(u * 6.1f + t * 0.17f + index * 2f)) + index * 1.25f + t * 0.09f +
                f.variation(510 + index) * 3f
            val c = cos(roll); val d = sin(roll)
            val dx = px * c + qx * d; val dy = py * c + qy * d; val dz = pz * c + qz * d
            val ox = -px * d + qx * c; val oy = -py * d + qy * c; val oz = -pz * d + qz * c
            // Pleats smooth out where the ribbon turns edge-on, so it never folds over itself there.
            val ex = eyeX - ribbon.x[j]; val ey = eyeY - ribbon.y[j]; val ez = -EYE - ribbon.z[j]
            val open = abs(ox * ex + oy * ey + oz * ez) / sqrt(ex * ex + ey * ey + ez * ez)
            val relief = 0.03f + 0.97f * smooth(open * 1.2f - 0.10f)
            val half = (146f + 30f * sin(u * 7f + index * 2.4f + t * 0.11f)) * unit
            for (i in 0 until COLS) {
                val v = ((i - 1) / (COLS - 3f) * 2f - 1f).coerceIn(-1.01f, 1.01f)
                // Pleats follow the length of the cloth and drift slowly across it.
                val pleat = (sin(v * 5.2f + u * 5f - t * 0.33f + index * 1.9f) * 17f +
                    sin(v * 11.5f - u * 9f + t * 0.24f) * 5f + v * v * 26f) * unit * relief
                s.set(i, j, ribbon.x[j] + dx * half * v + ox * pleat, ribbon.y[j] + dy * half * v + oy * pleat,
                    ribbon.z[j] + dz * half * v + oz * pleat)
            }
            ribbon.span[j] = half * sqrt(dx * dx + dy * dy)
            ribbon.blur[j] = smooth((-260f * unit - ribbon.z[j]) / (420f * unit))
        }
        s.normals()
        s.project(camera)
        // Feather the selvedges: a hairline in focus, a wide fade close to the lens.
        for (j in 0 until ROWS) {
            val row = j * COLS
            val a = (j - 1).coerceAtLeast(0) * COLS + COLS / 2; val b = (j + 1).coerceAtMost(ROWS - 1) * COLS + COLS / 2
            var ax = -(s.screen[b * 2 + 1] - s.screen[a * 2 + 1]); var ay = s.screen[b * 2] - s.screen[a * 2]
            val n = 1f / sqrt(ax * ax + ay * ay).coerceAtLeast(1e-3f)
            ax *= n; ay *= n
            val left = row + 1; val right = row + COLS - 2
            val cx = s.screen[(row + COLS / 2) * 2]; val cy = s.screen[(row + COLS / 2) * 2 + 1]
            ribbon.outside[j] = cx < -420f || cx > 1420f || cy < -420f || cy > f.h + 420f
            val width = (s.screen[right * 2] - s.screen[left * 2]) * ax + (s.screen[right * 2 + 1] - s.screen[left * 2 + 1]) * ay
            val reach = 1.6f + (ribbon.blur[j] * 74f).coerceAtMost(abs(width) * 0.6f)
            val soft = if (width > 0f) reach else -reach
            for (e in 0..1) {
                val edge = if (e == 0) left else right
                val out = if (e == 0) row else row + COLS - 1
                val dir = if (e == 0) -soft else soft
                s.screen[out * 2] = s.screen[edge * 2] + ax * dir
                s.screen[out * 2 + 1] = s.screen[edge * 2 + 1] + ay * dir
            }
        }
    }

    private fun shade(ribbon: Ribbon, other: Ribbon, f: Frame, index: Int, unit: Float, wake: Float) {
        val s = ribbon.mesh.surface
        val own = if (index == 0) f.c1 else f.c2
        val across = if (index == 0) f.c2 else f.c1
        unpack(own, ribbon.face)
        unpack(mix(mix(own, across, 0.30f), f.c0, 0.42f), ribbon.back)
        unpack(mix(own, Color.WHITE, 0.58f), ribbon.shine)
        val t = f.t * f.amount
        var lx = -0.42f + 0.30f * sin(t * 0.21f) - f.offsetX * 0.35f
        var ly = 0.74f + f.offsetY * 0.2f; var lz = -0.62f
        val norm = 1f / sqrt(lx * lx + ly * ly + lz * lz)
        lx *= norm; ly *= norm; lz *= norm
        // Sea green carries the scene; periwinkle already reads lighter at the same strength.
        val gain = if (index == 0) 1.28f else 1.06f
        for (j in 0 until ROWS) {
            val fog = 0.62f * smooth((ribbon.z[j] / unit - 150f) / 1000f)
            if (ribbon.outside[j]) { s.colors.fill(0, j * COLS, (j + 1) * COLS); continue }
            val blur = ribbon.blur[j]
            val density = ln(0.36f + 0.2f * blur)
            for (i in 0 until COLS) {
                val at = j * COLS + i
                val nx = s.nx[at]; val ny = s.ny[at]; val nz = s.nz[at]
                // Judge the visible side along the real line of sight, not straight ahead.
                var ex = eyeX - s.px[at]; var ey = eyeY - s.py[at]; var ez = -EYE - s.pz[at]
                val en = 1f / sqrt(ex * ex + ey * ey + ez * ez)
                ex *= en; ey *= en; ez *= en
                val side = nx * ex + ny * ey + nz * ez
                val toward = abs(side)
                // Turn from the back to the face gradually, or tight twists break into triangles.
                val front = smooth(0.5f + side * 3.5f)
                val facing = nx * lx + ny * ly + nz * lz
                val lit = (if (facing > 0f) front else 1f - front) * abs(facing)
                val through = abs(facing) - lit
                val up = if (j == 0) at else at - COLS
                val down = if (j == ROWS - 1) at else at + COLS
                var tx = s.px[down] - s.px[up]; var ty = s.py[down] - s.py[up]; var tz = s.pz[down] - s.pz[up]
                val tn = 1f / sqrt(tx * tx + ty * ty + tz * tz).coerceAtLeast(1e-4f)
                tx *= tn; ty *= tn; tz *= tn
                val hn = 1f / sqrt((lx + ex) * (lx + ex) + (ly + ey) * (ly + ey) + (lz + ez) * (lz + ez))
                val hx = (lx + ex) * hn; val hy = (ly + ey) * hn; val hz = (lz + ez) * hn
                // Silk threads reflect a line of light across the weave.
                val along = hx * tx + hy * ty + hz * tz
                val h = abs(nx * hx + ny * hy + nz * hz).coerceAtMost(1f)
                val sheen = if (h < 0.9f) 0f else exp(-along * along * 7f) * h.pow(84f)
                val grazing = 1f - toward
                val slant = grazing * grazing * grazing
                val dark = shadow(other, s.px[at], s.py[at], s.pz[at], j, lx, ly, unit)
                val body = (0.23f + 0.74f * lit * lit * dark + 0.45f * through + 0.42f * slant) * gain * wake
                val shine = (sheen * 1.15f + slant * slant) * dark * (1f - 0.7f * blur) * (0.5f + 0.5f * front) * wake
                val r = tone((ribbon.back[0] + (ribbon.face[0] - ribbon.back[0]) * front) * body + ribbon.shine[0] * shine, haze[0], fog)
                val g = tone((ribbon.back[1] + (ribbon.face[1] - ribbon.back[1]) * front) * body + ribbon.shine[1] * shine, haze[1], fog)
                val b = tone((ribbon.back[2] + (ribbon.face[2] - ribbon.back[2]) * front) * body + ribbon.shine[2] * shine, haze[2], fog)
                // Light crosses more cloth at a slant, so the weave closes up toward its edges.
                val cover = 1f - exp(density / (0.16f + toward))
                val opacity = if (i == 0 || i == COLS - 1) 0 else (255f * cover * (1f - 0.25f * blur)).toInt()
                s.colors[at] = Color.argb(opacity, r, g, b)
                ribbon.light[at] = (body * 0.8f + shine) * (1f - fog) * (1f - blur * 1.3f).coerceAtLeast(0f)
            }
        }
    }

    /** One where the light arrives, less where [other] passes in front of it. */
    private fun shadow(other: Ribbon, x: Float, y: Float, z: Float, row: Int, lx: Float, ly: Float, unit: Float): Float {
        var most = 0f
        var j = (row - 18).coerceAtLeast(0)
        val end = (row + 18).coerceAtMost(ROWS - 1)
        while (j <= end) {
            val gap = z - other.z[j]
            if (gap > 0f) {
                val dx = x - other.x[j] + lx * gap * 0.55f
                val dy = y - other.y[j] + ly * gap * 0.55f
                val soft = 60f * unit + gap * 0.18f
                // Fade in with the gap, so cloth passing through the same depth never jumps in tone.
                val cover = (1f - (sqrt(dx * dx + dy * dy) - other.span[j]) / soft).coerceAtMost(2f) *
                    smooth(gap / (260f * unit))
                if (cover > most) most = cover
            }
            j += 3
        }
        return 1f - 0.80f * smooth(most * 0.5f)
    }

    /** Fine threads between the mesh columns, grouped into a few brightness steps. */
    private fun weave(canvas: Canvas, ribbon: Ribbon, from: Int, to: Int) {
        val s = ribbon.mesh.surface
        used.fill(0)
        for (n in 0 until THREADS) {
            val place = 1f + (n + 0.2f + 0.6f * fraction(n * 7 + 3)) / THREADS * (COLS - 3f)
            val i = place.toInt()
            val w = place - i
            val weight = 0.25f + 0.85f * fraction(n * 13 + 5)
            for (j in from until to step 2) {
                val a = j * COLS + i
                val b = min(j + 2, to) * COLS + i
                if (ribbon.outside[j]) continue
                val tone = (ribbon.light[a] * weight * 5.5f).toInt().coerceAtMost(TONES) - 1
                if (tone < 0) continue
                val into = threads[tone]
                val at = used[tone]
                into[at] = s.screen[a * 2] + (s.screen[a * 2 + 2] - s.screen[a * 2]) * w
                into[at + 1] = s.screen[a * 2 + 1] + (s.screen[a * 2 + 3] - s.screen[a * 2 + 1]) * w
                into[at + 2] = s.screen[b * 2] + (s.screen[b * 2 + 2] - s.screen[b * 2]) * w
                into[at + 3] = s.screen[b * 2 + 1] + (s.screen[b * 2 + 3] - s.screen[b * 2 + 1]) * w
                used[tone] = at + 4
            }
        }
        k.luminous(pen, true)
        pen.strokeWidth = 0.9f
        for (tone in 0 until TONES) if (used[tone] > 0) {
            val c = ribbon.shine
            pen.color = alpha(Color.rgb((c[0] * 255f).toInt(), (c[1] * 255f).toInt(), (c[2] * 255f).toInt()), 14 + tone * 20)
            canvas.drawLines(threads[tone], 0, used[tone], pen)
        }
        k.normal(pen)
    }

    private fun tone(value: Float, haze: Float, fog: Float) =
        Light3.shoulder((value + (haze - value) * fog) * 255f)

    private fun unpack(color: Int, into: FloatArray) {
        into[0] = Color.red(color) / 255f; into[1] = Color.green(color) / 255f; into[2] = Color.blue(color) / 255f
    }

    private companion object {
        const val EYE = 1500f
        const val COLS = 39
        const val ROWS = 121
        const val THREADS = 48
        const val TONES = 5
    }
}
