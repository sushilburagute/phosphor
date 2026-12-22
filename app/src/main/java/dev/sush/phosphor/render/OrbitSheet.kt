package dev.sush.phosphor.render

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Shader
import dev.sush.phosphor.render.RenderKit.Companion.fraction
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor

/** Hundreds of concentric tracks as a polar strip: radius runs across it, angle runs down it. */
internal class OrbitInk(private val width: Int, private val height: Int) {
    private var light: FloatArray? = FloatArray(width * height * 3)
    private val turn = FloatArray(height)

    /** A soft wash over every angle. [level] maps the radius 0..1 to 0..1. */
    inline fun wash(color: Int, level: (Float) -> Float) {
        for (x in 0 until width) add(x, color, level(x / (width - 1f)))
    }

    /** One track at radius [u], [half] texels to each side, whose glow swells [waves] times per turn. */
    fun track(u: Float, half: Float, color: Int, level: Float, seed: Int, waves: Int, contrast: Float) {
        val phase = fraction(seed + 1) * TURN
        val second = fraction(seed + 2) * TURN
        for (y in 0 until height) {
            val a = y * TURN / height
            val swell = 0.5f + 0.32f * cos(a * waves + phase) + 0.18f * cos(a * (waves * 2 + 1) + second)
            turn[y] = level * (1f - contrast + contrast * swell)
        }
        stamp(u, half, color)
    }

    /** One exposure trail: a long faint tail that brightens toward a crisp head. Angles are in turns. */
    fun arc(u: Float, half: Float, color: Int, level: Float, start: Float, sweep: Float) {
        for (y in 0 until height) {
            var p = y / height.toFloat() - start
            p -= floor(p)
            val q = p / sweep
            turn[y] = if (q >= 1f) 0f else level * RenderKit.smooth(q * 5f) * (0.35f + 0.65f * q * q) * RenderKit.smooth((1f - q) * sweep * height * 0.6f)
        }
        stamp(u, half, color)
    }

    private fun stamp(u: Float, half: Float, color: Int) {
        val into = light ?: return
        val center = u * (width - 1)
        val r = channel(color, 16); val g = channel(color, 8); val b = channel(color, 0)
        for (x in floor(center - half).toInt().coerceAtLeast(0)..(center + half + 1f).toInt().coerceAtMost(width - 1)) {
            val cover = (1f - abs(x - center) / (half + 0.5f)).coerceAtLeast(0f)
            if (cover == 0f) continue
            for (y in 0 until height) {
                val v = cover * turn[y]
                val at = (y * width + x) * 3
                into[at] += r * v; into[at + 1] += g * v; into[at + 2] += b * v
            }
        }
    }

    fun add(x: Int, color: Int, level: Float) {
        val into = light ?: return
        val r = channel(color, 16) * level; val g = channel(color, 8) * level; val b = channel(color, 0) * level
        for (y in 0 until height) {
            val at = (y * width + x) * 3
            into[at] += r; into[at + 1] += g; into[at + 2] += b
        }
    }

    private fun channel(color: Int, shift: Int) = (color ushr shift and 255) / 255f

    /** Overlapping light saturates softly, like film. */
    fun develop(): Bitmap {
        val from = light!!
        light = null
        val pixels = IntArray(width * height) { i ->
            var color = -0x1000000
            for (c in 0..2) color = color or ((255f * (1f - exp(-1.35f * from[i * 3 + c]))).toInt().coerceIn(0, 255) shl (16 - 8 * c))
            color
        }
        return Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
    }

    private companion object { const val TURN = 6.2831855f }
}

/**
 * A curved sheet of tracks. Columns run along the radius in [bands] that turn at their own speed,
 * rows along the angle. Give the farthest row first: nearer rows cover it. The scene writes
 * [screen], [hidden] and [colors]; the colors multiply the ink, so they carry light, haze and fades.
 */
internal class OrbitSheet(private val bands: Int, private val cells: Int, val rows: Int) {
    val cols = bands * (cells + 1)
    val screen = FloatArray(cols * rows * 2)
    val hidden = BooleanArray(cols * rows)
    val colors = IntArray(cols * rows)
    private val texture = FloatArray(cols * rows * 2)
    private val indices = ShortArray(bands * cells * (rows - 1) * 6)
    private val live = ShortArray(indices.size)
    private val view = Rect()
    private var meshVerts: FloatArray? = null
    private var meshColors: IntArray? = null
    private var ink: Bitmap? = null
    private var shader: Shader? = null

    init {
        var n = 0
        for (j in 0 until rows - 1) for (b in 0 until bands) for (c in 0 until cells) {
            val a = j * cols + b * (cells + 1) + c
            indices[n++] = a.toShort(); indices[n++] = (a + 1).toShort(); indices[n++] = (a + cols + 1).toShort()
            indices[n++] = a.toShort(); indices[n++] = (a + cols + 1).toShort(); indices[n++] = (a + cols).toShort()
        }
    }

    fun band(col: Int) = col / (cells + 1)
    /** Radius 0..1 of a column. Neighboring bands share the radius where they meet. */
    fun radius(col: Int) = (band(col) + col % (cells + 1) / cells.toFloat()) / bands

    /** [turn] gives the rotation of a band and [angle] the place of a row, both in turns. */
    inline fun draw(canvas: Canvas, paint: Paint, image: Bitmap, turn: (Int) -> Float, angle: (Int) -> Float) {
        for (j in 0 until rows) {
            val base = angle(j)
            for (i in 0 until cols) place(j * cols + i, radius(i) * image.width, (base + turn(band(i))) * image.height)
        }
        submit(canvas, paint, image)
    }

    fun place(at: Int, x: Float, y: Float) { texture[at * 2] = x; texture[at * 2 + 1] = y }

    fun submit(canvas: Canvas, paint: Paint, image: Bitmap) {
        if (!canvas.supportsVertices()) return drawStill(canvas, paint, image)
        if (ink !== image) {
            ink = image
            shader = BitmapShader(image, Shader.TileMode.CLAMP, Shader.TileMode.REPEAT)
        }
        if (!canvas.getClipBounds(view)) return
        var n = 0
        var i = 0
        while (i < indices.size) {
            val a = indices[i].toInt() and 0xffff
            val b = indices[i + 1].toInt() and 0xffff
            val c = indices[i + 2].toInt() and 0xffff
            if (!hidden[a] && !hidden[b] && !hidden[c] && (colors[a] or colors[b] or colors[c]) ushr 24 != 0 && inView(a, b, c)) {
                live[n++] = indices[i]; live[n++] = indices[i + 1]; live[n++] = indices[i + 2]
            }
            i += 3
        }
        if (n == 0) return
        paint.shader = shader
        // Filtering doubles the cost on the CPU, where the fine ink hides the difference.
        val filtered = paint.isFilterBitmap
        paint.isFilterBitmap = canvas.isHardwareAccelerated
        canvas.drawVertices(Canvas.VertexMode.TRIANGLES, screen.size, screen, 0, texture, 0, colors, 0, live, 0, n, paint)
        paint.isFilterBitmap = filtered
        paint.shader = null
    }

    private fun inView(a: Int, b: Int, c: Int): Boolean {
        val ax = screen[a * 2]; val bx = screen[b * 2]; val cx = screen[c * 2]
        if (minOf(ax, bx, cx) > view.right || maxOf(ax, bx, cx) < view.left) return false
        val ay = screen[a * 2 + 1]; val by = screen[b * 2 + 1]; val cy = screen[c * 2 + 1]
        return minOf(ay, by, cy) <= view.bottom && maxOf(ay, by, cy) >= view.top
    }

    /** Hardware canvases on Android 8.1 and 9 only have bitmap meshes, which cannot turn the ink. */
    private fun drawStill(canvas: Canvas, paint: Paint, image: Bitmap) {
        val width = bands * cells + 1
        val verts = meshVerts ?: FloatArray(width * rows * 2).also { meshVerts = it }
        val tints = meshColors ?: IntArray(width * rows).also { meshColors = it }
        for (j in 0 until rows) for (i in 0 until width) {
            val band = minOf(i / cells, bands - 1)
            val from = j * cols + i + band
            val to = j * width + i
            verts[to * 2] = screen[from * 2]; verts[to * 2 + 1] = screen[from * 2 + 1]
            tints[to] = if (hidden[from]) 0 else colors[from]
        }
        canvas.drawBitmapMesh(image, width - 1, rows - 1, verts, 0, tints, 0, paint)
    }

    fun release() { ink = null; shader = null }
}
