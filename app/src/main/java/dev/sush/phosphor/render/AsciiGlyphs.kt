package dev.sush.phosphor.render

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Shader
import android.graphics.Typeface
import androidx.core.graphics.createBitmap
import androidx.core.graphics.withMatrix

/**
 * Glyphs pre-rendered once into a white atlas. Characters are queued as textured quads that may
 * lie on any plane, then drawn as one mesh tinted per glyph, so thousands of moving characters
 * need neither text shaping nor a draw call each.
 */
internal class AsciiGlyphs {
    private var atlas: Bitmap? = null
    private var shader: Shader? = null
    private val source = Rect()
    private val cell = floatArrayOf(0f, 0f, PX_W.toFloat(), 0f, 0f, PX_H.toFloat())
    private val corner = FloatArray(6)
    private val matrix = Matrix()

    private val verts = FloatArray(BATCH * 8)
    private val texels = FloatArray(BATCH * 8)
    private val colors = IntArray(BATCH * 4)
    private val glyph = IntArray(BATCH)
    private val indices = ShortArray(BATCH * 6)
    private var count = 0

    val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

    init {
        for (i in 0 until BATCH) {
            val a = (i * 4).toShort(); val b = (i * 4 + 1).toShort(); val c = (i * 4 + 2).toShort(); val d = (i * 4 + 3).toShort()
            val o = i * 6
            indices[o] = a; indices[o + 1] = b; indices[o + 2] = c; indices[o + 3] = a; indices[o + 4] = c; indices[o + 5] = d
        }
    }

    fun ensure() {
        if (atlas != null) return
        val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
            textSize = PX_H * 0.86f
            color = Color.WHITE
        }
        val rows = (CHARS.length + COLS - 1) / COLS
        val image = createBitmap(COLS * PX_W, rows * PX_H)
        val c = Canvas(image)
        for (i in CHARS.indices) {
            val x = (i % COLS) * PX_W
            val y = (i / COLS) * PX_H
            c.drawText(CHARS, i, i + 1, x + PX_W * 0.5f, y + PX_H * 0.5f + text.textSize * 0.36f, text)
        }
        // Distant characters are a few pixels tall, so let the sampler average the atlas.
        image.setHasMipMap(true)
        atlas = image
        shader = BitmapShader(image, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
    }

    /** Queue an upright glyph in a [w] x [h] cell centered on ([x], [y]). */
    fun add(canvas: Canvas, index: Int, x: Float, y: Float, w: Float, h: Float, color: Int) =
        add(canvas, index, x - w * 0.5f, y - h * 0.5f, x + w * 0.5f, y - h * 0.5f, x + w * 0.5f, y + h * 0.5f, x - w * 0.5f, y + h * 0.5f, color)

    /** Queue a glyph on a quad given clockwise from its top left corner. */
    fun add(canvas: Canvas, index: Int, ax: Float, ay: Float, bx: Float, by: Float, cx: Float, cy: Float, dx: Float, dy: Float, color: Int) {
        if (count == BATCH) flush(canvas)
        val o = count * 8
        verts[o] = ax; verts[o + 1] = ay; verts[o + 2] = bx; verts[o + 3] = by
        verts[o + 4] = cx; verts[o + 5] = cy; verts[o + 6] = dx; verts[o + 7] = dy
        val u = (index % COLS) * PX_W + 0.5f; val v = (index / COLS) * PX_H + 0.5f
        val r = u + PX_W - 1f; val b = v + PX_H - 1f
        texels[o] = u; texels[o + 1] = v; texels[o + 2] = r; texels[o + 3] = v
        texels[o + 4] = r; texels[o + 5] = b; texels[o + 6] = u; texels[o + 7] = b
        val c = count * 4
        colors[c] = color; colors[c + 1] = color; colors[c + 2] = color; colors[c + 3] = color
        glyph[count++] = index
    }

    /** Draw everything queued since the last call with [paint]'s blend mode. */
    fun flush(canvas: Canvas) {
        val n = count
        count = 0
        if (n == 0) return
        if (canvas.supportsVertices()) {
            paint.shader = shader
            paint.color = Color.WHITE
            canvas.drawVertices(Canvas.VertexMode.TRIANGLES, n * 8, verts, 0, texels, 0, colors, 0, indices, 0, n * 6, paint)
            paint.shader = null
            return
        }
        // Android 8.1 and 9 hardware canvases have no meshes. A sheared bitmap is close enough.
        val image = atlas ?: return
        for (i in 0 until n) {
            val o = i * 8
            corner[0] = verts[o]; corner[1] = verts[o + 1]; corner[2] = verts[o + 2]; corner[3] = verts[o + 3]
            corner[4] = verts[o + 6]; corner[5] = verts[o + 7]
            matrix.setPolyToPoly(cell, 0, corner, 0, 3)
            val x = (glyph[i] % COLS) * PX_W; val y = (glyph[i] / COLS) * PX_H
            source.set(x, y, x + PX_W, y + PX_H)
            paint.color = colors[i * 4]
            canvas.withMatrix(matrix) { drawBitmap(image, source, BOUNDS, paint) }
        }
    }

    fun release() {
        // The shader may still be referenced by a hardware display list, so leave recycling to Android.
        atlas = null
        shader = null
        count = 0
    }

    companion object {
        /** Atlas cell in pixels: large enough to stay crisp when scaled onto a 1440p screen. */
        private const val PX_W = 30
        private const val PX_H = 38
        private const val COLS = 16
        private const val BATCH = 3000
        private val BOUNDS = Rect(0, 0, PX_W, PX_H)

        /** Tone ramp first (dim to dense), then slope strokes, then scramble noise. */
        private const val CHARS = ".:-=+*#%@" + "/\\|_" + "<>{}[]$&?17~^;!0"
        const val RAMP = 9
        const val SLASH = 9
        const val BACKSLASH = 10
        const val UNDERSCORE = 12
        const val NOISE = 13
        val NOISE_COUNT = CHARS.length - NOISE
    }
}
