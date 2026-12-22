package dev.sush.phosphor.render

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint

/**
 * A [Surface3] that can paint a range of its rows, so one sheet can pass behind and in front of
 * another. Fade the border vertices to alpha 0 for a smooth outline; a wider fade reads as lens blur.
 */
internal class SilkMesh(cols: Int, rows: Int) {
    val surface = Surface3(cols, rows)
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

    /** Paint the cells between rows [from] and [to] with the vertex colors. */
    fun draw(canvas: Canvas, paint: Paint, from: Int = 0, to: Int = surface.rows - 1) {
        if (to <= from) return
        paint.shader = null
        paint.color = Color.WHITE
        if (canvas.supportsVertices()) {
            canvas.drawVertices(Canvas.VertexMode.TRIANGLES, surface.screen.size, surface.screen, 0, null, 0,
                surface.colors, 0, indices, from * perRow, (to - from) * perRow, paint)
        } else {
            for (at in 0 until surface.count) surface.hidden[at] = at / surface.cols !in from..to
            surface.draw(canvas, paint)
        }
    }
}
