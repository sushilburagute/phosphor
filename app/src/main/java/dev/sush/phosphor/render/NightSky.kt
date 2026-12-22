package dev.sush.phosphor.render

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import dev.sush.phosphor.render.RenderKit.Companion.alpha
import dev.sush.phosphor.render.RenderKit.Companion.fraction
import dev.sush.phosphor.render.RenderKit.Companion.mix
import dev.sush.phosphor.render.RenderKit.Companion.smooth
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** Meteors fall through a deep sky toward the viewer and light three alpine ranges below. */
internal class NightSky(private val k: RenderKit) {
    private val ranges = Array(3) { NightSkyRange(it) }
    private val river = NightSkyRiver()
    private val sparks = SparkBatch(STARS + RIVER_STARS, LEVELS * TINTS)
    private val embers = SparkBatch(METEORS * EMBERS, LEVELS * TINTS)
    private val tails = Array(METEORS) { Surface3(TAIL_COLS, TAIL_ROWS) }
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1.5f }
    private val lights = FloatArray(METEORS * 4)
    private val tints = IntArray(TINTS)
    private val firs = Path()
    private var needles = FloatArray(0)
    private var needleCount = 0
    private var firKey = 0L
    private val mist = ReliefBuffer()
    private var mistKey = 0
    private var skyKey = 0L
    private var sky: Shader? = null
    private var floor: Shader? = null
    // Screen position and scale of the point last asked of [flight].
    private var px = 0f; private var py = 0f; private var near = 0f

    fun starfall(c: Canvas, f: Frame) {
        val h = f.h
        val time = f.t * f.amount
        val slope = -.83f + f.composition * 1.04f
        val glow = .08f + .92f * smooth(f.reveal)
        val warmth = if (f.liveColors) .5f + .5f * sin(time * .39f) else 0f
        shaders(f)
        ink.shader = sky
        c.drawRect(0f, h * SKY_TOP, 1000f, h * .8f, ink)
        ink.shader = null
        // Dusk is nearly over behind the right-hand peaks.
        k.glow(c, k.glowB, 760f + f.shiftX(.2f), h * .765f, 640f, h * .15f, ((88 + warmth * 74) * glow).toInt(), RenderKit.Mode.SCREEN)
        val sound = f.audio(.2f)
        river.draw(c, f, slope, glow * (1f + .5f * sound), warmth)
        stars(c, f, slope, time, glow)
        val lit = meteors(c, f, slope, time, warmth, glow)

        ink.shader = floor
        c.drawRect(0f, h * .74f, 1000f, h, ink)
        ink.shader = null
        val flash = mix(Color.WHITE, mix(f.c1, f.c2, .35f + .4f * warmth), .5f)
        for (layer in ranges.indices) {
            val depth = .32f + layer * .36f
            val dx = f.shiftX(depth); val dy = f.shiftY(depth * .7f)
            ranges[layer].draw(c, f, dx, dy)
            ranges[layer].light(c, k, lights, lit, flash, dx, dy)
            valley(c, f, layer, time, warmth, glow, lit, dx, dy)
        }
        forest(c, f)
    }

    private fun shaders(f: Frame) {
        val key = ((f.c0.toLong() * 31 + f.c1) * 31 + f.c2) * 31 + f.h.toBits()
        if (sky != null && key == skyKey) return
        skyKey = key
        sky = LinearGradient(0f, f.h * SKY_TOP, 0f, f.h * .78f,
            intArrayOf(alpha(f.c0, 0), mix(f.c0, f.c1, .12f), mix(f.c0, f.c1, .27f), mix(f.c0, f.c1, .52f)),
            floatArrayOf(0f, .3f, .66f, 1f), Shader.TileMode.CLAMP)
        val air = mix(f.c0, f.c1, .42f)
        floor = LinearGradient(0f, f.h * .74f, 0f, f.h, intArrayOf(alpha(air, 0), air, mix(f.c0, f.c1, .12f), f.c0),
            floatArrayOf(0f, .12f, .5f, 1f), Shader.TileMode.CLAMP)
    }

    /**
     * Two populations share one batch: a volume the camera travels through, and the river, whose
     * stars crowd toward its spine at several distances.
     */
    private fun stars(c: Canvas, f: Frame, slope: Float, time: Float, glow: Float) {
        tints[0] = mix(f.c1, Color.WHITE, .82f); tints[1] = mix(f.c1, Color.WHITE, .3f); tints[2] = mix(f.c2, Color.WHITE, .35f)
        val h = f.h
        sparks.start()
        val free = (STARS * (.28f + .72f * f.detail)).toInt()
        for (i in 0 until free) {
            val depth = (fraction((i + 912) xor f.seed) + time * .038f) % 1f
            val scale = 1f / (1.08f - .54f * depth)
            val x = 480f + (fraction((i + 42) xor f.seed) - .5f) * 1280f * scale + f.shiftX(depth * 1.65f)
            val y = h * (.42f + (fraction((i + 521) xor f.seed) - .5f) * 1.05f * scale) + f.shiftY(depth)
            if (x !in -5f..1005f || y !in -5f..h * .78f) continue
            // Stars fade at both planes before their depth wraps.
            val fade = smooth(depth * 8f) * smooth((1f - depth) * 9f)
            val light = fade * (.8f + .2f * sin(time * 1.7f + i)) * (.24f + .76f * depth * depth)
            star(x, y, light, if (i % 13 == 0) 2 else if (i % 3 == 0) 1 else 0)
            if (i % 97 == 0) {
                k.glow(c, k.glowA, x, y, 22f, 22f, (150 * light * glow).toInt())
                k.glow(c, k.glowWhite, x, y, 6f, 6f, (220 * light * glow).toInt())
            }
        }
        val turn = atan(slope)
        val cs = cos(turn); val sn = sin(turn)
        val fit = river.width(f)
        val packed = (RIVER_STARS * (.3f + .7f * f.detail)).toInt()
        for (i in 0 until packed) {
            val depth = fraction(i * 7 + 3 xor f.seed)
            val u = ((fraction(i * 11 + 61 xor f.seed) + time * .0016f * (1f + depth)) % 1f - .5f) * 1900f
            val side = fraction(i * 5 + 17 xor f.seed) + fraction(i * 13 + 29 xor f.seed) + fraction(i * 17 + 41 xor f.seed) - 1.5f
            val v = side * fit * .92f
            val x = 500f + u * cs - v * sn + f.shiftX(.25f + .9f * depth)
            val y = h * RIVER_Y + u * sn + v * cs + f.shiftY(.2f + .6f * depth)
            if (x !in 0f..1000f || y !in 0f..h * .78f) continue
            val hidden = river.dust(u, v / fit)
            val light = (.24f + .7f * fraction(i * 19 + 5).pow(4f)) * (1f - .85f * hidden) * (.85f + .15f * sin(time * 2.3f + i))
            star(x, y, light, if (i % 6 == 0) 2 else if (i % 4 == 0) 1 else 0)
        }
        sparks.sort()
        for (tint in 0 until TINTS) for (level in 0 until LEVELS) {
            val u = (level + 1f) / LEVELS
            sparks.draw(c, tint * LEVELS + level, 1f + 2.9f * u * u, alpha(tints[tint], ((38 + 217 * u) * glow).toInt()))
        }
    }

    private fun star(x: Float, y: Float, light: Float, tint: Int) {
        val level = (light * LEVELS).toInt()
        if (light > .03f) sparks.add(x, y, tint * LEVELS + level.coerceAtMost(LEVELS - 1))
    }

    /** Each meteor flies a straight line in space, so it gathers size and speed as it nears. */
    private fun flight(f: Frame, i: Int, slope: Float, p: Float) {
        val far = 2.9f
        val close = .95f
        val z = far + (close - far) * p
        // Interpolate in the world, then divide by distance.
        val x = (690f * far * (1f - p) - 960f * close * p) / z
        // The paths spread out from one radiant beyond the upper right corner.
        val lane = (i * 3 % METEORS * .092f - .3f) * f.h
        val y = (lane * .5f * far * (1f - p) + lane * 1.16f * close * p) / z
        near = close / z
        px = 500f + x
        py = f.h * .46f + y + x * slope
    }

    /** Returns how many meteors shed light on the ground, after writing them into [lights]. */
    private fun meteors(c: Canvas, f: Frame, slope: Float, time: Float, warmth: Float, glow: Float): Int {
        var lit = 0
        val pace = 1f / sqrt(1f + slope * slope)
        embers.start()
        for (i in 0 until METEORS) {
            val chance = fraction((i + 380) xor f.seed)
            val phase = (time * (.11f + .11f * chance) + i * .383f + .3f) % 1f
            val p = phase * 1.12f
            val burn = smooth(phase * 6f) * smooth((1f - phase) * 5f) * glow
            if (burn <= .01f) continue
            val sound = f.audio(.12f + i * .17f)
            // Air catches it late, so the flare peaks two thirds of the way down.
            val flare = 1f + .5f * exp(-(phase - .66f) * (phase - .66f) * 60f)
            val reach = (.19f + .13f * chance) * (8.4f.pow(f.depth) + .7f * sound) * pace.pow(.4f)
            val cool = i % 2 == 0
            val hot = if (cool) f.c1 else f.c2
            val trail = mix(if (cool) f.c2 else f.c1, f.c2, warmth * .8f)
            val mesh = tails[i]
            for (row in 0 until TAIL_ROWS) {
                val s = (row / (TAIL_ROWS - 1f)).pow(1.35f)
                flight(f, i, slope, p - reach * s * smooth(phase * 4f + .25f))
                val x = px; val y = py
                flight(f, i, slope, p - reach * s - .004f)
                val dx = x - px; val dy = y - py
                val n = 1f / sqrt(dx * dx + dy * dy).coerceAtLeast(1e-4f)
                val round = if (row == 0) .15f else if (row == 1) .8f else 1f
                val half = (3f + 22f * near.pow(1.4f)) * (1f - s).pow(.8f) * round * (.8f + .3f * flare * burn)
                val fade = (1f - s).pow(1.5f) * burn
                for (col in 0 until TAIL_COLS) {
                    val across = ACROSS[col]
                    val at = row * TAIL_COLS + col
                    mesh.screen[at * 2] = x - dy * n * half * across
                    mesh.screen[at * 2 + 1] = y + dx * n * half * across
                    mesh.colors[at] = when (col) {
                        3 -> alpha(mix(Color.WHITE, hot, s * 2.4f), (255 * fade).toInt())
                        2, 4 -> alpha(mix(mix(Color.WHITE, hot, .35f + s * 2f), trail, smooth(s * 1.6f)), (150 * fade).toInt())
                        1, 5 -> alpha(trail, (54 * fade).toInt())
                        else -> alpha(trail, 0)
                    }
                }
            }
            k.additive(ink, true)
            mesh.draw(c, ink)
            k.reset(ink)
            // Fragments shed along the path cool from white and fall behind.
            for (e in 0 until EMBERS) {
                val s = fraction(e * 13 + i * 71)
                val age = (s + time * .5f) % 1f
                flight(f, i, slope, p - reach * age * .75f)
                val spread = (fraction(e * 29 + i * 31) - .5f) * 34f * near * age
                val light = burn * (1f - age) * near * (.5f + .5f * fraction(e * 7 + i))
                if (light > .05f) embers.add(px + spread * .4f, py + spread + 12f * age * age * near,
                    (if (cool) 1 else 2) * LEVELS + (light * LEVELS).toInt().coerceIn(0, LEVELS - 1))
            }
            flight(f, i, slope, p)
            val size = (9f + 26f * near.pow(1.5f)) * flare
            k.glow(c, if (cool) k.glowA else k.glowB, px, py, size * 3.4f, size * 3.4f, (105 * burn).toInt(), RenderKit.Mode.SCREEN)
            k.glow(c, k.glowWhite, px, py, size * .8f, size * .8f, (255 * burn).toInt(), RenderKit.Mode.SCREEN)
            val drop = py / f.h
            if (px in -260f..1260f && drop > .3f) {
                lights[lit * 4] = px; lights[lit * 4 + 1] = py
                lights[lit * 4 + 2] = burn * flare * (.35f + 1.1f * near) * smooth((drop - .28f) * 4f) * (1f + .6f * sound)
                lights[lit * 4 + 3] = 150f + 150f * near
                lit++
            }
        }
        embers.sort()
        for (tint in 1 until TINTS) for (level in 0 until LEVELS) {
            val u = (level + 1f) / LEVELS
            embers.draw(c, tint * LEVELS + level, 1.2f + 3f * u, alpha(tints[tint], (60 + 190 * u).toInt()), k)
        }
        return lit
    }

    /** Fog drifts along the valley in front of each range and glows when a meteor passes. */
    private fun valley(c: Canvas, f: Frame, layer: Int, time: Float, warmth: Float, glow: Float, lit: Int, dx: Float, dy: Float) {
        val h = f.h
        val key = mix(f.c0, f.c1, .7f)
        if (mist.ensure(MIST_W, MIST_H) || key != mistKey) { mistKey = key; condense(mix(key, Color.WHITE, .12f)) }
        val level = h * MIST_Y[layer] + dy
        val tall = h * .062f
        val travel = (time * (9f + 5f * layer) + layer * 730f) % MIST_SPAN
        ink.alpha = MIST_ALPHA[layer]
        var left = -MIST_SPAN * .5f - travel + dx
        while (left < 1000f) {
            if (left + MIST_SPAN > 0f) mist.draw(c, left, level - tall, left + MIST_SPAN + 1f, level + tall, ink)
            left += MIST_SPAN
        }
        ink.alpha = 255
        if (layer == 2) return
        k.glow(c, k.glowB, 700f + 130f * sin(time * .18f + layer) + dx, level, 520f, tall * .8f,
            ((14 + warmth * (62 - 18 * layer)) * glow).toInt(), RenderKit.Mode.SCREEN)
        for (i in 0 until lit) {
            val gap = abs(level - lights[i * 4 + 1]) / (lights[i * 4 + 3] * 2.6f)
            val power = lights[i * 4 + 2] / (1f + gap * gap * 3f)
            k.glow(c, if (warmth > .5f) k.glowB else k.glowA, lights[i * 4] + dx * .5f, level, 210f + 90f * gap, tall * .75f,
                (120 * power).toInt(), RenderKit.Mode.SCREEN)
        }
    }

    /** One tile of fog that repeats across. White is the density, alpha feathers the strip. */
    private fun condense(color: Int) {
        val noise = SpaceNoise(977)
        for (y in 0 until MIST_H) {
            val v = y / (MIST_H - 1f) * 2f - 1f
            for (x in 0 until MIST_W) {
                // Every octave spans whole periods of the noise lattice, so the ends meet.
                val u = x * 8f / MIST_W
                var sum = 0f; var amp = .5f; var freq = 1
                for (o in 0 until 4) {
                    val at = u * freq
                    val wrap = 8f * freq
                    val a = noise.sample(at, v * 1.6f * freq + o * 9f); val b = noise.sample(at - wrap, v * 1.6f * freq + o * 9f)
                    sum += amp * (a + (b - a) * at / wrap); amp *= .55f; freq *= 2
                }
                val body = smooth((sum * 1.5f - .42f - v * v * 1.05f + .3f * v) * 1.9f)
                mist.pixels[y * MIST_W + x] = alpha(color, (255 * body * (1f - v * v)).toInt())
            }
        }
        mist.commit()
    }

    private fun slopeY(x: Float, h: Float) = h * (.968f - .05f * smooth(abs(x - 520f) / 560f) + .006f * sin(x * .013f))

    /** Firs on the nearest slope frame the valley and give the peaks their size. */
    private fun forest(c: Canvas, f: Frame) {
        val key = f.h.toBits().toLong() * 31 + f.seed
        if (needleCount == 0 || key != firKey) { firKey = key; grow(f) }
        c.save()
        c.translate(f.shiftX(1.5f), f.shiftY(1f))
        ink.color = mix(f.c0, Color.BLACK, .5f)
        c.drawPath(firs, ink)
        rim.color = mix(f.c0, f.c1, .34f)
        c.drawLines(needles, 0, needleCount, rim)
        c.restore()
        ink.color = Color.BLACK
    }

    private fun grow(f: Frame) {
        val h = f.h
        if (needles.isEmpty()) needles = FloatArray(TREES * TIERS * 4)
        needleCount = 0
        firs.rewind()
        firs.moveTo(-90f, h + 90f)
        for (i in 0..59) { val x = -90f + i * 20f; firs.lineTo(x, slopeY(x, h)) }
        firs.lineTo(1090f, h + 90f)
        firs.close()
        val fit = (h / 2167f).coerceAtMost(1f).pow(.75f)
        for (i in 0 until TREES) {
            val x = -80f + 1160f * (i + .8f * fraction(i * 7 + 2 xor f.seed)) / TREES
            val side = smooth((abs(x - 520f) - 90f) / 430f)
            val tall = (30f + 118f * side * (.45f + .55f * fraction(i * 13 + 4 xor f.seed)) + 26f * fraction(i * 3)) * fit
            val base = slopeY(x, h) + 6f
            val wide = tall * (.17f + .05f * fraction(i * 17))
            firs.moveTo(x, base - tall)
            for (step in 1..TIERS) {
                val u = step / TIERS.toFloat()
                val jag = .82f + .36f * fraction(i * 31 + step)
                firs.lineTo(x + wide * u * jag, base - tall * (1f - u) + 3f * fit)
                firs.lineTo(x + wide * u * .5f, base - tall * (1f - u) - 1f)
            }
            for (step in TIERS downTo 1) {
                val u = step / TIERS.toFloat()
                val jag = .82f + .36f * fraction(i * 37 + step)
                val y = base - tall * (1f - u)
                firs.lineTo(x - wide * u * .5f, y - 1f)
                firs.lineTo(x - wide * u * jag, y + 3f * fit)
                if (step < TIERS) {
                    // Moonlight rests on the left end of every bough.
                    needles[needleCount++] = x - wide * u * jag; needles[needleCount++] = y + 3f * fit
                    needles[needleCount++] = x - wide * u * .3f; needles[needleCount++] = y - tall * .035f
                }
            }
            firs.close()
        }
    }

    fun release() {
        for (range in ranges) range.release()
        river.release()
        mist.release()
        sky = null; floor = null
        needleCount = 0
    }

    private companion object {
        const val SKY_TOP = .26f
        const val METEORS = 7
        const val TAIL_COLS = 7
        const val TAIL_ROWS = 26
        const val EMBERS = 22
        const val STARS = 1300
        const val RIVER_STARS = 2600
        const val LEVELS = 8
        const val TINTS = 3
        const val TREES = 58
        const val TIERS = 9
        const val MIST_W = 320
        const val MIST_H = 48
        const val MIST_SPAN = 1500f
        const val RIVER_Y = NightSkyRiver.CENTER
        val ACROSS = floatArrayOf(-1f, -.52f, -.16f, 0f, .16f, .52f, 1f)
        val MIST_Y = floatArrayOf(.768f, .826f, .885f)
        val MIST_ALPHA = intArrayOf(205, 170, 84)
    }
}

/**
 * The river of starlight, baked in its own frame: along the band and across it. The dust sits in
 * front of the glow and is drawn separately, so the two slide apart as the camera moves.
 */
internal class NightSkyRiver {
    private val glow = ReliefBuffer()
    private val dust = ReliefBuffer()
    private var lane = FloatArray(0)
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    private var key = 0L

    fun width(f: Frame) = 330f * (f.h / 2167f).coerceIn(.3f, 1f).pow(.7f)

    fun draw(canvas: Canvas, f: Frame, slope: Float, strength: Float, warmth: Float) {
        val next = ((f.c0.toLong() * 31 + f.c1) * 31 + f.c2) * 31 + f.seed
        if (glow.ensure(W, H) or dust.ensure(W, H) || next != key) { key = next; bake(f) }
        val wide = width(f)
        val degrees = atan(slope) * 180f / PI.toFloat()
        for (layer in 0..1) {
            val depth = if (layer == 0) .22f else .62f
            canvas.save()
            canvas.translate(500f + f.shiftX(depth), f.h * CENTER + f.shiftY(depth))
            canvas.rotate(degrees)
            paint.alpha = ((if (layer == 0) 215f + 40f * warmth else 235f) * strength.coerceAtMost(1f)).toInt()
            val half = wide * if (layer == 0) SPREAD else DUST_SPREAD
            (if (layer == 0) glow else dust).draw(canvas, -LENGTH / 2f, -half, LENGTH / 2f, half, paint)
            canvas.restore()
        }
        paint.alpha = 255
    }

    /** How much the dust hides at [u] units along the band and [v] band widths across it. */
    fun dust(u: Float, v: Float): Float {
        if (lane.isEmpty()) return 0f
        val x = ((u / LENGTH + .5f) * W).toInt().coerceIn(0, W - 1)
        val y = ((v / DUST_SPREAD * .5f + .5f) * H).toInt()
        if (y !in 0 until H) return 0f
        return lane[y * W + x]
    }

    private fun bake(f: Frame) {
        if (lane.isEmpty()) lane = FloatArray(W * H)
        val noise = SpaceNoise(211 + f.seed)
        val blue = mix(f.c1, Color.WHITE, .22f)
        val core = mix(mix(f.c2, f.c1, .22f), Color.WHITE, .42f)
        val pink = mix(f.c1, f.c2, .5f)
        val shade = mix(f.c0, Color.BLACK, .25f)
        for (layer in 0..1) for (y in 0 until H) for (x in 0 until W) {
            val spread = if (layer == 0) SPREAD else DUST_SPREAD
            val u = (x / (W - 1f) - .5f) * LENGTH / 330f
            val v = (y / (H - 1f) * 2f - 1f) * spread
            val bend = (noise.sample(u * .9f + 4f, 2f) - .5f) * .5f
            val warpX = noise.fractal(u * 1.7f + 9f, v * 1.7f + 3f) - .5f
            val warpY = noise.fractal(u * 1.7f + 27f, v * 1.7f + 13f) - .5f
            val puff = noise.fractal(u * 1.5f + warpX * 2.4f, v * 2.6f + warpY * 2.4f)
            val off = v - bend
            // The bulge swells where the band passes between the label rows.
            val bulge = exp(-(u - .55f) * (u - .55f) * .55f)
            val body = exp(-off * off * (4f - 1.7f * bulge))
            val light = (body * (.16f + 1.5f * (puff - .28f).coerceAtLeast(0f)) * (.62f + .75f * bulge)).coerceIn(0f, 1f)
            val fade = smooth((1f - abs(v) / spread) * 3f)
            val at = y * W + x
            if (layer == 0) {
                val warm = (exp(-off * off * 11f) * (.35f + .65f * bulge)).coerceIn(0f, 1f)
                val hue = mix(mix(blue, pink, smooth((noise.sample(u * 1.9f + 40f, v * 2f) - .55f) * 3f) * .5f), core, warm)
                glow.pixels[at] = alpha(hue, (235 * light * fade).toInt())
                continue
            }
            // Dark lanes run along the spine and send ragged fingers out across it.
            val vein = 1f - abs(2f * noise.fractal(u * 1.15f + warpY * 2.1f + 60f, v * 2.7f + warpX * 2.1f + 5f) - 1f)
            val spine = exp(-(off - .1f + warpX * .7f) * (off - .1f + warpX * .7f) * 26f)
            val dark = (smooth((vein - .76f) * 5f) * .55f * exp(-off * off * 3.2f) + spine * smooth((puff - .34f) * 3.2f) * .85f).coerceIn(0f, 1f)
            lane[at] = dark * fade
            dust.pixels[at] = alpha(shade, (225 * dark * fade).toInt())
        }
        glow.commit(); dust.commit()
    }

    fun release() {
        glow.release(); dust.release()
        lane = FloatArray(0)
    }

    companion object {
        const val CENTER = .44f
        private const val LENGTH = 2300f
        private const val SPREAD = 1.28f
        private const val DUST_SPREAD = .92f
        private const val W = 340
        private const val H = 128
    }
}
