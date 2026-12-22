package dev.sush.phosphor.render

import android.graphics.Canvas
import android.graphics.Paint

/**
 * A cloth surface: a [Surface3] plus texture coordinates, so threads and print screens are
 * shaded by the same vertices as the fabric. Fade the border vertices to alpha 0 for a smooth
 * outline; a wider fade reads as lens blur.
 */
internal class SilkMesh(cols: Int, rows: Int) {
    val surface = Surface3(cols, rows)
    val texs = FloatArray(surface.count * 2)
    private val perRow = (cols - 1) * 6
    private val indices = ShortArray(perRow * (rows - 1))

    init {
        var n = 0
        for (j in 0 until rows - 1) for (i in 0 until cols - 1) {
            val a = j * cols + i
            indices[n++] = a.toShort(); indices[n++] = (a + 1).toShort(); indices[n++] = (a + cols + 1).toShort()
            indices[n++] = a.toShort(); indices[n++] = (a + cols + 1).toShort(); indices[n++] = (a + cols).toShort()
        }
    }

    /** Point the normals at the viewer. Only valid for surfaces that never face away. */
    fun faceViewer() = with(surface) {
        normals()
        for (at in 0 until count) if (nz[at] > 0f) { nx[at] = -nx[at]; ny[at] = -ny[at]; nz[at] = -nz[at] }
    }

    /**
     * Rows [from] until [to], with the paint's shader sampled at [texs] and multiplied by [colors].
     * Canvases without meshes get the plain shading, or nothing when [overlay] is set.
     */
    fun draw(canvas: Canvas, paint: Paint, colors: IntArray = surface.colors, from: Int = 0,
             to: Int = surface.rows - 1, overlay: Boolean = false) {
        if (to <= from) return
        if (canvas.supportsVertices()) {
            canvas.drawVertices(Canvas.VertexMode.TRIANGLES, surface.screen.size, surface.screen, 0,
                if (paint.shader != null) texs else null, 0, colors, 0, indices, from * perRow, (to - from) * perRow, paint)
        } else if (!overlay) {
            for (at in 0 until surface.count) surface.hidden[at] = at / surface.cols !in from..to
            surface.draw(canvas, paint)
        }
    }
}
