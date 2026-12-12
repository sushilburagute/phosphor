package dev.sush.phosphor.render

import androidx.core.graphics.withTranslation
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import dev.sush.phosphor.model.WallpaperCatalog
import dev.sush.phosphor.model.WallpaperSettings
import kotlin.math.sin

/** Each preview or wallpaper thread owns its drawing state. No frame scheduler of its own. */
internal object StudioLayers {
    private class State {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        var light: RadialGradient? = null
        var accent = 0
        var radius = 0f
    }
    private val local = ThreadLocal.withInitial { State() }

    fun draw(canvas: Canvas, settings: WallpaperSettings, time: Float) {
        val state = local.get() ?: return
        val paint = state.paint
        if (canvas.width <= 0 || canvas.height <= 0) return
        val w = 1000f
        val h = w * canvas.height / canvas.width
        val t = if (settings.reducedMotion || settings.speed == 0f) 0f else time
        val colors = settings.resolvedColors(WallpaperCatalog.find(settings.presetId))
        val layers = settings.studioLayers
        if (layers and 1 != 0) {
            val radius = w * .86f
            if (state.accent != colors[1] || state.radius != radius) {
                state.radius = radius
                state.accent = colors[1]
                state.light = RadialGradient(0f, 0f, radius, colors[1], colors[1] and 0xffffff, Shader.TileMode.CLAMP)
            }
            paint.shader = state.light
            paint.alpha = 48
            canvas.withTranslation(w * (.18f + .64f * settings.composition), h * (.34f + .05f * sin(t * .18f))) {
                drawCircle(0f, 0f, radius, paint)
            }
            paint.shader = null
        }
        if (layers and 2 != 0) {
            paint.color = colors[2]
            for (i in 1..48) {
                val x = (i * .618034f + (settings.seed and 255) / 256f) % 1f
                val y = (i * .414214f + t * (.002f + .001f * (i % 4))) % 1f
                paint.alpha = (128 * sin(y * 3.14159f)).toInt().coerceIn(0, 128)
                canvas.drawCircle(w * x, h * (1f - y), w * (.0006f + i % 4 * .0006f), paint)
            }
        }
        if (layers and 4 != 0) {
            paint.color = 0x0bffffff
            val step = (w / 240f).coerceAtLeast(3f)
            paint.strokeWidth = step * .25f
            var x = 0f
            while (x < w) {
                canvas.drawLine(x, 0f, x, h, paint)
                x += step
            }
            paint.color = 0x24000000
            var y = 0f
            while (y < h) {
                canvas.drawLine(0f, y, w, y, paint)
                y += step
            }
        }
    }
}
