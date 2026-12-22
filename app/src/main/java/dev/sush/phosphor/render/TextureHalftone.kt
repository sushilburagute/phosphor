package dev.sush.phosphor.render

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import dev.sush.phosphor.render.RenderKit.Companion.mix
import dev.sush.phosphor.render.RenderKit.Companion.smooth
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * A ring rolling behind a ball, printed in two inks. A small ray-marched light field decides the
 * size of every dot: one ink prints the key light, the other prints the rim light, and the core
 * shadow between them stays black paper. Coordinates here are x right, y down, z away.
 */
internal class TextureHalftone {
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val overprint = PorterDuffXfermode(PorterDuff.Mode.SCREEN)
    private var cols = 0
    private var rows = 0
    private var key = FloatArray(0)
    private var rim = FloatArray(0)
    private var lift = FloatArray(0)
    private val dots = Array(2 * SIZES) { FloatArray(128) }
    private val counts = IntArray(2 * SIZES)

    // The two forms, set once per frame.
    private var ballX = 0f; private var ballY = 0f; private var ballZ = 0f; private var ballR = 0f
    private var ringX = 0f; private var ringY = 0f; private var ringZ = 0f; private var ringR = 0f; private var tube = 0f
    private var axisX = 0f; private var axisY = 0f; private var axisZ = 0f
    private var hitBall = false

    fun draw(canvas: Canvas, f: Frame) {
        cols = COLS
        rows = ceil(COLS * f.h / 1000f).toInt().coerceIn(30, 220) + 1
        if (key.size != cols * rows) {
            key = FloatArray(cols * rows); rim = FloatArray(cols * rows); lift = FloatArray(cols * rows)
        }
        pose(f)
        light(f)
        val step = 15.5f * 2f.pow(1.9f * f.composition) * (f.h / 1300f).coerceIn(0.62f, 1f)
        val reveal = smooth(f.reveal)
        counts.fill(0)
        screen(f, 0, key, 0.262f, step, reveal)
        screen(f, SIZES, rim, 1.309f, step, reveal)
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

    private fun pose(f: Frame) {
        val t = f.t * f.amount * 0.4f
        val scale = (f.h / 1750f).coerceIn(0.43f, 1f)
        val wide = ((1250f - f.h) / 800f).coerceIn(0f, 1f)
        ringR = 345f * scale; tube = 150f * scale; ballR = 245f * scale
        ringX = 560f + 130f * wide + 80f * f.variation(5) + 26f * sin(t * 0.7f)
        ringY = f.h * (0.535f - 0.05f * wide + 0.05f * f.variation(9)) + 20f * scale * sin(t * 0.9f + 1f)
        ringZ = 90f * scale
        ballX = 285f + 210f * wide + 90f * f.variation(13) + 34f * scale * sin(t * 0.55f + 0.4f)
        ballY = f.h * (0.725f - 0.09f * wide + 0.04f * f.variation(17)) + 30f * scale * sin(t * 0.63f + 2f)
        ballZ = -230f * scale
        // The ring rolls: its axis precesses, so the hole opens and closes.
        val yaw = 0.62f + 0.34f * sin(t * 0.8f) + 1.6f * f.variation(21) + 0.2f * f.offsetX
        val pitch = 0.52f + 0.26f * cos(t * 0.61f + 1f) + 0.16f * f.offsetY
        axisX = sin(yaw) * cos(pitch); axisY = sin(pitch); axisZ = -cos(yaw) * cos(pitch)
    }

    /** Distance to the nearer form. */
    private fun distance(x: Float, y: Float, z: Float): Float {
        val bx = x - ballX; val by = y - ballY; val bz = z - ballZ
        val ball = sqrt(bx * bx + by * by + bz * bz) - ballR
        val rx = x - ringX; val ry = y - ringY; val rz = z - ringZ
        val along = rx * axisX + ry * axisY + rz * axisZ
        val out = sqrt(max(0f, rx * rx + ry * ry + rz * rz - along * along)) - ringR
        val ring = sqrt(out * out + along * along) - tube
        hitBall = ball < ring
        return if (hitBall) ball else ring
    }

    private fun light(f: Frame) {
        val sweep = 0.16f * sin(f.t * f.amount * 0.31f) + 0.2f * f.offsetX
        var lx = 0.52f + sweep; var ly = -0.62f; var lz = -0.58f
        val n = 1f / sqrt(lx * lx + ly * ly + lz * lz)
        lx *= n; ly *= n; lz *= n
        // Half vector for a viewer at -z.
        val m = 1f / sqrt(lx * lx + ly * ly + (lz - 1f) * (lz - 1f))
        val hx = lx * m; val hy = ly * m; val hz = (lz - 1f) * m
        val cell = 1000f / (cols - 1)
        val front = min(ballZ - ballR, ringZ - ringR - tube)
        val wall = max(ballZ + ballR, ringZ + ringR + tube)
        for (j in 0 until rows) for (i in 0 until cols) {
            val at = j * cols + i
            val x = i * cell; val y = j * f.h / (rows - 1)
            var z = front
            var d = 0f
            var steps = 0
            while (steps++ < 22) {
                d = distance(x, y, z)
                if (d < 1.5f) break
                z += d
                if (z > wall) break
            }
            if (d >= 1.5f && z <= wall) z = wall + 1f
            if (z > wall) {
                // Bare paper behind the forms holds a faint pool of light and their soft shadow.
                val close = distance(x - lx * 210f, y - ly * 210f, ringZ)
                val pool = smooth(1f - abs(y - f.h * 0.56f) / (f.h * 0.31f))
                val open = smooth(close / 240f)
                key[at] = 0f
                rim[at] = 0.42f * pool * open
                lift[at] = -0.35f
                continue
            }
            var nx: Float; var ny: Float; var nz: Float
            val ball = hitBall
            if (ball) {
                nx = x - ballX; ny = y - ballY; nz = z - ballZ
            } else {
                val rx = x - ringX; val ry = y - ringY; val rz = z - ringZ
                val along = rx * axisX + ry * axisY + rz * axisZ
                val px = rx - axisX * along; val py = ry - axisY * along; val pz = rz - axisZ * along
                val k = 1f - ringR / max(1f, sqrt(px * px + py * py + pz * pz))
                nx = px * k + axisX * along; ny = py * k + axisY * along; nz = pz * k + axisZ * along
            }
            val s = 1f / max(1f, sqrt(nx * nx + ny * ny + nz * nz))
            nx *= s; ny *= s; nz *= s
            val facing = nx * lx + ny * ly + nz * lz
            var shadow = 1f
            if (facing > 0f) {
                var w = 16f
                for (q in 0 until 9) {
                    val gap = distance(x + nx * 6f + lx * w, y + ny * 6f + ly * w, z + nz * 6f + lz * w)
                    shadow = min(shadow, 0.12f + 5.5f * gap / w)
                    if (gap < 1f) { shadow = 0f; break }
                    w += max(gap, 14f)
                    if (w > 900f) break
                }
            }
            // Where the forms nearly touch, both lights are choked off.
            val o = 46f
            val contact = (distance(x + nx * o, y + ny * o, z + nz * o) / o).coerceIn(0.15f, 1f)
            val gloss = max(0f, nx * hx + ny * hy + nz * hz)
            val g4 = gloss * gloss * gloss * gloss; val g16 = g4 * g4 * g4 * g4
            val diffuse = max(0f, facing) * shadow.coerceIn(0f, 1f)
            key[at] = ((0.06f + 0.67f * diffuse) * contact + 0.55f * g16 * g16 * min(1f, shadow)).coerceIn(0f, 1f)
            val edge = 1f + min(0f, nz)
            val back = max(0f, -0.74f * nx + 0.52f * ny + 0.42f * nz)
            rim[at] = ((1.2f * back * (0.42f + 0.58f * edge) + 0.3f * edge * edge * edge) * contact + 0.03f).coerceIn(0f, 1f)
            lift[at] = ((ringZ - z) / (ballR * 2f)).coerceIn(-0.35f, 1f)
        }
    }

    /** One rotated dot screen. Dots over raised parts spread out and travel farther with the camera. */
    private fun screen(f: Frame, bucket: Int, tone: FloatArray, angle: Float, step: Float, reveal: Float) {
        val ca = cos(angle); val sa = sin(angle)
        val cx = 500f; val cy = f.h * 0.5f
        val reach = ceil(sqrt(cx * cx + cy * cy) * 1.08f / step).toInt()
        val sx = (cols - 1) / 1000f; val sy = (rows - 1) / f.h
        for (j in -reach..reach) for (i in -reach..reach) {
            val x = cx + (i * ca - j * sa) * step
            val y = cy + (i * sa + j * ca) * step
            if (x < -30f || x > 1030f || y < -30f || y > f.h + 30f) continue
            val u = (x * sx).coerceIn(0f, cols - 1.001f); val v = (y * sy).coerceIn(0f, rows - 1.001f)
            val at = v.toInt() * cols + u.toInt()
            val fu = u - u.toInt(); val fv = v - v.toInt()
            val a = tone[at] + (tone[at + 1] - tone[at]) * fu
            val b = tone[at + cols] + (tone[at + cols + 1] - tone[at + cols]) * fu
            val level = ((a + (b - a) * fv) * reveal * SIZES).toInt()
            if (level <= 0) continue
            val rise = lift[at] + (lift[at + 1] - lift[at]) * fu
            val slot = bucket + min(SIZES, level) - 1
            var batch = dots[slot]
            val n = counts[slot]
            if (n + 2 > batch.size) { batch = batch.copyOf(batch.size * 2); dots[slot] = batch }
            val spread = 1f + 0.05f * rise
            batch[n] = cx + (x - cx) * spread + f.shiftX(0.9f + rise)
            batch[n + 1] = cy + (y - cy) * spread + f.shiftY(0.9f + rise)
            counts[slot] = n + 2
        }
    }

    fun release() {
        key = FloatArray(0); rim = FloatArray(0); lift = FloatArray(0)
        for (i in dots.indices) dots[i] = FloatArray(128)
    }

    private companion object {
        const val COLS = 84
        const val SIZES = 22
        /** Above 1 the largest dots run into each other. */
        const val MAX_DOT = 1.36f
    }
}
