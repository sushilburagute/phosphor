package dev.sush.phosphor.render

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import androidx.core.graphics.withTranslation
import dev.sush.phosphor.render.RenderKit.Companion.fraction
import dev.sush.phosphor.render.RenderKit.Companion.mix
import dev.sush.phosphor.render.RenderKit.Companion.smooth
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

internal val Frame.sunX get() = 610f + sin(t * .23f) * 128f * amount + shiftX(.32f) + 176f * variation(645)
internal val Frame.sunY get() = h * .68f + shiftY(.32f) - minOf(74f, h * .047f) *
    (.65f + .38f * sin(t * .23f + 1.57f) * amount + depth * 2.6f)

/**
 * A low sun behind terraced land. Light leaves the drawn disc along a polar map of what stands
 * in its way: ridge crests and thin cloud. The same map lights the sky, the dusty air in front
 * of the ridges and, through [SolsticeLand], the ground.
 */
internal class SolsticeLight(private val kit: RenderKit) {
    private val stars = AuroraStars(kit)
    private val land = SolsticeLand(kit)
    private val noise = SpaceNoise(1903)
    private val sky = ReliefBuffer()
    private val dust = ReliefBuffer()
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private var disc: Shader? = null
    private var rose = 0
    private var amber = 0

    /** Light that gets through, by direction around the sun and distance from it. */
    private val open = FloatArray(ANGLES * RINGS)
    private var x = 0f; private var y = 0f; private var span = 1f

    fun draw(canvas: Canvas, f: Frame) {
        if (disc == null || rose != f.c1 || amber != f.c2) prepare(f.c1, f.c2)
        x = f.sunX; y = f.sunY
        val reveal = smooth(f.reveal)
        val beat = f.audio(.34f)
        // Live colors let the light cool to rose and warm to amber as the sun bobs.
        val warmth = if (f.liveColors) .5f + .5f * sin(f.t * .23f + 1.57f) * f.amount else .34f
        val glow = mix(f.c1, f.c2, .15f + .80f * warmth)
        span = f.h * (.30f + .05f * f.composition) * (1f + .35f * beat)
        land.place(f, x, glow, warmth, reveal)
        cast(f)
        air(canvas, f, glow, reveal * (1f + .5f * beat))
        stars.draw(canvas, f, .50f, .8f)
        sun(canvas, f, reveal)
        land.far(canvas, f, x, y, reveal)
        shafts(canvas, f, glow, reveal * (1f + .8f * beat))
        land.near(canvas, f)
    }

    /** Follow every direction out from the sun and keep what survives rock and cloud. */
    private fun cast(f: Frame) {
        val spread = 1f + .94f * f.composition
        val drift = f.t * f.amount
        for (a in 0 until ANGLES) {
            val angle = (a + .5f) / ANGLES * 2f * PI.toFloat() - PI.toFloat()
            val dx = sin(angle); val dy = -cos(angle)
            // Dust hangs in uneven sheets, so even open sky carries broad and narrow shafts.
            val u = angle / spread
            val broad = noise.sample(u * 4.6f + 40f + drift * .05f, drift * .10f + 5f)
            val fine = noise.sample(u * 17f + 90f - drift * .08f, drift * .13f)
            val shaft = smooth((broad * .46f + fine * .66f - .36f) / .40f)
            var through = 1f
            for (r in 0 until RINGS) {
                val d = (r + .5f) / RINGS * span * 2f
                val px = x + dx * d; val py = y + dy * d
                val step = span * 2f / RINGS
                if (py < land.shore) {
                    val rock = land.skyline(px) - py
                    if (rock < 0f) through *= exp(-step * .010f * smooth(-rock / 26f))
                }
                through *= exp(-step * .0042f * cloud(f, px, py))
                // Shafts are narrower than a cell beside the disc, where they melt into one glow.
                val split = smooth(d / (span * .42f))
                open[a * RINGS + r] = through * (.10f + .90f * (.42f + (shaft - .42f) * split))
            }
        }
    }

    /** Thin banks of cloud above the ridges, stretched along the horizon. */
    private fun cloud(f: Frame, px: Float, py: Float): Float {
        val v = (land.shore - py) / f.h
        val band = smooth((v - .07f) / .07f) * smooth((.36f - v) / .16f)
        if (band <= 0f) return 0f
        val n = noise.sample(px * .0042f + f.t * f.amount * .012f + 9f, py * .021f) * .62f +
            noise.sample(px * .012f - f.t * f.amount * .01f, py * .058f + 20f) * .38f
        return smooth((n - .50f) / .26f) * band
    }

    private fun light(dx: Float, dy: Float, distance: Float): Float {
        val a = (atan2(dx, -dy) / (2f * PI.toFloat()) + .5f) * ANGLES - .5f
        val r = (distance / (span * 2f) * RINGS - .5f).coerceIn(0f, RINGS - 1.001f)
        val left = kotlin.math.floor(a).toInt(); val u = a - left
        val i = Math.floorMod(left, ANGLES) * RINGS; val j = (Math.floorMod(left + 1, ANGLES)) * RINGS
        val ring = r.toInt(); val v = r - ring
        val near = open[i + ring] + (open[j + ring] - open[i + ring]) * u
        val far = open[i + ring + 1] + (open[j + ring + 1] - open[i + ring + 1]) * u
        return near + (far - near) * v
    }

    private fun air(canvas: Canvas, f: Frame, glow: Int, strength: Float) {
        val bottom = land.shore + 40f
        val cols = 100
        val rows = (bottom / 11f).roundToInt().coerceIn(40, 150)
        sky.ensure(cols, rows)
        val top = mix(f.c0, Color.BLACK, .80f)
        val low = mix(f.c0, f.c1, .30f)
        val gr = Color.red(glow) * strength; val gg = Color.green(glow) * strength; val gb = Color.blue(glow) * strength
        val pr = Color.red(f.c1) * strength; val pg = Color.green(f.c1) * strength; val pb = Color.blue(f.c1) * strength
        val size = 1f / span
        for (row in 0 until rows) {
            val py = (row + .5f) * bottom / rows
            val dusk = exp((py - bottom) / f.h * 5f)
            val r0 = Color.red(top) + (Color.red(low) - Color.red(top)) * dusk
            val g0 = Color.green(top) + (Color.green(low) - Color.green(top)) * dusk
            val b0 = Color.blue(top) + (Color.blue(low) - Color.blue(top)) * dusk
            for (col in 0 until cols) {
                val px = (col + .5f) * 1000f / cols
                val dx = px - x; val dy = py - y
                val d = sqrt(dx * dx + dy * dy)
                val s = d * size
                val beam = light(dx, dy, d) * exp(-s * 1.75f) * .62f
                // Light hugs the horizon, where there is most air to scatter it.
                val flat = sqrt(dx * dx * .22f + dy * dy * 2.6f) * size
                val halo = .22f * exp(-flat * 4.6f) + .17f * exp(-s * 7f)
                // Clouds catch it from below: bright toward the sun, dark behind.
                val c = cloud(f, px, py)
                var edge = 0f
                if (c > .01f) {
                    val m = 24f / d.coerceAtLeast(1f)
                    edge = (c - cloud(f, px - dx * m, py - dy * m)).coerceIn(-.4f, 1f) * exp(-s * 1.9f) * .55f + c * .05f * exp(-s)
                }
                val warm = beam * .62f + halo + edge.coerceAtLeast(0f)
                val cool = beam * .38f * (1f + s)
                val shade = 1f + edge.coerceAtMost(0f)
                val dither = fraction(row * 211 + col * 13) - .5f
                sky.pixels[row * cols + col] = -0x1000000 or
                    (Light3.shoulder((r0 + gr * warm + pr * cool) * shade + dither) shl 16) or
                    (Light3.shoulder((g0 + gg * warm + pg * cool) * shade + dither) shl 8) or
                    Light3.shoulder((b0 + gb * warm + pb * cool) * shade + dither)
            }
        }
        sky.commit()
        sky.draw(canvas, 0f, 0f, 1000f, bottom, ink)
    }

    /** A disc that darkens and reddens toward its limb, sinking into the haze on the horizon. */
    private fun sun(canvas: Canvas, f: Frame, reveal: Float) {
        val radius = minOf(74f, f.h * .047f)
        kit.glow(canvas, kit.glowB, x, y, radius * 2.5f, radius * 2.1f, (70f * reveal).toInt(), RenderKit.Mode.ADD)
        ink.shader = disc
        ink.alpha = (255f * reveal).toInt()
        canvas.withTranslation(x, y) {
            scale(radius, radius)
            drawCircle(0f, 0f, 1f, ink)
        }
        kit.reset(ink)
    }

    /** Dusty air in front of the ridges: the shafts continue down over the rock and the plain. */
    private fun shafts(canvas: Canvas, f: Frame, glow: Int, strength: Float) {
        val top = y - 110f; val bottom = land.shore + (f.h - land.shore) * .72f
        val cols = 84
        val rows = ((bottom - top) / 13f).roundToInt().coerceIn(16, 60)
        dust.ensure(cols, rows)
        for (row in 0 until rows) {
            val py = top + (row + .5f) * (bottom - top) / rows
            val ends = smooth((py - top) / 90f) * smooth((bottom - py) / (bottom - land.shore))
            for (col in 0 until cols) {
                val px = (col + .5f) * 1000f / cols
                val dx = px - x; val dy = py - y
                val d = sqrt(dx * dx + dy * dy)
                val v = light(dx, dy, d) * exp(-d / span * 2.3f) * ends * strength * .42f * smooth((d - 60f) / 70f)
                dust.pixels[row * cols + col] = RenderKit.alpha(glow, (v * 255f + fraction(row * 97 + col * 5)).toInt())
            }
        }
        dust.commit()
        kit.additive(ink, true)
        dust.draw(canvas, 0f, top, 1000f, bottom, ink)
        kit.reset(ink)
    }

    private fun prepare(first: Int, second: Int) {
        rose = first
        amber = second
        val gold = mix(amber, Color.WHITE, .62f)
        disc = RadialGradient(0f, 0f, 1f,
            intArrayOf(gold, mix(amber, Color.WHITE, .48f), mix(amber, Color.WHITE, .18f), mix(amber, rose, .38f), mix(amber, rose, .72f)),
            floatArrayOf(0f, .48f, .78f, .93f, 1f), Shader.TileMode.CLAMP)
    }

    fun release() {
        land.release()
        sky.release()
        dust.release()
        disc = null
    }

    private companion object {
        const val ANGLES = 180
        const val RINGS = 26
    }
}
