package dev.sush.phosphor.render

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import dev.sush.phosphor.render.RenderKit.Companion.mix
import dev.sush.phosphor.render.RenderKit.Companion.smooth
import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * A survey model of a mountain pass. The height field, its normals and the contour lines are
 * baked in world space; each frame only moves the camera, the sun and the light in the pass.
 * Row 0 is the farthest, so the mesh paints back to front.
 */
internal class TextureTopography(private val k: RenderKit) {
    private val camera = Camera3()
    private var eyeX = 0f
    private val fill = Paint()
    private val pen = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val noise = SpaceNoise(417)

    private var land: Surface3? = null
    private var bakedHeight = 0f
    private var bakedSeed = 0
    private var focal = 1000f
    private var nearZ = 500f
    private val rowZ = FloatArray(ROWS)
    /** Tangent of the angle to the skyline toward the sun, for soft shadows at any sun height. */
    private val skyline = FloatArray(COLS * ROWS)
    private val hollow = FloatArray(COLS * ROWS)
    private val mist = FloatArray(ROWS)
    private val foreground = FloatArray(ROWS)
    private val horizon = FloatArray(BINS)
    private val buried = BooleanArray(COLS * ROWS)

    /** Contour points as x, y, z per end, nearest first, and the elevation step of each piece. */
    private var pieces = FloatArray(0)
    private var pieceLevel = IntArray(0)
    private var pieceSpacing = 0f
    private val batches = Array(TINTS * TONES * 2) { FloatArray(256) }
    private val batchCounts = IntArray(batches.size)

    private var sky: Shader? = null
    private var skyKey = 0L

    fun draw(canvas: Canvas, f: Frame) {
        if (land == null || bakedHeight != f.h || bakedSeed != f.seed) bake(f)
        val mesh = land ?: return
        val spacing = 44f * 2f.pow(1.5f * f.composition)
        if (spacing != pieceSpacing) contours(mesh, spacing)

        val reveal = smooth(f.reveal)
        val t = f.t * f.amount
        eyeX = path(nearZ) * 0.35f + f.shiftX(2.4f)
        camera.set(eyeX, EYE - f.shiftY(2f), 0f, -f.shiftX(0.0007f), PITCH, focal, 500f,
            f.h * HORIZON + focal * tan(PITCH) + f.shiftY(0.3f))
        sky(canvas, f, reveal)

        // The pulse runs up the pass, away from the viewer, and fades at both ends of its run.
        val run = t * 0.085f + 0.42f
        val u = run - floor(run)
        val pulseZ = pulseDepth(u)
        val pulseX = path(pulseZ)
        val pulseY = height(pulseX, pulseZ, f.seed) + 16f
        val pulse = smooth(u * 6f) * smooth((1f - u) * 5f) * reveal
        val sun = 0.42f + 0.16f * sin(t * 0.23f + 0.6f)
        shade(mesh, f, sun, pulseX, pulseY, pulseZ, pulse, reveal)
        mesh.project(camera)
        cull(mesh, f.h)
        mesh.draw(canvas, fill)
        lines(canvas, mesh, f, sun, pulseX, pulseY, pulseZ, pulse, reveal)
        trail(canvas, f, u, pulse)

        val seen = pulse > 0f && camera.project(pulseX, pulseY, pulseZ) && camera.y < horizonAt(camera.x, pulseZ) + 3f
        if (seen) {
            val x = camera.x; val y = camera.y; val s = camera.scale
            k.glow(canvas, k.glowA, x, y, 170f * s, 80f * s, (110 * pulse).toInt(), RenderKit.Mode.SCREEN)
            k.glow(canvas, k.glowWhite, x, y, 20f * s, 14f * s, (230 * pulse).toInt(), RenderKit.Mode.SCREEN)
        }
    }

    private fun pulseDepth(u: Float) = nearZ * 1.15f * (FAR * 0.62f / nearZ).pow(u)

    /** The road the pulse has just travelled keeps glowing for a moment. */
    private fun trail(canvas: Canvas, f: Frame, u: Float, pulse: Float) {
        if (pulse <= 0f) return
        var lastX = 0f; var lastY = 0f
        var linked = false
        k.additive(pen, true)
        for (i in 0..TRAIL) {
            val v = u - i * 0.0085f
            if (v < -0.05f) break
            val z = pulseDepth(v)
            val x = path(z)
            // Spurs in front of the road hide it.
            val seen = camera.project(x, height(x, z, f.seed) + 6f, z) &&
                camera.y <= horizonAt(camera.x, z) + 4f
            if (seen && linked) {
                val age = 1f - i / (TRAIL + 1f)
                pen.color = mix(f.c1, Color.WHITE, 0.55f * age)
                pen.alpha = (215f * pulse * age * age).toInt()
                pen.strokeWidth = (11f * camera.scale).coerceIn(1.2f, 7f) * (0.4f + 0.6f * age)
                canvas.drawLine(lastX, lastY, camera.x, camera.y, pen)
            }
            linked = seen
            lastX = camera.x; lastY = camera.y
        }
        k.reset(pen)
    }

    /** Highest terrain drawn nearer than [z] in the screen column at [x]. */
    private fun horizonAt(x: Float, z: Float): Float {
        val mesh = land ?: return 0f
        var top = bakedHeight + 400f
        var row = ROWS - 1
        while (row >= 0 && rowZ[row] < z * 0.985f) {
            for (i in 0 until COLS - 1) {
                val at = (row * COLS + i) * 2
                val x0 = mesh.screen[at]; val x1 = mesh.screen[at + 2]
                if (x < x0 || x > x1) continue
                top = min(top, mesh.screen[at + 1] + (mesh.screen[at + 3] - mesh.screen[at + 1]) * (x - x0) / max(0.01f, x1 - x0))
                break
            }
            row--
        }
        return top
    }

    private fun sky(canvas: Canvas, f: Frame, reveal: Float) {
        val key = ((f.c0.toLong() * 31 + f.c1) * 31 + f.c2) * 31 + f.h.toBits()
        if (sky == null || key != skyKey) {
            skyKey = key
            sky = LinearGradient(0f, f.h * 0.06f, 0f, f.h * HORIZON,
                intArrayOf(mix(f.c0, Color.BLACK, 0.6f), mix(f.c0, Color.BLACK, 0.25f), haze(f)), floatArrayOf(0f, 0.6f, 1f), Shader.TileMode.CLAMP)
        }
        fill.shader = sky
        canvas.drawRect(0f, 0f, 1000f, f.h * HORIZON + 170f, fill)
        fill.shader = null
        if (camera.project(path(FAR), 260f, FAR)) k.glow(canvas, k.glowB, camera.x - 60f, camera.y, 620f, f.h * 0.075f,
            (66 * reveal).toInt(), RenderKit.Mode.SCREEN)
    }

    /** Drop ground that a nearer slope covers by a safe margin; it is about a third of the mesh. */
    private fun cull(mesh: Surface3, h: Float) {
        horizon.fill(h + 60f)
        for (row in ROWS - 1 downTo 0) {
            for (i in row * COLS until row * COLS + COLS) {
                val bin = ((mesh.screen[i * 2] + BIN_MARGIN) * BIN_SCALE).toInt()
                buried[i] = mesh.screen[i * 2 + 1] > horizon[bin.coerceIn(0, BINS - 1)] + 8f || bin < 0 || bin >= BINS
            }
            skylineRow(mesh, row)
        }
        // A cell goes only when its whole neighborhood is covered, so silhouettes stay closed.
        for (j in 1 until ROWS - 1) for (i in 1 until COLS - 1) {
            val at = j * COLS + i
            if (buried[at] && buried[at - 1] && buried[at + 1] && buried[at - COLS] && buried[at + COLS] &&
                buried[at - COLS - 1] && buried[at - COLS + 1] && buried[at + COLS - 1] && buried[at + COLS + 1]) mesh.hidden[at] = true
        }
    }

    private fun haze(f: Frame) = mix(f.c0, mix(f.c1, f.c2, 0.25f), 0.17f)

    private fun shade(mesh: Surface3, f: Frame, sun: Float, qx: Float, qy: Float, qz: Float, pulse: Float, reveal: Float) {
        // The sun is low on the left and a little behind the viewer.
        val n = 1f / sqrt(1f + sun * sun)
        val lx = SUN_X * n; val lz = SUN_Z * n; val ly = sun * n
        val rock = mix(f.c0, f.c1, 0.19f)
        val warm = f.c2
        val fog = haze(f)
        val r0 = Color.red(rock).toFloat(); val g0 = Color.green(rock).toFloat(); val b0 = Color.blue(rock).toFloat()
        val r1 = Color.red(warm) * 0.36f * reveal; val g1 = Color.green(warm) * 0.27f * reveal; val b1 = Color.blue(warm) * 0.24f * reveal
        val r2 = Color.red(f.c1) * 0.9f; val g2 = Color.green(f.c1) * 0.9f; val b2 = Color.blue(f.c1) * 0.9f
        val fr = Color.red(fog).toFloat(); val fg = Color.green(fog).toFloat(); val fb = Color.blue(fog).toFloat()
        val reach = 1f / (360f * 360f)
        for (j in 0 until ROWS) {
            val mist = mist[j]
            // The slope at the viewer's feet falls out of the light, which keeps the dock quiet.
            val feet = foreground[j]
            for (i in 0 until COLS) {
                val at = j * COLS + i
                val nx = mesh.nx[at]; val ny = mesh.ny[at]; val nz = mesh.nz[at]
                val lit = smooth((sun - skyline[at]) * 4.5f + 0.5f)
                val open = hollow[at]
                val key = max(0f, nx * lx + ny * ly + nz * lz) * lit * open * feet
                val ambient = (0.35f + 0.65f * ny) * open
                val dx = qx - mesh.px[at]; val dy = qy - mesh.py[at]; val dz = qz - mesh.pz[at]
                val d2 = dx * dx + dy * dy + dz * dz
                var near = 0f
                if (pulse > 0f && d2 * reach < 9f) {
                    val facing = max(0f, (nx * dx + ny * dy + nz * dz) / sqrt(d2 + 1f)) * 0.8f + 0.2f
                    near = pulse * facing * exp(-d2 * reach * 1.4f)
                }
                val r = r0 * ambient + r1 * key + r2 * near
                val g = g0 * ambient + g1 * key + g2 * near
                val b = b0 * ambient + b1 * key + b2 * near
                mesh.colors[at] = -0x1000000 or (Light3.shoulder(r + (fr - r) * mist) shl 16) or
                    (Light3.shoulder(g + (fg - g) * mist) shl 8) or Light3.shoulder(b + (fb - b) * mist)
            }
        }
    }

    /**
     * Contours are clipped against a floating horizon: walking away from the viewer, a piece shows
     * only where it is above everything nearer in its screen column.
     */
    private fun lines(canvas: Canvas, mesh: Surface3, f: Frame, sun: Float, qx: Float, qy: Float, qz: Float, pulse: Float, reveal: Float) {
        horizon.fill(f.h + 400f)
        batchCounts.fill(0)
        var row = ROWS - 1
        val reach = 1f / (430f * 430f)
        val lx = SUN_X; val lz = SUN_Z
        for (p in pieceLevel.indices) {
            val o = p * 6
            val x = pieces[o]; val y = pieces[o + 1]; val z = pieces[o + 2]
            while (row >= 0 && rowZ[row] < z - 1.1f * (rowZ[max(0, row - 1)] - rowZ[row])) skylineRow(mesh, row--)
            if (!camera.project(x, y, z)) continue
            val ax = camera.x; val ay = camera.y; val depth = camera.z
            if (ax < -20f || ax > 1020f) continue
            val bin = ((ax + BIN_MARGIN) * BIN_SCALE).toInt().coerceIn(0, BINS - 1)
            if (ay > horizon[bin] + 1.8f || ay > f.h + 12f) continue
            // Dots near the viewer lengthen into dashes and close up into lines farther away.
            val run = smooth((z - nearZ * 1.5f) / (nearZ * 2.2f))
            if (!camera.project(x + (pieces[o + 3] - x) * run, y + (pieces[o + 4] - y) * run + 0.01f, z + (pieces[o + 5] - z) * run)) continue
            val end = ((camera.x + BIN_MARGIN) * BIN_SCALE).toInt().coerceIn(0, BINS - 1)
            if (camera.y > horizon[end] + 1.8f) continue
            // The far side of a crest is hidden even where the coarse horizon cannot tell.
            val at = rowAt(z) * COLS + nearestColumn(x, z)
            if (mesh.nx[at] * (eyeX - x) + mesh.ny[at] * (EYE - y) - mesh.nz[at] * z < -0.02f * z) continue
            val major = pieceLevel[p] % 5 == 0
            val lit = smooth((sun - skyline[at]) * 4.5f + 0.5f)
            val facing = max(0f, mesh.nx[at] * lx + mesh.nz[at] * lz + 0.35f) * lit
            val d2 = ((x - qx) * (x - qx) + (y - qy) * (y - qy) + (z - qz) * (z - qz)) * reach
            val glow = if (pulse > 0f && d2 < 6f) pulse * exp(-d2) else 0f
            val fade = smooth((FAR * 0.93f - z) / (FAR * 0.7f)) * smooth((f.h * 0.99f - ay) / (f.h * 0.17f))
            val tone = ((if (major) 0.46f else 0.25f) + 0.62f * facing + 0.9f * glow) * fade * (0.15f + 0.85f * reveal)
            val step = (tone * TONES).toInt().coerceAtMost(TONES - 1)
            if (step <= 0) continue
            val tint = ((y / PEAK) * 1.25f * TINTS).toInt().coerceIn(0, TINTS - 1)
            val b = (tint * TONES + step) * 2 + if (major) 1 else 0
            var batch = batches[b]
            val n = batchCounts[b]
            if (n + 4 > batch.size) { batch = batch.copyOf(batch.size * 2); batches[b] = batch }
            batch[n] = ax; batch[n + 1] = ay; batch[n + 2] = camera.x + 0.05f; batch[n + 3] = camera.y
            batchCounts[b] = n + 4
        }
        for (b in batches.indices) {
            if (batchCounts[b] == 0) continue
            val tint = (b / 2 / TONES) / (TINTS - 1f)
            val tone = (b / 2 % TONES + 0.5f) / TONES
            val ink = mix(f.c1, f.c2, tint)
            pen.color = if (tone < 0.8f) mix(mix(f.c0, f.c1, 0.16f), ink, tone / 0.8f) else mix(ink, Color.WHITE, (tone - 0.8f) * 2f)
            pen.strokeWidth = (if (b and 1 == 1) 3.7f else 1.9f) * (focal / 1690f).coerceIn(0.65f, 1f)
            canvas.drawLines(batches[b], 0, batchCounts[b], pen)
        }
    }

    private fun skylineRow(mesh: Surface3, row: Int) {
        val first = row * COLS
        for (i in first until first + COLS - 1) {
            if (mesh.hidden[i] || mesh.hidden[i + 1]) continue
            val x0 = (mesh.screen[i * 2] + BIN_MARGIN) * BIN_SCALE; val y0 = mesh.screen[i * 2 + 1]
            val x1 = (mesh.screen[i * 2 + 2] + BIN_MARGIN) * BIN_SCALE; val y1 = mesh.screen[i * 2 + 3]
            for (bin in max(0, x0.toInt())..min(BINS - 1, x1.toInt())) {
                val y = y0 + (y1 - y0) * ((bin + 0.5f - x0) / max(0.01f, x1 - x0)).coerceIn(0f, 1f)
                if (y < horizon[bin]) horizon[bin] = y
            }
        }
    }

    private fun halfWidth(z: Float) = 260f + z * SPREAD / focal

    private fun rowAt(z: Float) = (ln(z / FAR) / ln(nearZ / FAR) * (ROWS - 1) + 0.5f).toInt().coerceIn(0, ROWS - 1)

    private fun nearestColumn(x: Float, z: Float) =
        ((x / halfWidth(z) + 1f) * 0.5f * (COLS - 1) + 0.5f).toInt().coerceIn(0, COLS - 1)

    /** The floor of the pass swings between interlocking spurs. */
    private fun path(z: Float) = 250f * sin(z * 0.00135f + 0.5f + bend) + 130f * sin(z * 0.0031f + 2.1f * bend) - 60f
    private var bend = 0f

    private fun height(x: Float, z: Float, seed: Int): Float {
        val sx = x * 0.00128f + 40f + (seed and 63); val sz = z * 0.00116f + 11f + (seed ushr 6 and 63)
        val side = x - path(z)
        val wall = 1f - exp(-(side / 300f) * (side / 300f))
        val broad = noise.sample(sx, sz)
        val ridge = 1f - abs(2f * noise.sample(sx * 1.9f + 7f, sz * 1.9f) - 1f)
        val fine = noise.sample(sx * 4.6f, sz * 4.6f + 5f)
        val peak = 0.08f + 0.5f * broad + 0.72f * ridge * ridge * broad + 0.2f * (fine - 0.5f)
        // Spurs stay low at the viewer's feet, so nothing cuts the foreground off.
        val clear = 0.18f + 0.82f * smooth((z / nearZ - 1.5f) / 2.6f)
        return PEAK * (wall * peak * clear + 0.03f * fine)
    }

    private fun bake(f: Frame) {
        bakedHeight = f.h
        bakedSeed = f.seed
        bend = 2.4f * f.variation(91)
        focal = 780f + 0.42f * f.h
        val centerY = f.h * HORIZON + focal * tan(PITCH)
        val down = PITCH + atan((f.h - centerY) / focal)
        nearZ = EYE * 0.5f / tan(down)
        val mesh = land ?: Surface3(COLS, ROWS).also { land = it }
        for (j in 0 until ROWS) {
            val z = FAR * (nearZ / FAR).pow(j / (ROWS - 1f))
            rowZ[j] = z
            mist[j] = 0.9f * smooth((z - nearZ * 2f) / (FAR - nearZ * 2f)).pow(0.85f)
            foreground[j] = smooth((z / nearZ - 1.75f) / 1.7f)
            for (i in 0 until COLS) {
                val x = (2f * i / (COLS - 1) - 1f) * halfWidth(z)
                mesh.set(i, j, x, height(x, z, f.seed), z)
            }
        }
        mesh.normals()
        for (j in 0 until ROWS) for (i in 0 until COLS) {
            val at = j * COLS + i
            val x = mesh.px[at]; val y = mesh.py[at]; val z = mesh.pz[at]
            var block = -1f
            var step = 30f
            var d = step
            while (d < 1500f) {
                block = max(block, (height(x + SUN_X * d, z + SUN_Z * d, f.seed) - y) / d)
                step *= 1.32f
                d += step
            }
            skyline[at] = block
            // Ground lower than its surroundings sees less of the sky.
            val r = 130f
            val around = (height(x + r, z, f.seed) + height(x - r, z, f.seed) + height(x, z + r, f.seed) + height(x, z - r, f.seed)) * 0.25f
            hollow[at] = (1f - (around - y) / 95f).coerceIn(0.35f, 1.15f)
        }
        pieceSpacing = 0f
    }

    /** Marching squares, chained into runs and resampled so pieces have a steady length on screen. */
    private fun contours(mesh: Surface3, spacing: Float) {
        pieceSpacing = spacing
        val edges = COLS * ROWS * 2
        val a = IntArray(edges); val b = IntArray(edges)
        val used = IntArray(COLS * ROWS * 2)
        val crossing = FloatArray(4)
        var out = FloatArray(1 shl 15)
        var levels = IntArray(out.size / 6)
        var count = 0
        fun ex(edge: Int, level: Float, axis: Int): Float {
            val v = edge / 2; val w = if (edge and 1 == 0) v + 1 else v + COLS
            val s = ((level - mesh.py[v]) / (mesh.py[w] - mesh.py[v])).coerceIn(0f, 1f)
            val from = if (axis == 0) mesh.px else mesh.pz
            return from[v] + (from[w] - from[v]) * s
        }
        for (step in 1..(PEAK * 1.4f / spacing).toInt()) {
            val level = step * spacing
            a.fill(-1); b.fill(-1)
            var n = 0
            fun link(p: Int, q: Int) {
                if (a[p] < 0) { a[p] = q; used[n++] = p } else b[p] = q
                if (a[q] < 0) { a[q] = p; used[n++] = q } else b[q] = p
            }
            for (j in 0 until ROWS - 1) for (i in 0 until COLS - 1) {
                val v = j * COLS + i
                val h0 = mesh.py[v] > level; val h1 = mesh.py[v + 1] > level
                val h2 = mesh.py[v + COLS + 1] > level; val h3 = mesh.py[v + COLS] > level
                val top = v * 2; val right = (v + 1) * 2 + 1; val bottom = (v + COLS) * 2; val left = v * 2 + 1
                var m = 0
                if (h0 != h1) crossing[m++] = top.toFloat()
                if (h1 != h2) crossing[m++] = right.toFloat()
                if (h2 != h3) crossing[m++] = bottom.toFloat()
                if (h3 != h0) crossing[m++] = left.toFloat()
                if (m >= 2) link(crossing[0].toInt(), crossing[1].toInt())
                if (m == 4) link(crossing[2].toInt(), crossing[3].toInt())
            }
            // Open runs first, then loops.
            for (pass in 0..1) for (s in 0 until n) {
                val start = used[s]
                if (a[start] == -1 || (pass == 0 && b[start] >= 0)) continue
                var previous = -1
                var here = start
                var x = ex(here, level, 0); var z = ex(here, level, 1)
                var lastX = x; var lastZ = z
                var left = piece(z)
                while (true) {
                    val next = if (a[here] != previous && a[here] >= 0) a[here] else b[here]
                    a[here] = -1; b[here] = -1
                    if (next < 0) break
                    val nx = ex(next, level, 0); val nz = ex(next, level, 1)
                    var span = sqrt((nx - x) * (nx - x) + (nz - z) * (nz - z))
                    while (span >= left && span > 0f) {
                        x += (nx - x) * left / span; z += (nz - z) * left / span
                        span -= left
                        if (count * 6 + 6 > out.size) { out = out.copyOf(out.size * 2); levels = levels.copyOf(out.size / 6) }
                        val o = count * 6
                        out[o] = lastX; out[o + 1] = level; out[o + 2] = lastZ
                        out[o + 3] = x; out[o + 4] = level; out[o + 5] = z
                        levels[count++] = step
                        lastX = x; lastZ = z
                        left = piece(z)
                    }
                    left -= span
                    x = nx; z = nz
                    if (a[next] == -1 && b[next] == -1) break
                    previous = here; here = next
                }
            }
        }
        val order = (0 until count).sortedBy { out[it * 6 + 2] }
        pieces = FloatArray(count * 6)
        pieceLevel = IntArray(count)
        order.forEachIndexed { to, from ->
            out.copyInto(pieces, to * 6, from * 6, from * 6 + 6)
            pieceLevel[to] = levels[from]
        }
    }

    /** Dots need a short step; the closed lines farther off can take longer ones. */
    private fun piece(z: Float) = z * PIECE * (0.8f + 0.7f * smooth((z / nearZ - 2.5f) / 3f))

    fun release() {
        land = null
        pieces = FloatArray(0)
        pieceLevel = IntArray(0)
        pieceSpacing = 0f
        for (i in batches.indices) batches[i] = FloatArray(256)
        sky = null
    }

    private companion object {
        const val COLS = 84
        const val ROWS = 122
        const val EYE = 1050f
        const val PEAK = 820f
        const val FAR = 9000f
        const val PITCH = 0.42f
        const val HORIZON = 0.27f
        const val SPREAD = 640f
        const val SUN_X = -0.86f
        const val SUN_Z = -0.51f
        const val PIECE = 0.0068f
        const val TRAIL = 26
        const val TINTS = 4
        const val TONES = 10
        const val BINS = 260
        const val BIN_MARGIN = 20f
        const val BIN_SCALE = BINS / 1040f
    }
}
