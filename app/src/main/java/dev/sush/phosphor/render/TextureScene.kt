package dev.sush.phosphor.render

import android.graphics.Canvas
import dev.sush.phosphor.model.Scene

internal class TextureScene(k: RenderKit, halftone: Halftone) {
    private val silk = TextureSilk(k, halftone)
    private val basalt = TextureBasalt()
    private val pixels = TexturePixelWeave()

    fun draw(canvas: Canvas, f: Frame, id: Scene) {
        when (id) {
            Scene.SATIN -> silk.draw(canvas, f)
            Scene.PIXELS -> pixels.draw(canvas, f)
            Scene.BASALT -> basalt.draw(canvas, f)
            else -> error("Unexpected texture: $id")
        }
    }

    fun release() {
        silk.release()
        basalt.release()
        pixels.release()
    }
}
