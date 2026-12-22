package dev.sush.phosphor.render

import android.content.res.Configuration
import android.content.res.Resources
import android.graphics.*
import android.os.SystemClock
import dev.sush.phosphor.model.Lighting
import dev.sush.phosphor.model.WallpaperSettings
import java.time.ZonedDateTime
import kotlin.math.*

/** One instance per surface. Gradients and local time are reused between frames. */
internal class StudioEffects {
    var weatherCode: Int? = null
    var coordinates: Pair<Double, Double>? = null
        set(value) {
            if (field != value) minute = -1
            field = value
        }
    var batteryPercent: Int? = null
    var charging = false
    private val brush = Paint(Paint.ANTI_ALIAS_FLAG)
    private var edgeHeight = 0f
    private var top: Shader? = null
    private var bottom: Shader? = null
    private var middle: Shader? = null
    private var minute = -1L
    private var tint = 0
    private var localTint = 0
    private var season = 0
    private val started = LongArray(5) { -1000L }
    private val x = FloatArray(5)
    private val y = FloatArray(5)
    private var cursor = 0

    fun ripple(nx: Float, ny: Float, now: Long) {
        if (now - started[cursor] < 65L) return
        cursor = (cursor + 1) % started.size
        started[cursor] = now
        x[cursor] = nx
        y[cursor] = ny
    }

    fun moving(now: Long) = now - started[cursor] in 0..850L

    fun draw(canvas: Canvas, h: Float, s: WallpaperSettings, accent: Int, time: Float) {
        if (s.solarLighting || s.seasonal || s.lighting == Lighting.DAYLIGHT) {
            val key = System.currentTimeMillis() / 60000
            if (minute != key) {
                minute = key
                val now = ZonedDateTime.now()
                localTint = daylightTint(now.hour + now.minute / 60f)
                tint = coordinates?.let { solarTint(solarAltitude(now, it.first, it.second)) } ?: localTint
                val warmth = cos((now.dayOfYear - 172) * 2 * PI / 365.25).toFloat() *
                    if ((coordinates?.first ?: 0.0) < 0.0) -1f else 1f
                season = RenderKit.alpha(RenderKit.mix(0xFF4453B3.toInt(), 0xFFDF7431.toInt(), .5f + .5f * warmth), 22)
            }
            if (s.seasonal) canvas.drawColor(season)
            if (s.solarLighting) canvas.drawColor(tint)
        }
        when (s.lighting) {
            Lighting.DAYLIGHT -> if (!s.solarLighting) canvas.drawColor(localTint)
            Lighting.SYSTEM -> if (Resources.getSystem().configuration.uiMode and
                Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES) canvas.drawColor(0x55030A1D)
            Lighting.ORIGINAL -> Unit
        }
        if (s.weather) weatherCode?.let { code ->
            when (code) {
                0, 1 -> canvas.drawColor(0x16FFB85B)
                in 2..49 -> canvas.drawColor(0x3643516A)
                else -> {
                    canvas.drawColor(0x39142548)
                    val snow = code in 71..77 || code in 85..86
                    brush.color = 0x668EBEEB
                    brush.style = Paint.Style.FILL
                    brush.strokeWidth = 1.8f
                    for (i in 0..89) {
                        val seed = RenderKit.hash(i + 91)
                        val speed = .65f + (seed and 255) / 400f
                        val py = ((seed % 1901) / 1901f + time * speed * (if (snow) .06f else .46f)) % 1f * (h + 50f)
                        val px = ((seed ushr 9) % 1100) - py * .04f
                        if (snow) canvas.drawCircle(px, py, speed * 3, brush)
                        else canvas.drawLine(px, py, px + 1f, py - 28f * speed, brush)
                    }
                }
            }
        }
        if (s.touch && !s.reducedMotion) {
            val now = SystemClock.uptimeMillis()
            brush.color = accent
            for (i in started.indices) {
                val t = (now - started[i]) / 850f
                if (t !in 0f..1f) continue
                brush.style = Paint.Style.STROKE
                brush.strokeWidth = 2f + 8f * (1f - t)
                brush.alpha = (150 * (1f - t) * (1f - t)).toInt()
                val cx = x[i] * 1000f
                val cy = y[i] * h
                val wave = sqrt(t)
                canvas.drawCircle(cx, cy, 14f + 225f * wave, brush)
                // A moving finger leaves a short trail. Each wave pushes a spray of light outward.
                val previous = (i + started.size - 1) % started.size
                if (started[i] - started[previous] in 1L..110L) {
                    brush.strokeWidth = 3f * (1f - t)
                    canvas.drawLine(x[previous] * 1000f, y[previous] * h, cx, cy, brush)
                }
                brush.style = Paint.Style.FILL
                for (p in 0 until 18) {
                    val seed = RenderKit.hash(p + 811 * i)
                    val a = (seed and 1023) * .006136f
                    val distance = (50f + (seed ushr 12 and 127)) * wave
                    canvas.drawCircle(cx + cos(a) * distance, cy + sin(a) * distance,
                        1.5f + (seed ushr 24 and 3) * (1f - t), brush)
                }
            }
        }
        if (s.batteryReactive && !charging) batteryPercent?.let {
            canvas.drawColor(RenderKit.alpha(Color.BLACK, (84 * (100 - it.coerceIn(0,100))) / 100))
        }
        if (s.chargingGlow && charging) {
            brush.color = accent
            brush.style = Paint.Style.FILL
            for (i in 1..20) {
                brush.alpha = (5f + 3f * sin(time * 1.45f)).toInt()
                canvas.drawOval(500f - 31f * i, h - h * .009f * i, 500f + 31f * i, h + h * .009f * i, brush)
            }
        }
        // Estimate the light available to compete with text from the palette. No readback
        // of the surface, launcher contents or widget positions is necessary.
        val scrim = if (s.adaptiveContrast) .18f + .38f * Color.luminance(accent) else 0f
        if (s.shadeTop == 0f && s.shadeBottom == 0f && s.shadeWidgets == 0f && scrim == 0f) return
        if (edgeHeight != h) {
            edgeHeight = h
            top = LinearGradient(0f, 0f, 0f, h * .4f, Color.BLACK, 0, Shader.TileMode.CLAMP)
            bottom = LinearGradient(0f, h, 0f, h * .6f, Color.BLACK, 0, Shader.TileMode.CLAMP)
            // Even over the widget rows, then feathered into the clock and dock.
            middle = LinearGradient(0f, h * WIDGETS_TOP, 0f, h * WIDGETS_BOTTOM, intArrayOf(0, Color.BLACK, Color.BLACK, 0),
                floatArrayOf(0f, .2f, .8f, 1f), Shader.TileMode.CLAMP)
        }
        brush.style = Paint.Style.FILL
        brush.shader = top
        brush.alpha = (230 * max(s.shadeTop, scrim)).toInt()
        canvas.drawRect(0f, 0f, 1000f, h * .4f, brush)
        brush.shader = bottom
        brush.alpha = (230 * max(s.shadeBottom, scrim)).toInt()
        canvas.drawRect(0f, h * .6f, 1000f, h, brush)
        if (s.shadeWidgets > 0f) {
            brush.shader = middle
            brush.alpha = (230 * s.shadeWidgets.coerceAtMost(1f)).toInt()
            canvas.drawRect(0f, h * WIDGETS_TOP, 1000f, h * WIDGETS_BOTTOM, brush)
        }
        brush.shader = null
    }

    private companion object {
        const val WIDGETS_TOP = .18f
        const val WIDGETS_BOTTOM = .88f
    }
}

/** Sine of approximate solar elevation. UTC + longitude avoids using the device's city or DST. */
internal fun solarAltitude(now: ZonedDateTime, latitude: Double, longitude: Double): Float {
    val utc = now.withZoneSameInstant(java.time.ZoneOffset.UTC)
    val cycle = 2 * PI * (utc.dayOfYear - 81) / 365.25
    val declination = Math.toRadians(23.44) * sin(cycle)
    val correction = 9.87 * sin(2 * cycle) - 7.53 * cos(cycle) - 1.5 * sin(cycle)
    val angle = Math.toRadians((utc.hour * 60 + utc.minute + correction) / 4 + longitude - 180)
    val lat = Math.toRadians(latitude)
    return (sin(lat) * sin(declination) + cos(lat) * cos(declination) * cos(angle)).toFloat()
}

internal fun daylightTint(hour: Float) = solarTint(cos((hour - 12) * PI / 12).toFloat())

private fun solarTint(sun: Float): Int {
    val warmth = exp(-12f * sun * sun)
    return RenderKit.mix(0xFF071135.toInt(), 0xFFFF763E.toInt(), warmth).let {
        RenderKit.alpha(it, (90f * max(0f, -sun) + 45f * warmth).toInt())
    }
}
