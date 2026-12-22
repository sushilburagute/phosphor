package dev.sush.phosphor.render

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import dev.sush.phosphor.render.RenderKit.Companion.mix
import dev.sush.phosphor.render.RenderKit.Companion.smooth
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Two broad waves roll across the frame, printed in two inks. Both run off its edges, and the
 * near one overlaps the far one and shades it. The light on each wave decides the size of every
 * dot: one ink prints the near wave and the other the far wave, and each also prints the rim
 * light on its neighbor. Core shadows stay black paper.
 */
internal class TextureHalftone {
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val overprint = PorterDuffXfermode(PorterDuff.Mode.SCREEN)
    private val near = Wave()
    private val far = Wave()
    private val dots = Array(2 * SIZES) { FloatArray(128) }
    private val counts = IntArray(2 * SIZES)

    private var lx = 0f; private var ly = 0f; private var lz = 0f
    private var hx = 0f; private var hy = 0f; private var hz = 0f
    // Result of the last [sample]: the tone of each ink and the height toward the viewer.
    private var nearInk = 0f
    private var farInk = 0f
    private var lift = 0f

    fun draw(canvas: Canvas, f: Frame) {
        val t = f.t * f.amount * 0.36f
        near.shape(f.h, 0.500f + 0.05f * f.variation(9), 0.070f, 0.0044f, 0.35f + 5f * f.variation(5) + 0.5f * sin(t * 0.7f) + t * 0.22f, 0.098f, 2.0f, t)
        far.shape(f.h, 0.755f + 0.04f * f.variation(17), 0.052f, 0.0052f, 3.7f + 5f * f.variation(13) + 0.45f * sin(t * 0.6f + 1f) - t * 0.17f, 0.098f, 3.2f, t + 2f)
        // The light stands high on the left and leans with the phone.
        aim(-0.44f + 0.14f * sin(t * 0.9f) + 0.24f * f.offsetX, -0.58f + 0.1f * f.offsetY, -0.66f)
        val step = 15.5f * 2f.pow(1.9f * f.composition) * (f.h / 1300f).coerceIn(0.62f, 1f)
        val reveal = smooth(f.reveal)
        counts.fill(0)
        screen(f, 0, 0.262f, step, reveal)
        screen(f, SIZES, 1.309f, step, reveal)
        for (b in dots.indices) {
            if (counts[b] == 0) continue
            val level = (b % SIZES + 1f) / SIZES
            val tint = if (b < SIZES) f.c1 else f.c2
            ink.color = mix(mix(f.c0, tint, 0.26f + 0.78f * level * sqrt(level)), Color.WHITE, (level - 0.72f) * 0.75f)
            ink.strokeWidth = level * MAX_DOT * step
            ink.xfermode = if (b < SIZES) null else overprint
            canvas.drawPoints(dots[b], 0, counts[b], ink)
        }
        ink.xfermode = null
    }

    private fun aim(x: Float, y: Float, z: Float) {
        val n = 1f / sqrt(x * x + y * y + z * z)
        lx = x * n; ly = y * n; lz = z * n
        // Half vector for a viewer at -z.
        val m = 1f / sqrt(lx * lx + ly * ly + (lz - 1f) * (lz - 1f))
        hx = lx * m; hy = ly * m; hz = (lz - 1f) * m
    }

    private fun sample(x: Float, y: Float) {
        nearInk = 0f; farInk = 0f; lift = 0f
        if (near.at(x, y)) {
            val key = key(near)
            nearInk = key
            farInk = rim(near)
            lift = 0.5f + 0.5f * near.height
        } else if (far.at(x, y)) {
            // The near wave hangs over the far one: dark at the contact, a soft edge farther down.
            val gap = y - near.lip(x + 70f)
            val shadow = smooth((gap + 6f) / (near.reach * 0.62f))
            val contact = 0.25f + 0.75f * smooth(gap / (near.reach * 0.6f))
            farInk = key(far) * shadow * 0.9f
            nearInk = rim(far) * contact
            lift = 0.4f * far.height
        }
    }

    private fun key(w: Wave): Float {
        val facing = max(0f, w.nx * lx + w.ny * ly + w.nz * lz)
        val gloss = max(0f, w.nx * hx + w.ny * hy + w.nz * hz)
        val g4 = gloss * gloss * gloss * gloss; val g16 = g4 * g4 * g4 * g4
        return (0.57f * facing * sqrt(facing) + 0.40f * g16 * g16 + 0.03f) * w.fade
    }

    /** Light from below and behind catches only the rolled lip. */
    private fun rim(w: Wave): Float {
        val under = max(0f, 0.34f * w.nx + 0.90f * w.ny + 0.26f * w.nz)
        return (0.62f * under * under * under + 0.02f) * w.fade
    }

    /** One rotated dot screen. Dots over raised parts spread out and travel farther with the camera. */
    private fun screen(f: Frame, bucket: Int, angle: Float, step: Float, reveal: Float) {
        val ca = cos(angle); val sa = sin(angle)
        val cx = 500f; val cy = f.h * 0.5f
        val reach = ceil(sqrt(cx * cx + cy * cy) * 1.08f / step).toInt()
        for (j in -reach..reach) for (i in -reach..reach) {
            val x = cx + (i * ca - j * sa) * step
            val y = cy + (i * sa + j * ca) * step
            if (x < -60f || x > 1060f || y < 0f || y > f.h) continue
            sample(x, y)
            val level = ((if (bucket == 0) nearInk else farInk) * reveal * SIZES).toInt()
            if (level <= 0) continue
            val slot = bucket + min(SIZES, level) - 1
            var batch = dots[slot]
            val n = counts[slot]
            if (n + 2 > batch.size) { batch = batch.copyOf(batch.size * 2); dots[slot] = batch }
            val spread = 1f + 0.05f * lift
            batch[n] = cx + (x - cx) * spread + f.shiftX(0.5f + 1.3f * lift)
            batch[n + 1] = cy + (y - cy) * spread + f.shiftY(0.5f + 1.3f * lift)
            counts[slot] = n + 2
        }
    }

    fun release() {
        for (i in dots.indices) dots[i] = FloatArray(128)
    }

    /**
     * A sheet that hangs from the dark top of the frame, swells and rolls under at its lower lip.
     * Its cross section is a quarter circle at the lip, then a long slope back into the shadow.
     */
    private class Wave {
        private val lips = FloatArray(COLUMNS)
        private val slopes = FloatArray(COLUMNS)
        private val sizes = FloatArray(COLUMNS)
        private var slope = 1f
        var reach = 1f; private set
        var nx = 0f; private set
        var ny = 0f; private set
        var nz = -1f; private set
        var height = 0f; private set
        var fade = 0f; private set

        fun shape(h: Float, level: Float, swing: Float, pace: Float, phase: Float, size: Float, slope: Float, t: Float) {
            reach = h * size
            this.slope = slope
            for (i in 0 until COLUMNS) {
                val a = x(i) * pace + phase
                val b = a * 1.9f + 1.3f + 0.3f * sin(t * 0.8f)
                lips[i] = h * (level + swing * sin(a) + swing * 0.28f * sin(b))
                slopes[i] = h * pace * swing * (cos(a) + 0.532f * cos(b))
                sizes[i] = reach * (1.05f + 0.38f * sin(a * 0.8f + 2.1f))
            }
        }

        private fun x(i: Int) = -140f + 1280f * i / (COLUMNS - 1)

        private fun column(x: Float) = ((x + 140f) * (COLUMNS - 1) / 1280f).coerceIn(0f, COLUMNS - 1.001f)

        fun lip(x: Float): Float {
            val at = column(x)
            val i = at.toInt()
            return lips[i] + (lips[i + 1] - lips[i]) * (at - i)
        }

        /** True when the wave covers the point; the normal, height and falloff are then set. */
        fun at(x: Float, y: Float): Boolean {
            val at = column(x)
            val i = at.toInt()
            val u = at - i
            val r = sizes[i] + (sizes[i + 1] - sizes[i]) * u
            val s = (lips[i] + (lips[i + 1] - lips[i]) * u - y) / r
            if (s < 0f || s > 1f + slope) return false
            val rise: Float
            if (s < 1f) {
                height = sqrt(max(0.0004f, 1f - (1f - s) * (1f - s)))
                rise = (1f - s) / height
                fade = 1f
            } else {
                val v = (s - 1f) / slope * PI.toFloat()
                height = 0.5f + 0.5f * cos(v)
                rise = -0.5f * PI.toFloat() / slope * sin(v) * 1.35f
                fade = smooth((1f + slope - s) / (slope * 0.72f))
            }
            // Height grows toward the viewer, so the normal leans away from the climb.
            val dy = -rise; val dx = rise * (slopes[i] + (slopes[i + 1] - slopes[i]) * u)
            val n = 1f / sqrt(dx * dx + dy * dy + 1f)
            nx = -dx * n; ny = -dy * n; nz = -n
            return true
        }
    }

    private companion object {
        const val SIZES = 28
        const val COLUMNS = 97

        /** Above 1 the largest dots run into each other. */
        const val MAX_DOT = 1.36f
    }
}
