package dev.sush.phosphor.render

import android.graphics.Canvas

/** The two atmospheric scenes: printed clouds at daybreak and rolling water at blue hour. */
internal class GradientScene(k: RenderKit) {
    private val clouds = GradientClouds()
    private val water = GradientWater(k)

    fun draw(canvas: Canvas, f: Frame, silk: Boolean) = if (silk) water.draw(canvas, f) else clouds.draw(canvas, f)

    fun release() {
        clouds.release()
        water.release()
    }
}
