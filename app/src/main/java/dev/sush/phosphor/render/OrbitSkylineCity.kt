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
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin

/**
 * An invented town on a ground plane [EYE] units below the camera: a street grid on this side of
 * a bay, a spit of land on the left, a suspension bridge, and the suburbs of the far shore.
 */
internal class SkylineCity(private val k: RenderKit) {
    private val lampX = FloatArray(LAMPS); private val lampZ = FloatArray(LAMPS)
    private val lampTint = ByteArray(LAMPS)
    private val lampSize = FloatArray(LAMPS); private val lampRank = FloatArray(LAMPS)
    private var lamps = 0
    private val shoreX = FloatArray(SHORE); private val shoreZ = FloatArray(SHORE)
    private val towers = ArrayList<Tower>()
    private val sparks = SparkBatch(LAMPS + CARS, SLICES * TINTS * SIZES)
    private val water = ReliefBuffer()
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.BUTT }
    private val path = Path()
    private val corner = FloatArray(16)
    private val panes = Array(2) { FloatArray(PANES * 2) }
    private val paneCount = IntArray(2)
    private val dashes = Array(4) { FloatArray(SHORE * DASHES * 4) }
    private val dashCount = IntArray(4)
    private val cable = FloatArray(CABLE * 4 * 3)
    private val sum = FloatArray(3)
    private val tints = IntArray(TINTS)
    private var planKey = 0L
    private var groundKey = 0L
    private var ground: Shader? = null

    private class Tower(val x: Float, val z: Float, val w: Float, val d: Float, val h: Float, val id: Int)

    fun draw(canvas: Canvas, f: Frame, camera: Camera3, focal: Float, horizon: Float, ring: SkylineRing, glow: Float) {
        plan(f, focal)
        val key = ((f.c0.toLong() * 31 + f.c1) * 31 + f.c2) * 31 + f.h.toInt()
        if (ground == null || key != groundKey) {
            groundKey = key
            ground = LinearGradient(0f, 0f, 0f, f.h * .13f,
                intArrayOf(mix(f.c0, f.c1, .34f), mix(f.c0, f.c1, .12f), mix(f.c0, f.c1, .035f)),
                floatArrayOf(0f, .3f, 1f), Shader.TileMode.CLAMP)
        }
        tints[WARM] = mix(f.c2, Color.WHITE, .58f)
        tints[COOL] = mix(f.c1, Color.WHITE, .62f)
        tints[EMBER] = f.c2
        // The slider lights more windows and streets as well as raising their output.
        val lit = .72f + .6f * f.depth
        val power = glow * (.92f + .5f * f.depth).coerceAtMost(1.12f)

        farHills(canvas, f, horizon, focal)
        ink.shader = ground
        canvas.save()
        canvas.translate(0f, horizon)
        canvas.drawRect(0f, 0f, 1000f, f.h - horizon + 60f, ink)
        canvas.restore()
        ink.shader = null
        k.glow(canvas, k.glowB, 400f + f.shiftX(.8f), horizon + EYE * focal / 860f, 640f, EYE * focal / 1000f,
            (95 * power).toInt(), RenderKit.Mode.SCREEN)
        bay(canvas, f, camera, focal, horizon, ring, glow)
        streets(canvas, camera, focal, power)

        light(f, camera, lit)
        lamps(canvas, 0, power)
        reflections(canvas, f, camera, focal, lit, power)
        bridge(canvas, f, camera, focal, power)
        var next = 0
        for (slice in 1 until SLICES) {
            lamps(canvas, slice, power)
            while (next < towers.size && towers[next].z > EDGES[slice]) tower(canvas, f, camera, focal, towers[next++], lit, power)
        }
    }

    private fun nearShore(q: Float) = 1130f + 1650f * smooth((-q - .13f) / .34f) + 46f * sin(q * 13f) + 22f * sin(q * 41f + 1f)
    private fun farShore(q: Float) = 3150f + 380f * sin(q * 5f + 1.2f) + 90f * sin(q * 23f)

    /** Lay the town out once for a lens. Points outside the view are never stored. */
    private fun plan(f: Frame, focal: Float) {
        val key = f.seed.toLong() * 65537 + focal.toInt()
        if (lamps > 0 && key == planKey) return
        planKey = key
        lamps = 0
        towers.clear()
        val edge = 560f / focal
        val lens = focal / 1000f
        fun put(x: Float, z: Float, tint: Int, size: Float, i: Int) {
            if (lamps == LAMPS) return
            lampX[lamps] = x; lampZ[lamps] = z; lampTint[lamps] = tint.toByte(); lampSize[lamps] = size
            lampRank[lamps++] = fraction(i * 37 + 19)
        }
        fun land(x: Float, z: Float): Boolean {
            val q = x / z * lens
            return z > NEAR && abs(x / z) < edge && z < nearShore(q)
        }
        // Shore lamps come first: a short list has to keep them.
        for (i in 0 until SHORE) {
            val q = (i / (SHORE - 1f) - .5f) * 2f * edge
            val z = farShore(q * lens) + 24f
            shoreX[i] = q * z; shoreZ[i] = z
            put(q * z, z, if (i % 4 == 1) COOL else WARM, 5f + 6f * fraction(i * 7 + 1), i)
            if (i % 2 == 0) {
                val n = nearShore(q * lens) - 16f
                put(q * n, n, if (i % 6 == 0) COOL else WARM, 3f, i + 900)
            }
        }
        val c = cos(GRID); val s = sin(GRID)
        var id = f.seed and 0xffff
        // Streets run along both axes of a turned grid; every third one is a bright avenue.
        for (i in -36..54) for (j in 0..200) {
            val u = i * BLOCK_U; val v = j * LAMP_GAP - 900f
            val x = u * c + v * s; val z = 420f + v * c - u * s + 420f
            id++
            if (z < 1500f && land(x, z)) {
                val avenue = i % 3 == 0
                if (avenue && j % 4 < 2 || !avenue && j % 2 == 0) put(x + if (j % 2 == 0) 7f else -7f, z, if (avenue && i % 9 != 0) WARM else if (i % 2 == 0) COOL else WARM, if (avenue) 4.1f else 1.5f, id)
            }
        }
        for (j in -28..62) for (i in 0..250) {
            val v = j * BLOCK_V - 500f; val u = i * LAMP_GAP - 1500f
            val x = u * c + v * s; val z = 840f + v * c - u * s
            id++
            if (z < 1500f && i % 2 == 0 && land(x, z)) put(x, z, if (j % 4 == 0) COOL else WARM, if (j % 4 == 0) 2.3f else 1.2f, id)
        }
        // Porches, yards and quays between the streets.
        for (i in 0 until 1100) {
            val q = (fraction(i * 13 + 5) - .5f) * 2f * edge
            val z = 1f / (1f / 1500f + (1f / NEAR - 1f / 1500f) * fraction(i * 17 + 8))
            if (land(q * z, z)) put(q * z, z, if (i % 7 == 0) EMBER else if (i % 3 == 0) COOL else WARM, .8f + 1.5f * fraction(i * 5).pow(2f), i + 4000)
        }
        // Beyond the bay the lamps gather along a few roads that follow the coast.
        for (i in 0 until 1900) {
            val q = (fraction(i * 19 + 3) - .5f) * 2f * edge
            val road = fraction(i * 23 + 7)
            val z = if (i % 3 == 0) 1f / (1f / 11000f + (1f / 1500f - 1f / 11000f) * road)
            else (3300f + floor6(road) * 900f) * (1f + .16f * sin(q * lens * (4f + floor6(road)) + floor6(road) * 2f)) + 40f * fraction(i * 3)
            val screen = q * lens
            if (z > 1500f && (z < nearShore(screen) || z > farShore(screen)))
                put(q * z, z, if (i % 5 == 0) COOL else if (i % 11 == 0) EMBER else WARM, 2.6f + 4.4f * fraction(i * 29 + 4), i + 9000)
        }
        for (i in -30..46) for (j in -20..48) {
            val u = (i + .5f) * BLOCK_U; val v = (j + .5f) * BLOCK_V - 500f
            val x = u * c + v * s; val z = 840f + v * c - u * s
            val n = (i * 131 + j * 17) xor (f.seed * 7)
            if (z < NEAR + 60f || !land(x, z + 60f) || towers.size >= TOWERS) continue
            val q = x / z * lens
            // Heights peak downtown and fall away toward the houses under the hill.
            val core = exp(-((q + .13f) * (q + .13f) / .011f + (z - 1130f) * (z - 1130f) / 70000f))
            if (fraction(n + 3) > .24f + .66f * core) continue
            val tall = 9f + 20f * fraction(n + 9).pow(2f) + core * (60f + 300f * fraction(n + 21).pow(1.7f))
            towers += Tower(x, z, 11f + 10f * fraction(n + 5), 9f + 7f * fraction(n + 6), tall, n)
        }
        towers.sortByDescending { it.z }
    }

    private fun floor6(v: Float) = (v * 5.99f).toInt().toFloat()

    private fun farHills(canvas: Canvas, f: Frame, horizon: Float, focal: Float) {
        for (layer in 0..1) {
            val dx = f.shiftX(.2f + layer * .1f)
            path.rewind()
            path.moveTo(-20f, horizon + 4f)
            for (i in 0..104) {
                val x = -20f + i * 10f
                val u = (x - dx) * .001f + layer * .37f
                val rise = 14f + 13f * sin(u * 6f + 1f + layer) + 6f * sin(u * 17f + layer * 2f) + 2.4f * sin(u * 61f)
                path.lineTo(x, horizon - rise.coerceAtLeast(0f) * focal / 1000f * (1.1f - .5f * layer))
            }
            path.lineTo(1020f, horizon + 4f)
            path.close()
            ink.color = mix(f.c0, f.c1, .36f - .13f * layer)
            canvas.drawPath(path, ink)
        }
    }

    /** Ripples bend each ray a little, so the ring smears into long broken columns on the water. */
    private fun bay(canvas: Canvas, f: Frame, camera: Camera3, focal: Float, horizon: Float, ring: SkylineRing, glow: Float) {
        water.ensure(WATER_W, WATER_H)
        val top = EYE * focal / 3650f
        val bottom = EYE * focal / 1020f
        val phase = f.t * f.amount
        val lens = focal / 1000f
        val eye = -f.shiftX(.62f)
        val deep = mix(f.c0, f.c1, .1f); val pale = mix(f.c0, f.c1, .4f)
        for (j in 0 until WATER_H) {
            val down = top + (bottom - top) * j / (WATER_H - 1)
            val z = EYE * focal / down
            val base = mix(pale, deep, j / (WATER_H - 1f) * 1.2f)
            // Grazing water mirrors more than the water at our feet.
            val mirror = (.5f - .26f * j / WATER_H) * glow
            for (i in 0 until WATER_W) {
                val ray = (-10f + 1020f * i / (WATER_W - 1) - 500f) / focal
                val q = (ray + eye / z) * lens
                val shore = smooth((z - nearShore(q)) / (26f + z * .02f) + .5f) * smooth((farShore(q) - z) / 90f + .5f)
                val at = j * WATER_W + i
                if (shore <= 0f) { water.pixels[at] = 0; continue }
                val wave = sin(j * 1.15f + i * .07f + phase * 1.9f) + .7f * sin(j * 1.9f - i * .13f - phase * 1.3f) + .4f * sin(i * .29f + j * .6f + phase * 2.7f)
                sum[0] = 0f; sum[1] = 0f; sum[2] = 0f
                val slope = down / focal + wave * .016f
                ring.gather(ray + wave * .008f, slope + .02f, mirror * .5f, sum)
                ring.gather(ray, slope + .13f, mirror * .5f, sum)
                ring.gather(ray - wave * .008f, slope + .26f, mirror * .6f, sum)
                val lift = 1f + wave * .16f
                water.pixels[at] = ((255 * shore).toInt() shl 24) or
                    (Light3.shoulder(Color.red(base) * lift + sum[0]) shl 16) or
                    (Light3.shoulder(Color.green(base) * lift + sum[1]) shl 8) or
                    Light3.shoulder(Color.blue(base) * lift + sum[2])
            }
        }
        water.commit()
        water.draw(canvas, -10f, horizon + top, 1010f, horizon + bottom, ink)
    }

    /** Lamplight on the asphalt draws the avenues toward one vanishing point on the horizon. */
    private fun streets(canvas: Canvas, camera: Camera3, focal: Float, power: Float) {
        k.additive(ink, true)
        ink.color = alpha(mix(tints[EMBER], tints[WARM], .4f), (36 * power).toInt())
        // Two widths laid over each other soften the curb.
        street(canvas, camera, focal, 10f)
        street(canvas, camera, focal, 5f)
        k.reset(ink)
    }

    private fun street(canvas: Canvas, camera: Camera3, focal: Float, half: Float) {
        val c = cos(GRID); val s = sin(GRID)
        path.rewind()
        for (i in -12..18) {
            val u = i * 3 * BLOCK_U
            // Clip the avenue to dry land in front of the lens.
            val from = (NEAR - 840f + u * s) / c
            var to = from
            for (step in 0..40) {
                val v = from + step * 25f
                val z = 840f + v * c - u * s
                if (z > nearShore((u * c + v * s) / z * focal / 1000f) - 14f) break
                to = v
            }
            if (to <= from) continue
            for (edge in 0..3) {
                val v = if (edge == 0 || edge == 3) from else to
                val side = u + if (edge < 2) -half else half
                if (!camera.project(side * c + v * s, -EYE, 840f + v * c - side * s, 60f)) continue
                if (edge == 0) path.moveTo(camera.x, camera.y) else path.lineTo(camera.x, camera.y)
            }
            path.close()
        }
        canvas.drawPath(path, ink)
    }

    private fun light(f: Frame, camera: Camera3, lit: Float) {
        val time = f.t * f.amount
        sparks.start()
        val step = if (f.detail < .5f) 2 else 1
        for (i in 0 until lamps) {
            if (i >= SHORE * 2 && i % step != 0) continue
            val fade = smooth((lit - lampRank[i]) * 9f + .5f)
            if (fade <= 0f || !camera.project(lampX[i], -EYE + 4f, lampZ[i], 60f)) continue
            if (camera.x !in -8f..1008f) continue
            val size = lampSize[i] * camera.scale * fade * (.86f + .14f * sin(time * 2.6f + i * 1.7f))
            sparks.add(camera.x, camera.y, brush(lampZ[i], lampTint[i].toInt(), size))
        }
        // Headlights come toward us on one side of each avenue and tail lights leave on the other.
        val c = cos(GRID); val s = sin(GRID)
        for (i in 0 until (CARS * (.4f + .6f * f.detail)).toInt()) {
            val away = i % 2 == 0
            val run = (fraction(i * 41 + 3) + time * (.012f + .008f * fraction(i * 7))) % 1f
            val u = ((i % 19) - 8) * 3 * BLOCK_U + if (away) 6f else -6f
            val v = (if (away) run else 1f - run) * 2200f - 900f
            val x = u * c + v * s; val z = 840f + v * c - u * s
            if (z < NEAR || z > nearShore(x / z) - 20f || !camera.project(x, -EYE + 2f, z)) continue
            if (camera.x !in 0f..1000f) continue
            sparks.add(camera.x, camera.y, brush(z, if (away) EMBER else COOL, 1.9f * camera.scale))
        }
        sparks.sort()
    }

    private fun brush(z: Float, tint: Int, size: Float): Int {
        var slice = 0
        while (slice < SLICES - 1 && z < EDGES[slice]) slice++
        val level = when { size < 1f -> 0; size < 1.8f -> 1; size < 2.9f -> 2; size < 4.4f -> 3; else -> 4 }
        return (slice * TINTS + tint) * SIZES + level
    }

    private fun lamps(canvas: Canvas, slice: Int, power: Float) {
        for (tint in 0 until TINTS) for (level in 0 until SIZES) {
            val brush = (slice * TINTS + tint) * SIZES + level
            // Each lamp pools a little light on the street around it.
            // Nested discs fall off softly without a gradient per lamp.
            if (level > 0) for (ring in 0..level) sparks.draw(canvas, brush, WIDTHS[level] * (1.6f + .95f * ring),
                alpha(if (tint == WARM) mix(tints[WARM], tints[EMBER], .4f) else tints[tint], (HALOS[level] * power).toInt()), k)
            val core = if (level > 1) mix(tints[tint], Color.WHITE, .7f) else tints[tint]
            sparks.draw(canvas, brush, WIDTHS[level], alpha(core, (CORES[level] * power).toInt()))
        }
    }

    /** Broken columns under the lamps of the far shore. */
    private fun reflections(canvas: Canvas, f: Frame, camera: Camera3, focal: Float, lit: Float, power: Float) {
        dashCount.fill(0)
        val time = f.t * f.amount
        val size = (focal / 1000f).pow(.8f)
        for (i in 0 until SHORE) {
            if (lampRank[i] > lit + .15f || !camera.project(shoreX[i], -EYE, shoreZ[i] - 40f)) continue
            val length = focal * EYE * (1f / 1300f - 1f / 3100f) * (.3f + .8f * fraction(i * 3 + 7).pow(1.5f))
            val warm = i % 4 != 1
            for (d in 0 until DASHES) {
                val u = (d + .4f) / DASHES
                val y = camera.y + 2f + u * length
                val z = EYE * focal / (y - camera.y + EYE * focal / shoreZ[i])
                if (z < nearShore(shoreX[i] / shoreZ[i] * focal / 1000f) + 60f) break
                val sway = sin(d * 2.4f + i * 1.9f + time * 2.2f)
                val half = (1.6f + 5.2f * u) * (.75f + .35f * sway) * size
                val set = (if (warm) 0 else 2) + if (u < .42f) 0 else 1
                val at = dashCount[set]
                val into = dashes[set]
                into[at] = camera.x - half + sway * u * 2.4f; into[at + 1] = y
                into[at + 2] = camera.x + half + sway * u * 2.4f; into[at + 3] = y
                dashCount[set] = at + 4
            }
        }
        line.strokeWidth = 2f * size
        for (set in 0..3) {
            line.color = alpha(tints[if (set < 2) WARM else COOL], ((if (set % 2 == 0) 235 else 125) * power).toInt())
            canvas.drawLines(dashes[set], 0, dashCount[set], line)
        }
    }

    private fun bridge(canvas: Canvas, f: Frame, camera: Camera3, focal: Float, power: Float) {
        // Deck, main cables and hangers, all in ground space from the near quay to the far shore.
        val x0 = 500f; val z0 = 1150f; val x1 = -330f; val z1 = 3000f
        fun wet(u: Float): Boolean {
            val z = z0 + (z1 - z0) * u
            return z > nearShore((x0 + (x1 - x0) * u) / z * focal / 1000f) + 70f
        }
        fun at(u: Float, up: Float) = camera.project(x0 + (x1 - x0) * u, -EYE + up, z0 + (z1 - z0) * u)
        fun sag(u: Float): Float {
            val a = if (u < PIER_A) -PIER_A else if (u < PIER_B) PIER_A else PIER_B
            val b = if (u < PIER_A) PIER_A else if (u < PIER_B) PIER_B else 2f - PIER_B
            val m = (u - a) / (b - a) * 2f - 1f
            return DECK + 6f + (MAST - DECK - 6f) * m * m
        }
        var n = 0
        val stone = mix(f.c0, f.c1, .2f)
        for (i in 0 until CABLE) {
            val a = i / CABLE.toFloat(); val b = (i + 1f) / CABLE
            for (strand in 0..1) {
                at(a, if (strand == 0) DECK else sag(a)); cable[n++] = camera.x; cable[n++] = camera.y
                at(b, if (strand == 0) DECK else sag(b)); cable[n++] = camera.x; cable[n++] = camera.y
            }
            at(a, DECK); cable[n++] = camera.x; cable[n++] = camera.y
            at(a, sag(a)); cable[n++] = camera.x; cable[n++] = camera.y
        }
        line.strokeWidth = 1.7f
        line.color = mix(stone, tints[WARM], .5f * power)
        canvas.drawLines(cable, 0, n, line)
        for (pier in 0..1) {
            val u = if (pier == 0) PIER_A else PIER_B
            at(u, 0f); val bx = camera.x; val by = camera.y; val scale = camera.scale
            at(u, MAST)
            line.strokeWidth = 13f * scale
            line.color = mix(stone, tints[COOL], .22f)
            canvas.drawLine(bx, by, camera.x, camera.y, line)
            line.strokeWidth = 4f * scale
            line.color = mix(stone, tints[WARM], .85f * power)
            canvas.drawLine(bx + 5f * scale, by, camera.x + 5f * scale, camera.y, line)
            k.glow(canvas, k.glowB, camera.x, camera.y, 26f * scale, 26f * scale, (240 * power).toInt(), RenderKit.Mode.SCREEN)
        }
        for (i in 0..44) {
            // Lamps on the deck, spaced evenly in the world, double as their own reflections.
            at(i / 44f, DECK + 3f)
            val r = (.9f + 2.2f * camera.scale)
            ink.color = alpha(tints[EMBER], (70 * power).toInt())
            canvas.drawCircle(camera.x, camera.y, r * 2.6f, ink)
            ink.color = alpha(mix(tints[WARM], Color.WHITE, .35f), (235 * power).toInt())
            canvas.drawCircle(camera.x, camera.y, r, ink)
            if (!wet(i / 44f)) continue
            // Three shrinking dashes read as a reflection broken by ripples.
            val x = camera.x; val y = camera.y + 2f * DECK * camera.scale
            ink.color = alpha(tints[WARM], (96 * power).toInt())
            for (d in 0..2) {
                val half = r * (1.5f - .35f * d)
                val sway = sin(i * 2.1f + d * 2.6f + f.t * f.amount * 2f) * r * .7f
                canvas.drawRect(x - half + sway, y + d * r * 2.6f, x + half + sway, y + d * r * 2.6f + r * 1.1f, ink)
            }
        }
    }

    private fun tower(canvas: Canvas, f: Frame, camera: Camera3, lens: Float, b: Tower, lit: Float, power: Float) {
        val c = cos(GRID); val s = sin(GRID)
        for (i in 0..3) {
            val u = if (i == 0 || i == 3) -b.w else b.w
            val v = if (i < 2) -b.d else b.d
            val x = b.x + u * c + v * s; val z = b.z + v * c - u * s
            if (!camera.project(x, -EYE, z, 60f)) return
            corner[i * 4] = camera.x; corner[i * 4 + 1] = camera.y
            camera.project(x, -EYE + b.h, z, 60f)
            corner[i * 4 + 2] = camera.x; corner[i * 4 + 3] = camera.y
        }
        val air = (b.z / 6500f).coerceAtMost(.6f)
        val haze = mix(f.c0, f.c1, .4f)
        val body = mix(f.c0, f.c1, .07f)
        paneCount.fill(0)
        for (i in 0..3) {
            val j = (i + 1) and 3
            // Screen winding tells which walls face us.
            if (corner[j * 4] <= corner[i * 4]) continue
            // The ring hangs to the right and in front, so walls turned that way are lit.
            val wall = mix(if (i == 1) mix(body, mix(f.c2, f.c1, .35f), .3f * power) else mix(body, f.c1, .12f * power), haze, air)
            path.rewind()
            path.moveTo(corner[i * 4], corner[i * 4 + 1]); path.lineTo(corner[i * 4 + 2], corner[i * 4 + 3])
            path.lineTo(corner[j * 4 + 2], corner[j * 4 + 3]); path.lineTo(corner[j * 4], corner[j * 4 + 1])
            path.close()
            ink.color = wall
            canvas.drawPath(path, ink)
            windows(b, i, j, lit)
        }
        val scale = lens / b.z
        if (b.h < EYE) {
            path.rewind()
            path.moveTo(corner[2], corner[3])
            for (i in 1..3) path.lineTo(corner[i * 4 + 2], corner[i * 4 + 3])
            path.close()
            ink.color = mix(mix(body, mix(f.c2, f.c1, .7f), .22f * power), haze, air)
            canvas.drawPath(path, ink)
        }
        line.strokeWidth = (1.7f * scale).coerceIn(1.1f, 4f)
        for (tone in 0..1) {
            line.color = alpha(mix(tints[if (tone == 0) WARM else COOL], Color.WHITE, .35f), (250 * power).toInt())
            canvas.drawPoints(panes[tone], 0, paneCount[tone], line)
        }
        if (b.h > 130f) k.glow(canvas, k.glowB, corner[6], corner[7], 9f * scale, 9f * scale,
            ((120 + 100 * sin(f.t * f.amount * 2f + b.id)) * power).toInt(), RenderKit.Mode.SCREEN)
    }

    private fun windows(b: Tower, i: Int, j: Int, lit: Float) {
        val across = ((if (i % 2 == 0) b.w else b.d) * 2f / 5.2f).toInt()
        val floors = (b.h / 7.5f).toInt().coerceAtMost(24)
        for (row in 1 until floors) for (col in 0 until across) {
            val n = b.id * 61 + i * 7919 + row * 131 + col * 17
            if (fraction(n) > lit * .62f) continue
            val tone = if (fraction(b.id * 3 + row * 5) < .62f) 0 else 1
            if (paneCount[tone] + 2 > panes[tone].size) return
            val u = (col + .5f) / across; val v = (row + .1f) / floors
            val x0 = corner[i * 4] + (corner[j * 4] - corner[i * 4]) * u
            val y0 = corner[i * 4 + 1] + (corner[j * 4 + 1] - corner[i * 4 + 1]) * u
            val x1 = corner[i * 4 + 2] + (corner[j * 4 + 2] - corner[i * 4 + 2]) * u
            val y1 = corner[i * 4 + 3] + (corner[j * 4 + 3] - corner[i * 4 + 3]) * u
            panes[tone][paneCount[tone]++] = x0 + (x1 - x0) * v
            panes[tone][paneCount[tone]++] = y0 + (y1 - y0) * v
        }
    }

    fun release() {
        ground = null
        water.release()
        towers.clear()
        lamps = 0
    }

    private companion object {
        const val EYE = 190f
        const val NEAR = 500f
        const val GRID = .17f
        const val BLOCK_U = 62f
        const val BLOCK_V = 46f
        const val LAMP_GAP = 13f
        const val LAMPS = 6400
        const val SHORE = 120
        const val CARS = 150
        const val TOWERS = 240
        const val PANES = 420
        const val DASHES = 15
        const val CABLE = 48
        const val DECK = 34f
        const val MAST = 232f
        const val PIER_A = .24f
        const val PIER_B = .66f
        const val WATER_W = 170
        const val WATER_H = 46
        const val WARM = 0
        const val COOL = 1
        const val EMBER = 2
        const val TINTS = 3
        const val SIZES = 5
        const val SLICES = 6
        val EDGES = floatArrayOf(1500f, 1220f, 1040f, 870f, 700f, 0f)
        val WIDTHS = floatArrayOf(1.4f, 2f, 2.9f, 4.1f, 5.6f)
        val CORES = intArrayOf(205, 245, 255, 255, 255)
        val HALOS = intArrayOf(0, 28, 34, 34, 30)
    }
}
