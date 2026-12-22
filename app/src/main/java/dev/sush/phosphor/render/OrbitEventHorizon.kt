package dev.sush.phosphor.render

import android.graphics.Canvas

internal class OrbitEventHorizon(private val orbit: OrbitKit) {
    private val k = orbit.k

    fun draw(canvas: Canvas, f: Frame) {
        orbit.stars(canvas, f, 200, 0f, f.h, 0.2f)
        k.glow(canvas, k.glowA, 500f + f.shiftX(1f), f.h * .5f, 400f, 400f, 120)
    }

    fun release() = Unit
}
