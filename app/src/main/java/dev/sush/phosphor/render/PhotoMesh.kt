package dev.sush.phosphor.render

import androidx.core.graphics.scale
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import kotlin.math.abs

/** A small, on-device foreground estimate for simple portraits and still lifes.
 * Sample the perimeter as background colors and feather the differences.
 * Pin the borders so the effect never uncovers the edge of the image. */
internal class PhotoMesh(bitmap: Bitmap) {
    private val n = 24
    private val side = n + 1
    private val vertices = FloatArray(side * side * 2)
    private val weight = FloatArray(side * side)

    init {
        val sample = bitmap.scale(side, side)
        val pixels = IntArray(side * side)
        sample.getPixels(pixels, 0, side, 0, 0, side, side)
        if (sample !== bitmap) sample.recycle()
        val edge = pixels.filterIndexed { i, _ -> i % side == 0 || i % side == n || i / side == 0 || i / side == n }
        val mask = FloatArray(pixels.size)
        for (i in pixels.indices) {
            val c = pixels[i]
            val distance = edge.minOf { b ->
                abs((c shr 16 and 255) - (b shr 16 and 255)) +
                    abs((c shr 8 and 255) - (b shr 8 and 255)) + abs((c and 255) - (b and 255))
            }
            mask[i] = ((distance - 28) / 100f).coerceIn(0f, 1f)
        }
        for (y in 1 until n) for (x in 1 until n) {
            val i = y * side + x
            for (dy in -1..1) for (dx in -1..1) weight[i] += mask[i + dy * side + dx] / 9f
        }
    }

    fun draw(canvas: Canvas, bitmap: Bitmap, rect: RectF, paint: Paint, dx: Float, dy: Float) {
        for (i in weight.indices) {
            vertices[2 * i] = rect.left + rect.width() * (i % side) / n + weight[i] * dx.coerceIn(-14f, 14f)
            vertices[2 * i + 1] = rect.top + rect.height() * (i / side) / n + weight[i] * dy.coerceIn(-14f, 14f)
        }
        canvas.drawBitmapMesh(bitmap, n, n, vertices, 0, null, 0, paint)
    }
}
