package dev.sush.phosphor.render

import android.graphics.Canvas

/** Aurora clock: aurora should drift rather than dance. */
internal val Frame.sky: Float get() = t * 0.34f

/** The two horizon scenes: curtains of aurora over a fjord, and a low sun behind terraced land. */
internal class AuroraScene(k: RenderKit) {
    private val curtains = AuroraCurtains(k)
    private val land = AuroraLand(k, curtains)
    private val sunlight = SolsticeLight(k)

    fun draw(canvas: Canvas, f: Frame, solstice: Boolean) {
        if (solstice) sunlight.draw(canvas, f, f.sunX) else land.draw(canvas, f)
    }

    fun release() {
        curtains.release()
        land.release()
        sunlight.release()
    }
}
