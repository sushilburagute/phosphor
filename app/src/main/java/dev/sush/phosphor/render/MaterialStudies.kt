package dev.sush.phosphor.render

import android.graphics.Canvas

/** Print studies: a surveyed landscape and a two-ink halftone of lit forms. */
internal class MaterialStudies(k: RenderKit) {
    private val survey = TextureTopography(k)
    private val print = TextureHalftone()

    fun topography(canvas: Canvas, f: Frame) = survey.draw(canvas, f)

    fun halftone(canvas: Canvas, f: Frame) = print.draw(canvas, f)

    fun release() {
        survey.release()
        print.release()
    }
}
