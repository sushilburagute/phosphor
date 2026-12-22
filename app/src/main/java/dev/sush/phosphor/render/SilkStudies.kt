package dev.sush.phosphor.render

import android.graphics.Canvas

/** Woven light and film burns. */
internal class SilkStudies(k: RenderKit) {
    private val ribbons = SilkRibbons(k)
    private val leak = LeakFilm(k)

    fun silk(c: Canvas, f: Frame) = ribbons.draw(c, f)

    fun film(c: Canvas, f: Frame) = leak.draw(c, f)

    fun release() = leak.release()
}
