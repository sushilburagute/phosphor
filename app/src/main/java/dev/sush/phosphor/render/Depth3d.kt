package dev.sush.phosphor.render

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.os.Build
import androidx.core.graphics.createBitmap
import androidx.core.graphics.withTranslation
import java.util.stream.IntStream
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** Hardware canvases before API 29 skip drawVertices; those devices get flat-shaded cells. */
internal fun Canvas.supportsVertices() = Build.VERSION.SDK_INT >= 29 || !isHardwareAccelerated

/**
 * Run the rows of a one-time bake on every core, since the first frame waits for it. Rows must
 * only write their own cells and must not depend on each other. Never call this per frame.
 */
internal fun bakeRows(count: Int, row: (Int) -> Unit) = IntStream.range(0, count).parallel().forEach { row(it) }

/**
 * Small software 3D kit shared by the scenes. World space is x right, y up, z away from the
 * viewer. Everything works on software canvases, so stills and exports match the live engine.
 * Nothing here allocates per frame once it has been sized.
 */
internal class Camera3 {
    private var ex = 0f; private var ey = 0f; private var ez = 0f
    private var sy = 0f; private var cy = 1f; private var sp = 0f; private var cp = 1f
    private var centerX = 500f; private var centerY = 1000f; private var focal = 1000f

    /** Result of the last successful [project], in artwork units. */
    var x = 0f; private set
    var y = 0f; private set
    /** Distance along the view axis; artwork scale at the point is [scale]. */
    var z = 0f; private set
    var scale = 0f; private set

    /** Angles in radians: positive [yaw] looks right, positive [pitch] looks down. */
    fun set(eyeX: Float, eyeY: Float, eyeZ: Float, yaw: Float, pitch: Float, focal: Float, centerX: Float, centerY: Float) {
        ex = eyeX; ey = eyeY; ez = eyeZ
        sy = sin(yaw); cy = cos(yaw); sp = sin(pitch); cp = cos(pitch)
        this.focal = focal; this.centerX = centerX; this.centerY = centerY
    }

    /** False when the point is behind the near plane; results are then unchanged. */
    fun project(wx: Float, wy: Float, wz: Float, near: Float = 1f): Boolean {
        val dx = wx - ex; val dy = wy - ey; val dz = wz - ez
        val side = dx * cy - dz * sy
        val ahead = dx * sy + dz * cy
        val depth = ahead * cp - dy * sp
        if (depth < near) return false
        z = depth
        scale = focal / depth
        x = centerX + side * scale
        y = centerY - (dy * cp + ahead * sp) * scale
        return true
    }
}

/**
 * A key light, a sky fill and a rim, evaluated for one normal at a time. Normals face the
 * viewer when their z is negative. Colors are premixed so [shade] only does arithmetic.
 */
internal class Light3 {
    private var lx = 0f; private var ly = 1f; private var lz = 0f
    private var hx = 0f; private var hy = 0f; private var hz = -1f
    private val key = FloatArray(3)
    private val fill = FloatArray(3)
    private val rim = FloatArray(3)
    var ambient = 0.12f
    var gloss = 28f
    var specular = 0.5f
    var rimPower = 3f
    var rimStrength = 0.35f

    /** Direction from the surface toward the light; it need not be normalized. */
    fun aim(x: Float, y: Float, z: Float) {
        val n = 1f / sqrt(x * x + y * y + z * z).coerceAtLeast(1e-6f)
        lx = x * n; ly = y * n; lz = z * n
        // Half vector for a distant viewer at -z.
        val m = 1f / sqrt(lx * lx + ly * ly + (lz - 1f) * (lz - 1f)).coerceAtLeast(1e-6f)
        hx = lx * m; hy = ly * m; hz = (lz - 1f) * m
    }

    fun colors(keyColor: Int, fillColor: Int, rimColor: Int) {
        unpack(keyColor, key); unpack(fillColor, fill); unpack(rimColor, rim)
    }

    /**
     * Shade [base] at a unit normal. [occlusion] 0..1 darkens everything but the rim, and
     * [shadow] 0..1 only removes the key light. Returns an opaque color with soft highlights.
     */
    fun shade(nx: Float, ny: Float, nz: Float, base: Int, occlusion: Float = 1f, shadow: Float = 1f): Int {
        val diffuse = max(0f, nx * lx + ny * ly + nz * lz) * shadow
        val sky = (0.5f + 0.5f * ny) * ambient
        val h = max(0f, nx * hx + ny * hy + nz * hz)
        val spec = if (specular > 0f && diffuse > 0f) h.pow(gloss) * specular * shadow else 0f
        val edge = if (rimStrength > 0f) (1f - max(0f, -nz)).pow(rimPower) * rimStrength else 0f
        val r = channel(base ushr 16 and 255, 0, diffuse, sky, spec, edge, occlusion)
        val g = channel(base ushr 8 and 255, 1, diffuse, sky, spec, edge, occlusion)
        val b = channel(base and 255, 2, diffuse, sky, spec, edge, occlusion)
        return -0x1000000 or (r shl 16) or (g shl 8) or b
    }

    private fun channel(base: Int, i: Int, diffuse: Float, sky: Float, spec: Float, edge: Float, occlusion: Float): Int {
        val lit = base * (diffuse * key[i] + sky * fill[i]) + 255f * spec * key[i]
        return shoulder(lit * occlusion + 255f * edge * rim[i])
    }

    private fun unpack(color: Int, into: FloatArray) {
        into[0] = Color.red(color) / 255f; into[1] = Color.green(color) / 255f; into[2] = Color.blue(color) / 255f
    }

    companion object {
        /** Keep midtones linear and roll highlights off instead of clipping them to flat color. */
        fun shoulder(value: Float): Int {
            if (value <= 0f) return 0
            if (value <= 176f) return value.toInt()
            return (176f + 79f * (1f - exp(-(value - 176f) / 79f))).toInt().coerceAtMost(255)
        }
    }
}

/**
 * A grid of world-space points drawn as one Gouraud-shaded mesh. Fill [px]/[py]/[pz], call
 * [normals], write [colors] from the normals, then [draw]. Rows are painted in order, so put the
 * farthest row first and nearer rows will cover it.
 */
internal class Surface3(val cols: Int, val rows: Int) {
    val count = cols * rows
    val px = FloatArray(count); val py = FloatArray(count); val pz = FloatArray(count)
    val nx = FloatArray(count); val ny = FloatArray(count); val nz = FloatArray(count)
    val colors = IntArray(count)
    /** Projected positions, x then y. */
    val screen = FloatArray(count * 2)
    /** Points behind the camera. Their cells are dropped; set more to cut holes in the mesh. */
    val hidden = BooleanArray(count)
    private val indices: ShortArray
    private val live: ShortArray
    private val cell = Path()

    init {
        require(cols > 1 && rows > 1 && count <= 65536) { "A mesh needs 2x2 to 65536 vertices" }
        indices = ShortArray((cols - 1) * (rows - 1) * 6)
        live = ShortArray(indices.size)
        var n = 0
        for (j in 0 until rows - 1) for (i in 0 until cols - 1) {
            val a = j * cols + i
            indices[n++] = a.toShort(); indices[n++] = (a + 1).toShort(); indices[n++] = (a + cols + 1).toShort()
            indices[n++] = a.toShort(); indices[n++] = (a + cols + 1).toShort(); indices[n++] = (a + cols).toShort()
        }
    }

    fun set(i: Int, j: Int, x: Float, y: Float, z: Float) {
        val at = j * cols + i
        px[at] = x; py[at] = y; pz[at] = z
    }

    /** Unit normals from neighboring points. [flip] reverses them for the other winding. */
    fun normals(flip: Boolean = false) {
        val sign = if (flip) -1f else 1f
        for (j in 0 until rows) {
            val up = if (j == 0) 0 else -cols
            val down = if (j == rows - 1) 0 else cols
            for (i in 0 until cols) {
                val at = j * cols + i
                val l = if (i == 0) at else at - 1
                val r = if (i == cols - 1) at else at + 1
                val u = at + up; val d = at + down
                val ax = px[r] - px[l]; val ay = py[r] - py[l]; val az = pz[r] - pz[l]
                val bx = px[d] - px[u]; val by = py[d] - py[u]; val bz = pz[d] - pz[u]
                val x = ay * bz - az * by; val y = az * bx - ax * bz; val z = ax * by - ay * bx
                val n = sign / sqrt(x * x + y * y + z * z).coerceAtLeast(1e-6f)
                nx[at] = x * n; ny[at] = y * n; nz[at] = z * n
            }
        }
    }

    fun project(camera: Camera3) {
        for (at in 0 until count) {
            hidden[at] = !camera.project(px[at], py[at], pz[at])
            // Skia rejects a whole mesh when any coordinate is not finite, so keep a real position.
            screen[at * 2] = if (hidden[at]) 0f else camera.x
            screen[at * 2 + 1] = if (hidden[at]) 0f else camera.y
        }
    }

    fun draw(canvas: Canvas, paint: Paint) {
        paint.shader = null
        if (!canvas.supportsVertices()) return drawCells(canvas, paint)
        var n = 0
        var i = 0
        while (i < indices.size) {
            val a = indices[i].toInt() and 0xffff
            val b = indices[i + 1].toInt() and 0xffff
            val c = indices[i + 2].toInt() and 0xffff
            if (!hidden[a] && !hidden[b] && !hidden[c]) {
                live[n++] = indices[i]; live[n++] = indices[i + 1]; live[n++] = indices[i + 2]
            }
            i += 3
        }
        if (n > 0) canvas.drawVertices(Canvas.VertexMode.TRIANGLES, screen.size, screen, 0, null, 0,
            colors, 0, live, 0, n, paint)
    }

    /** Android 8.1 and 9 hardware canvases have no meshes, so paint flat cells there. */
    private fun drawCells(canvas: Canvas, paint: Paint) {
        val color = paint.color
        for (j in 0 until rows - 1) for (i in 0 until cols - 1) {
            val a = j * cols + i
            val c = a + cols + 1
            if (hidden[a] || hidden[a + 1] || hidden[c] || hidden[c - 1]) continue
            cell.rewind()
            cell.moveTo(screen[a * 2], screen[a * 2 + 1])
            cell.lineTo(screen[a * 2 + 2], screen[a * 2 + 3])
            cell.lineTo(screen[c * 2], screen[c * 2 + 1])
            cell.lineTo(screen[c * 2 - 2], screen[c * 2 - 1])
            cell.close()
            paint.color = colors[a]
            canvas.drawPath(cell, paint)
        }
        paint.color = color
    }
}

/**
 * A small pixel buffer for smooth per-pixel lighting, drawn enlarged with bilinear filtering.
 * Keep live buffers near 100x200; draw crisp edges as vectors on top.
 */
internal class ReliefBuffer {
    var width = 0; private set
    var height = 0; private set
    var pixels = IntArray(0); private set
    private var bitmap: Bitmap? = null
    private val target = RectF()

    /** True when the size changed and the pixels need to be written again. */
    fun ensure(width: Int, height: Int): Boolean {
        if (bitmap != null && width == this.width && height == this.height) return false
        this.width = width; this.height = height
        pixels = IntArray(width * height)
        bitmap = createBitmap(width, height)
        return true
    }

    /** Copy [pixels] into the bitmap. Call after writing them. */
    fun commit() { bitmap?.setPixels(pixels, 0, width, 0, 0, width, height) }

    fun draw(canvas: Canvas, left: Float, top: Float, right: Float, bottom: Float, paint: Paint) {
        val image = bitmap ?: return
        target.set(left, top, right, bottom)
        val filtered = paint.isFilterBitmap
        paint.isFilterBitmap = true
        canvas.drawBitmap(image, null, target, paint)
        paint.isFilterBitmap = filtered
    }

    fun release() {
        // A hardware display list may still hold the bitmap, so leave recycling to Android.
        bitmap = null
        pixels = IntArray(0)
        width = 0; height = 0
    }
}

/** Lens blur for points of light: tiny and sharp in focus, wide flat discs away from it. */
internal class Bokeh {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shaders = arrayOfNulls<Shader>(SLOTS)
    private val keys = IntArray(SLOTS)

    /**
     * Draw a light of [radius] blurred by [blur] units. The energy spreads over the larger disc,
     * so defocused lights grow dimmer. [slot] picks a cached color; use one slot per color.
     */
    fun draw(canvas: Canvas, k: RenderKit, slot: Int, color: Int, x: Float, y: Float, radius: Float, blur: Float, opacity: Int) {
        val size = radius + blur
        if (size <= 0f || opacity <= 0) return
        val share = radius / size
        val alpha = (opacity * (share * share).coerceAtLeast(0.06f)).toInt().coerceIn(0, 255)
        if (alpha == 0) return
        k.additive(paint, true)
        if (blur < 1.5f) {
            paint.shader = null
            paint.color = RenderKit.alpha(color, alpha)
            canvas.drawCircle(x, y, size, paint)
            return
        }
        paint.shader = shader(slot % SLOTS, color)
        paint.alpha = alpha
        canvas.withTranslation(x, y) {
            scale(size, size)
            drawCircle(0f, 0f, 1f, paint)
        }
    }

    private fun shader(slot: Int, color: Int): Shader {
        shaders[slot]?.let { if (keys[slot] == color) return it }
        keys[slot] = color
        // A flat disc with a slightly brighter lip, like a real aperture.
        return RadialGradient(0f, 0f, 1f,
            intArrayOf(RenderKit.alpha(color, 190), RenderKit.alpha(color, 200), RenderKit.alpha(color, 255), RenderKit.alpha(color, 0)),
            floatArrayOf(0f, 0.62f, 0.82f, 1f), Shader.TileMode.CLAMP).also { shaders[slot] = it }
    }

    fun release() { shaders.fill(null) }

    private companion object { const val SLOTS = 8 }
}
