package dev.sush.phosphor.render

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrixColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PointF
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.Shader
import androidx.core.graphics.createBitmap
import androidx.core.graphics.get
import androidx.core.graphics.withTranslation
import dev.sush.phosphor.render.RenderKit.Companion.fraction
import dev.sush.phosphor.render.RenderKit.Companion.mix
import dev.sush.phosphor.render.RenderKit.Companion.smooth
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * A jointed lava bed seen obliquely, with a narrow gorge cutting across it. Every column is baked
 * once with shadows from its taller neighbors; the mesh that carries it relights and shifts it.
 */
internal class TextureBasalt {
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val path = Path()
    private val screen = PorterDuffXfermode(PorterDuff.Mode.SCREEN)
    private val multiply = PorterDuffXfermode(PorterDuff.Mode.MULTIPLY)
    private val noise = SpaceNoise(281)
    /** Skylight, left light and right light in color; missing alpha is the glow from the gorge. */
    private var stone: Bitmap? = null
    private var haze: RadialGradient? = null
    private var sceneHeight = 0f
    private var sceneSeed = 0
    private var meshRows = 0
    private var vertices = FloatArray(0)
    private var relief = FloatArray(0)
    private var sunlight = IntArray(0)

    private val lights = arrayOfNulls<ColorMatrixColorFilter>(192)
    private var ground = 0
    private var slate = 0
    private var mineral = 0

    fun draw(canvas: Canvas, f: Frame) {
        if (stone == null || sceneHeight != f.h || sceneSeed != f.seed) {
            sceneSeed = f.seed
            bake(f.h)
        }
        if (ground != f.c0 || slate != f.c1 || mineral != f.c2) {
            ground = f.c0
            slate = f.c1
            mineral = f.c2
            lights.fill(null)
            haze = null
        }
        val sweep = if (f.liveColors) .43f * f.amount * sin(f.t * .46f) else 0f
        val light = (.51f + f.composition * .78f + .26f * f.audio(.14f) + sweep + .12f * f.offsetX).coerceIn(0f, 1f)
        val step = (light * lights.lastIndex).roundToInt()
        val time = f.t * f.amount
        // A gap in the clouds: its patch of light crosses the bed as the direction swings.
        val patch = .52f + (if (f.liveColors) .5f * sin(f.t * .46f * (.35f + .65f * f.amount) - .7f) else 0f) + .16f * f.offsetX
        val sheen = (.5f + f.depth * .9f + .3f * f.audio(.56f)).coerceIn(0f, 1f)

        var i = 0
        for (row in 0..meshRows) {
            val y = -MARGIN + (f.h + 2f * MARGIN) * row / meshRows
            val v = y / f.h
            val quiet = smooth((v - .02f) / .3f) * .45f + .55f
            for (col in 0..MESH_COLS) {
                val x = -MARGIN + WIDTH * col / MESH_COLS
                val depth = 0.24f + 0.84f * relief[i]
                vertices[2 * i] = x + f.shiftX(depth)
                vertices[2 * i + 1] = y + f.shiftY(depth)
                val d = (x * .00072f + v * .38f - .06f - patch) * 3.1f
                val sun = quiet * (.42f + .58f * exp(-d * d))
                // Red scales the skylight film, green and blue the two lights.
                sunlight[i] = Color.rgb((255f * quiet * (.3f + .7f * sheen)).toInt(), (255f * sun).toInt(), (255f * (.3f * quiet + .7f * sun)).toInt())

                i++
            }
        }
        ink.colorFilter = lights[step] ?: lighting(step.toFloat() / lights.lastIndex).also { lights[step] = it }
        canvas.drawBitmapMesh(checkNotNull(stone), MESH_COLS, meshRows, vertices, 0, sunlight, 0, ink)
        ink.colorFilter = null
        ink.xfermode = screen
        vapor(canvas, f, time)
        ink.xfermode = null
    }

    /** Warm vapor lifts out of the gorge, thinning as it clears the rim. */
    private fun vapor(canvas: Canvas, f: Frame, time: Float) {
        ink.shader = haze ?: RadialGradient(0f, 0f, 1f, intArrayOf(RenderKit.alpha(mineral, 120), RenderKit.alpha(mineral, 46), RenderKit.alpha(mineral, 0)),
            floatArrayOf(0f, .42f, 1f), Shader.TileMode.CLAMP).also { haze = it }
        // The embers breathe in place under the vapor.
        for (i in 0 until PLUMES) {
            val y = f.h * (.1f + .8f * (i + .5f) / PLUMES)
            val breath = noise.sample(i * 3.7f, time * .55f + i) * (1f + 1.2f * f.audio(.08f))
            ink.alpha = (165f * breath * smooth(f.reveal)).toInt().coerceIn(0, 255)
            canvas.withTranslation(fault(y / f.h) + f.shiftX(.3f), y + f.shiftY(.3f)) {
                scale(150f, 190f)
                drawCircle(0f, 0f, 1f, ink)
            }
        }
        for (i in 0 until PLUMES) {
            val cycle = time * .055f + fraction(i * 17 + 3)
            val life = cycle - floor(cycle)
            val seat = (i + .5f) / PLUMES
            val y = f.h * (.12f + .76f * seat)
            val rise = life * 210f
            val fade = smooth(life * 4f) * smooth((1f - life) * 1.8f) * smooth(f.reveal)
            ink.alpha = (255f * .55f * fade).toInt()
            canvas.withTranslation(fault(y / f.h) + 34f * sin(time * .3f + i * 2.2f) + rise * .2f + f.shiftX(.3f + .8f * life),
                y - rise + f.shiftY(.3f + .8f * life)) {
                scale(105f + 105f * life, 85f + 100f * life)
                drawCircle(0f, 0f, 1f, ink)
            }
        }
        ink.alpha = 255
        ink.shader = null
    }

    /** Center line of the gorge at height [u] of the frame. */
    private fun fault(u: Float) = 505f - 430f * (u - 0.5f) + 145f * sin(u * 6.4f + 0.34f)



    // The baked RGB channels contain skylight and diffuse illumination from two oblique directions.
    // Relighting the rock takes one draw regardless of the number of columns in view.
    private fun lighting(light: Float): ColorMatrixColorFilter {
        val cool = mix(slate, Color.WHITE, 0.15f)
        val amber = mix(slate, mineral, 0.97f)
        val matrix = FloatArray(20)
        for (i in 0..2) {
            val shift = 16 - i * 8
            val base = (ground ushr shift) and 255
            val sky = (((cool ushr shift) and 255) - base) / 255f
            val sun = (((amber ushr shift) and 255) - base) / 255f
            matrix[5 * i] = sky * .95f
            matrix[5 * i + 1] = sun * (1f - light) * 2.7f
            matrix[5 * i + 2] = sky * light * 2.3f
            // Whatever alpha is missing turns into ember light.
            val hot = ((mineral ushr shift) and 255) * EMBER_GAIN
            matrix[5 * i + 3] = -hot / 255f
            matrix[5 * i + 4] = base + hot
        }
        matrix[19] = 255f
        return ColorMatrixColorFilter(matrix)
    }

    private fun bake(h: Float) {

        sceneHeight = h
        val scale = minOf(0.74f, 1560f / (h + 2f * MARGIN))
        val bitmap = createBitmap(ceil(WIDTH * scale).toInt().coerceAtLeast(1),
            ceil((h + 2f * MARGIN) * scale).toInt(), Bitmap.Config.ARGB_8888)
        val surface = Canvas(bitmap)
        surface.drawColor(Color.rgb(6, 1, 2))
        surface.scale(scale, scale)
        surface.translate(MARGIN, MARGIN)
        val glow = createBitmap((bitmap.width * EMBER_SCALE).toInt().coerceAtLeast(2), (bitmap.height * EMBER_SCALE).toInt().coerceAtLeast(2))
        val embers = Canvas(glow)
        embers.drawColor(Color.BLACK)
        embers.scale(glow.width / WIDTH, glow.height / (h + 2f * MARGIN))
        embers.translate(MARGIN, MARGIN)
        val count = ceil((h + MARGIN + 520f) / ROW_STEP).toInt()
        val rows = (-3..count).map { row -> (-3..13).map { col ->
            val seed = (row * 14327 + col * 571) xor sceneSeed
            PointF((col + (row and 1) * 0.5f + (fraction(seed) - 0.5f) * 0.53f) * COL_STEP,
                (row + (fraction(seed + 37) - 0.5f) * 0.54f) * ROW_STEP)
        } }
        val heights = rows.mapIndexed { r, row -> FloatArray(row.size) { c -> columnHeight(row[c], h, seedAt(r, c)) } }
        val shadows = FloatArray(NEIGHBORS.size * 3)
        // In this projection the faces grow toward the bottom edge. Paint back to front.
        for (r in 1 until rows.lastIndex) {
            for (c in (1 until rows[r].lastIndex).sortedBy { rows[r][it].y }) {
                val center = rows[r][c]
                var boundary = listOf(PointF(-COL_STEP, -ROW_STEP), PointF(COL_STEP, -ROW_STEP),
                    PointF(COL_STEP, ROW_STEP), PointF(-COL_STEP, ROW_STEP))
                for (dr in -1..1) for (dc in -1..1) {
                    if (dr == 0 && dc == 0) continue
                    val neighbor = rows[r + dr][c + dc]
                    boundary = clipCell(boundary, neighbor.x - center.x, neighbor.y - center.y)
                }
                for (n in NEIGHBORS.indices) {
                    val (dr, dc) = NEIGHBORS[n]
                    val other = rows[r + dr][c + dc]
                    shadows[n * 3] = other.x - center.x
                    shadows[n * 3 + 1] = other.y - center.y
                    shadows[n * 3 + 2] = heights[r + dr][c + dc] - heights[r][c]
                }
                drawColumn(surface, embers, center, boundary, h, heights[r][c], shadows, seedAt(r, c))
            }
        }
        meshRows = ceil((h + 2f * MARGIN) / 55f).toInt().coerceIn(8, 72)
        relief = FloatArray((MESH_COLS + 1) * (meshRows + 1)) { i ->
            val x = (i % (MESH_COLS + 1)) * (bitmap.width - 1) / MESH_COLS
            val y = (i / (MESH_COLS + 1)) * (bitmap.height - 1) / meshRows
            (Color.red(bitmap[x, y]) / 65f).coerceIn(0f, 1f)
        }
        vertices = FloatArray(relief.size * 2)
        sunlight = IntArray(relief.size)
        // Cut the glow out of the alpha channel. Color survives because it is stored premultiplied.
        surface.setMatrix(null)
        ink.colorFilter = ColorMatrixColorFilter(floatArrayOf(0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, EMBER_DEPTH, 0f, 0f, 0f, 0f))
        ink.xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OUT)
        surface.drawBitmap(glow, null, Rect(0, 0, bitmap.width, bitmap.height), ink)
        ink.colorFilter = null
        ink.xfermode = null
        glow.recycle()
        // A hardware display list may still hold the old bitmap, so leave recycling to Android.
        stone = bitmap

    }

    private fun seedAt(r: Int, c: Int) = ((r - 3) * 14327 + (c - 3) * 571) xor sceneSeed

    /** 0 on the gorge floor, 1 on the plateau. */
    private fun cliff(p: PointF, h: Float): Float {
        val rough = noise.sample(p.x * 0.0036f, p.y * 0.0036f)
        return smooth((abs(p.x - fault(p.y / h)) + 88f * (rough - 0.5f) - 26f) / 290f)
    }

    private fun columnHeight(p: PointF, h: Float, seed: Int): Float {
        val rough = noise.sample(p.x * 0.0036f, p.y * 0.0036f)
        val cliff = cliff(p, h)
        val uplift = if (p.x < fault(p.y / h)) 150f else 292f
        // A few columns stand proud of the bed or have broken off short.
        val stray = fraction(seed + 211)
        val step = if (stray > .88f) 62f else if (stray < .12f) -58f else 0f
        return (8f + cliff * (uplift + 150f * rough + step) + fraction(seed + 16) * (16f + 112f * cliff)).coerceAtLeast(6f)
    }

    // Perpendicular bisectors give neighboring joints a shared, irregular edge.
    private fun clipCell(points: List<PointF>, dx: Float, dy: Float): List<PointF> {
        if (points.isEmpty()) return points
        val ny = dy * 2.2f // foreshorten the ground plane
        val mid = (dx * dx + dy * ny) * 0.5f
        val clipped = ArrayList<PointF>(8)
        var a = points.last()
        var da = a.x * dx + a.y * ny - mid
        for (b in points) {
            val db = b.x * dx + b.y * ny - mid
            if ((da <= 0f) != (db <= 0f)) {
                val t = da / (da - db)
                clipped.add(PointF(a.x + t * (b.x - a.x), a.y + t * (b.y - a.y)))
            }
            if (db <= 0f) clipped.add(b)
            a = b
            da = db
        }
        return clipped
    }

    private fun drawColumn(canvas: Canvas, embers: Canvas, center: PointF, outline: List<PointF>, h: Float, height: Float, shadows: FloatArray, seed: Int) {
        if (outline.size < 3) return
        val rough = noise.sample(center.x * 0.0036f, center.y * 0.0036f)
        val cliff = cliff(center, h)
        // Nearness to the gorge floor: its glow licks up the lower walls and dies on the plateau.
        val near = (1f - cliff) * (1f - cliff)
        val rim = smooth(1f - abs(cliff - .5f) * 2.1f)
        val exposure = (0.14f + 0.86f * cliff) * (0.74f + 0.26f * rough)
        val slopeX = (fraction(seed + 73) - 0.57f) * 0.45f
        val slopeY = (fraction(seed + 24) - 0.45f) * 0.43f
        val top = outline.map { p -> PointF(center.x + p.x * 0.978f,
            center.y - height + p.y * 0.978f + slopeX * p.x + slopeY * p.y) }
        val bottom = outline.map { p -> PointF(center.x + p.x, center.y + p.y + 6f) }
        val paint = ink
        for (i in top.indices) {
            val j = (i + 1) % top.size
            val a = top[i]
            val b = top[j]
            val dx = b.x - a.x
            if (dx > 0f) continue
            val dy = b.y - a.y
            val nx = dy / sqrt(dx * dx + dy * dy).coerceAtLeast(0.01f)
            val left = (0.16f - nx * 0.76f).coerceIn(0f, 1f)
            val right = (0.25f + nx * 0.71f).coerceIn(0f, 1f)
            val shoulder = channels(7f + exposure * 23f, left * exposure * 230f, right * exposure * 185f)
            path.rewind()
            path.moveTo(a.x, a.y)
            path.lineTo(b.x, b.y)
            path.lineTo(bottom[j].x, bottom[j].y)
            path.lineTo(bottom[i].x, bottom[i].y)
            path.close()
            val y = 0.5f * (a.y + b.y)
            paint.shader = LinearGradient(0f, y, 0f, y + height * 0.8f, intArrayOf(shoulder,
                mix(shoulder, Color.BLACK, 0.5f), mix(shoulder, Color.BLACK, 0.92f)), floatArrayOf(0f, .45f, 1f), Shader.TileMode.CLAMP)
            paint.color = Color.WHITE
            canvas.drawPath(path, paint)
            // Walls that look into the gorge catch the glow from below.
            val into = if (center.x < fault(center.y / h)) nx else -nx
            val lick = (255f * (near * .9f + rim * .7f * (.4f + .6f * into).coerceAtLeast(0f))).toInt().coerceIn(0, 255)
            paint.shader = LinearGradient(0f, y, 0f, y + height, intArrayOf(0xFF000000.toInt(), Color.rgb(lick / 7, lick / 7, lick / 7), Color.rgb(lick, lick, lick)),
                floatArrayOf(0f, .5f, 1f), Shader.TileMode.CLAMP)
            embers.drawPath(path, paint)
            paint.shader = null
            // Narrow growth flutes follow each exposed face down into the cleft.
            for (n in 1..6) {
                val seedLine = seed + i * 103 + n * 17
                val t = (n + fraction(seedLine) * 0.65f) / 7f
                val x = a.x + t * dx
                val y0 = a.y + t * dy + 4f
                paint.color = RenderKit.alpha(shoulder, 35 + (fraction(seedLine + 5) * 67f).toInt())
                paint.strokeWidth = 0.8f + fraction(seedLine + 8) * 2f
                canvas.drawLine(x, y0, x + 1.8f, y0 + height * (0.15f + 0.69f * fraction(seedLine + 3)), paint)
            }
        }
        path.rewind()
        path.moveTo(top.first().x, top.first().y)
        for (i in 1 until top.size) path.lineTo(top[i].x, top[i].y)
        path.close()
        val cap = channels(7f + exposure * (39f + 25f * rough),
            exposure * (46f + slopeX * 155f + slopeY * 42f),
            exposure * (43f - slopeX * 123f - slopeY * 42f))
        val a0 = top.first()
        val opposite = top[top.size / 2]
        paint.shader = LinearGradient(a0.x, a0.y, opposite.x, opposite.y,
            cap, mix(cap, Color.BLACK, 0.24f), Shader.TileMode.CLAMP)
        paint.color = Color.WHITE
        canvas.drawPath(path, paint)
        paint.shader = null
        // Floor stones stay dark on top; the heat shows in the joints between them.
        val lit = (255f * near * near * .12f).toInt()
        paint.color = Color.rgb(lit, lit, lit)
        embers.drawPath(path, paint)
        // Some joints have crusted over, and the ones behind the clock are nearly cold.
        val seam = (255f * near * near * near * (.35f + .65f * fraction(seed + 301)) * (.3f + .7f * smooth((center.y / h - .16f) / .22f))).toInt()
        if (seam > 24) {
            paint.style = Paint.Style.STROKE
            for (pass in 0..1) {
                val tone = if (pass == 0) seam / 3 else seam
                paint.color = Color.rgb(tone, tone, tone)
                paint.strokeWidth = if (pass == 0) 17f else 4f
                embers.drawPath(path, paint)
            }
            paint.style = Paint.Style.FILL
        }
        // A broken corner exposes a fresh plane. Its irregular crease ends inside the cap.
        val fracture = fraction(seed + 57)
        if (fracture > 0.36f) {
            val i = (fracture * 127f).toInt() % top.size
            val a = top[i]
            val tip = top[(i + 1) % top.size]
            val b = top[(i + 2) % top.size]
            val left = PointF(a.x + (tip.x - a.x) * 0.21f, a.y + (tip.y - a.y) * 0.21f)
            val right = PointF(b.x + (tip.x - b.x) * 0.38f, b.y + (tip.y - b.y) * 0.38f)
            val split = 0.18f + 0.38f * fraction(seed + 59)
            val x = tip.x + (center.x - tip.x) * split
            val y = tip.y + (center.y - height - tip.y) * split
            path.rewind()
            path.moveTo(left.x, left.y)
            path.lineTo(tip.x, tip.y)
            path.lineTo(right.x, right.y)
            path.lineTo(x, y)
            path.close()
            paint.color = channels(Color.red(cap) * 0.85f, Color.green(cap) + 78f * exposure,
                Color.blue(cap) * 0.68f)
            canvas.drawPath(path, paint)
            paint.color = mix(cap, Color.BLACK, 0.50f)
            paint.strokeWidth = 1.25f
            canvas.drawLine(left.x, left.y, x, y, paint)
        }
        shade(canvas, center, outline, top, height, shadows)
        for (i in top.indices) {
            val a = top[i]
            val b = top[(i + 1) % top.size]
            val dx = b.x - a.x
            val dy = b.y - a.y
            val side = dy / sqrt(dx * dx + dy * dy).coerceAtLeast(0.01f)
            // Arrises toward either light are crisp and bright; the ones turned away stay thin.
            val left = (-side).coerceAtLeast(0f); val right = side.coerceAtLeast(0f)
            val front = if (dx < 0f) 1f else .35f
            paint.color = channels(Color.red(cap) + exposure * (12f + 26f * front),
                Color.green(cap) + exposure * (14f + 150f * left) * front, Color.blue(cap) + exposure * (14f + 140f * right) * front)
            paint.strokeWidth = 0.8f + (fraction(seed + i) + 1.7f * maxOf(left, right)) * front
            canvas.drawLine(a.x, a.y, b.x, b.y, paint)
        }
    }

    /**
     * Taller neighbors shade the cap. Each stamps its footprint a few times along the direction its
     * shadow falls, so the shadow is deepest at the contact and thins toward its tip. The left light
     * lives in green and the right light in blue, and each shadow removes only its own light.
     */
    private fun shade(canvas: Canvas, center: PointF, outline: List<PointF>, top: List<PointF>, height: Float, shadows: FloatArray) {
        var clipped = false
        for (n in NEIGHBORS.indices) {
            val step = shadows[n * 3 + 2]
            if (step < 16f) continue
            if (!clipped) {
                clipped = true
                canvas.save()
                path.rewind()
                path.moveTo(top.first().x, top.first().y)
                for (i in 1 until top.size) path.lineTo(top[i].x, top[i].y)
                path.close()
                canvas.clipPath(path)
                ink.xfermode = multiply
            }
            val x = center.x + shadows[n * 3]
            val y = center.y - height + shadows[n * 3 + 1]
            val side = if (shadows[n * 3] < 0f) 1f else -1f
            // The cell shape is close enough for a neighbor's footprint.
            path.rewind()
            path.moveTo(x + outline.first().x * 1.12f, y + outline.first().y * 1.12f)
            for (i in 1 until outline.size) path.lineTo(x + outline[i].x * 1.12f, y + outline[i].y * 1.12f)
            path.close()
            val reach = minOf(step * .5f, 74f)
            ink.color = if (side > 0f) Color.rgb(214, 128, 236) else Color.rgb(214, 236, 128)
            for (s in 1..3) {
                path.offset(side * reach / 3f, reach * .16f)
                canvas.drawPath(path, ink)
            }
        }
        if (clipped) {
            ink.xfermode = null
            canvas.restore()
        }
    }

    private fun channels(sky: Float, left: Float, right: Float) =
        Color.rgb(sky.toInt().coerceIn(0, 255), left.toInt().coerceIn(0, 255), right.toInt().coerceIn(0, 255))

    fun release() {
        stone = null
        haze = null
        lights.fill(null)
        vertices = FloatArray(0)
        relief = FloatArray(0)
        sunlight = IntArray(0)
    }

    private companion object {
        const val COL_STEP = 115f
        const val ROW_STEP = 74f
        const val MARGIN = 100f
        const val WIDTH = 1000f + 2 * MARGIN
        const val MESH_COLS = 24
        const val EMBER_SCALE = 0.42f
        const val EMBER_DEPTH = 0.75f
        const val EMBER_GAIN = 1.7f
        const val PLUMES = 7
        /** Rows behind and to the sides: only these can shade a cap the viewer sees. */
        val NEIGHBORS = arrayOf(-1 to -1, -1 to 0, -1 to 1, 0 to -1, 0 to 1)
    }
}
