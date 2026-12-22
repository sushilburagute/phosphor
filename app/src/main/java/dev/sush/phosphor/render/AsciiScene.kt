package dev.sush.phosphor.render

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import dev.sush.phosphor.render.RenderKit.Companion.alpha
import dev.sush.phosphor.render.RenderKit.Companion.fraction
import dev.sush.phosphor.render.RenderKit.Companion.hash
import dev.sush.phosphor.render.RenderKit.Companion.mix
import dev.sush.phosphor.render.RenderKit.Companion.smooth
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Light rendered as characters. Glyph density stands in for brightness, the way ASCII art maps
 * tone to ink: " .:-=+*#%@". Signal bloom is a beam that comes out of the distance: streaks at
 * several focus distances and three sheets of characters share one vanishing point. Echo trace
 * ([AsciiAfterimage]) is a landscape of recorded traces. Both queue characters in [AsciiGlyphs].
 */
internal class AsciiScene(private val k: RenderKit) {
    private val glyphs = AsciiGlyphs()
    private val afterimage = AsciiAfterimage(k, glyphs)
    private val light = Paint()

    // Streaks are strips of ACROSS x ALONG vertices that fade out on every side.
    private val verts = FloatArray(STRIPS * ACROSS * ALONG * 2)
    private val colors = IntArray(STRIPS * ACROSS * ALONG)
    private val indices = ShortArray(STRIPS * (ACROSS - 1) * (ALONG - 1) * 6)
    private var strips = 0

    // The beam in artwork units. A point s = 1 is near the viewer and s = 0 is the vanishing point.
    private var farX = 0f; private var farY = 0f
    private var nearX = 0f; private var nearY = 0f
    private var sideX = 0f; private var sideY = 0f

    init {
        var n = 0
        for (strip in 0 until STRIPS) for (j in 0 until ALONG - 1) for (i in 0 until ACROSS - 1) {
            val a = strip * ACROSS * ALONG + j * ACROSS + i
            val b = a + ACROSS
            indices[n++] = a.toShort(); indices[n++] = (a + 1).toShort(); indices[n++] = (b + 1).toShort()
            indices[n++] = a.toShort(); indices[n++] = (b + 1).toShort(); indices[n++] = b.toShort()
        }
    }

    fun draw(canvas: Canvas, f: Frame, terminal: Boolean) {
        glyphs.ensure()
        if (terminal) afterimage.draw(canvas, f) else signal(canvas, f)
    }

    private fun signal(canvas: Canvas, f: Frame) {
        val h = f.h
        val t = f.t * (0.35f + 0.3f * f.amount)
        val reveal = smooth(f.reveal)
        val slide = -f.composition * 0.34f * h
        farX = 985f + 40f * f.variation(7) + f.shiftX(0.2f)
        farY = h * 0.235f + slide * 0.35f + f.shiftY(0.2f)
        nearX = 95f + 160f * f.variation(19) + f.shiftX(1.5f)
        nearY = h * 0.76f + slide + f.shiftY(1.5f)
        val dx = farX - nearX; val dy = farY - nearY
        val length = sqrt(dx * dx + dy * dy)
        // Across the beam, positive toward the lower right.
        sideX = -dy / length; sideY = dx / length

        k.glow(canvas, k.glowB, nearX + 190f, nearY + h * 0.05f, 520f, h * 0.2f, (46 * reveal).toInt(), RenderKit.Mode.SCREEN)
        k.glow(canvas, k.glowA, nearX + 180f, nearY - h * 0.17f, 620f, h * 0.21f, (50 * reveal).toInt(), RenderKit.Mode.SCREEN)
        streaks(canvas, f, t, reveal)
        k.additive(glyphs.paint, true)
        sheet(canvas, f, t, reveal, 1, -190f, -0.22f, 0.9f)
        sheet(canvas, f, t, reveal, 2, 190f, 0.24f, 0.9f)
        sheet(canvas, f, t, reveal, 0, 0f, 0f, 1f)
        glyphs.flush(canvas)
        k.reset(glyphs.paint)
        // The far end of the beam blooms where the streaks gather.
        val x = farX - dx * 0.1f; val y = farY - dy * 0.1f
        k.glow(canvas, k.glowA, x, y, 170f, 150f, (74 * reveal).toInt(), RenderKit.Mode.SCREEN)
        k.glow(canvas, k.glowWhite, x, y, 40f, 46f, (120 * reveal).toInt(), RenderKit.Mode.SCREEN)
    }

    /** Blue on the upper side, a white core, a warm sliver and then red below, like a prism edge. */
    private fun tint(f: Frame, v: Float): Int {
        val u = v / 150f
        return when {
            u > 0.75f -> mix(WARM, f.c2, (u - 0.75f) / 0.35f)
            u > 0.3f -> mix(Color.WHITE, WARM, (u - 0.3f) / 0.45f)
            u > -0.3f -> Color.WHITE
            else -> mix(Color.WHITE, f.c1, (-u - 0.3f) / 0.55f)
        }
    }

    private fun streaks(canvas: Canvas, f: Frame, t: Float, reveal: Float) {
        strips = 0
        // The body of the beam: broad, out of focus, and steady.
        strip(-150f, 160f, 0.03f, 1.75f, f.c1, 0.42f * reveal)
        strip(155f, 130f, 0.03f, 1.75f, f.c2, 0.46f * reveal)
        strip(66f, 60f, 0.02f, 1.75f, WARM, 0.26f * reveal)
        strip(2f, 78f, 0.01f, 1.7f, Color.WHITE, 0.42f * reveal)
        strip(2f, 46f, 0f, 0.42f, Color.WHITE, 0.85f * reveal)
        val n = (STRIPS - 5) * (0.45f + 0.55f * f.detail)
        for (i in 0 until n.toInt()) {
            val r = fraction(i * 7 + 1 + f.seed) * 2f - 1f
            val wide = i % 4 == 0
            val v = if (wide) r * 760f else r * abs(r) * 330f
            // Each streak rushes out of the distance; s grows faster as it nears the viewer.
            val clock = t * (0.10f + 0.12f * fraction(i * 7 + 3)) + fraction(i * 7 + 4)
            val u = clock - floor(clock)
            val z = 7f * (1f - u) - 0.45f
            val span = 0.7f + 3f * fraction(i * 7 + 2)
            val s0 = 1f / (1f + z + span); val s1 = 1f / (1f + z)
            // Sharp in the middle distance, soft up close.
            val blur = abs(s1 - 0.5f)
            val width = (2.6f + 4.5f * fraction(i * 7 + 5)) * (1f + 5.5f * blur * blur * (if (wide) 2.6f else 1f))
            val level = (if (wide) 0.42f else 0.95f) * smooth(u * 5f) * smooth((1f - u) * 4f) / (1f + 1.4f * blur)
            val color = if (wide) (if (v < 0f) f.c1 else f.c2) else tint(f, v)
            strip(v, width, s0, s1, color, level * reveal)
        }
        k.additive(light, true)
        val vertices = strips * ACROSS * ALONG
        if (canvas.supportsVertices()) {
            canvas.drawVertices(Canvas.VertexMode.TRIANGLES, vertices * 2, verts, 0, null, 0, colors, 0, indices, 0,
                strips * (ACROSS - 1) * (ALONG - 1) * 6, light)
        } else {
            for (i in 0 until strips) {
                val a = i * ACROSS * ALONG + ACROSS / 2
                val b = a + ACROSS * (ALONG - 1)
                light.color = colors[a + ACROSS * (ALONG - 2)]
                light.strokeWidth = abs(verts[(b + 1) * 2] - verts[(b - 1) * 2]).coerceIn(1f, 60f)
                canvas.drawLine(verts[a * 2], verts[a * 2 + 1], verts[b * 2], verts[b * 2 + 1], light)
            }
        }
        k.reset(light)
    }

    /** A soft-edged blade of light at offset [v] from the axis, tapering toward the vanishing point. */
    private fun strip(v: Float, width: Float, s0: Float, s1: Float, color: Int, level: Float) {
        if (strips == STRIPS) return
        var at = strips++ * ACROSS * ALONG
        for (j in 0 until ALONG) {
            val s = s0 + (s1 - s0) * STATIONS[j]
            val x = farX + (nearX - farX) * s; val y = farY + (nearY - farY) * s
            for (i in 0 until ACROSS) {
                val o = (v + (i - ACROSS / 2) * width * 0.5f) * s
                verts[at * 2] = x + sideX * o; verts[at * 2 + 1] = y + sideY * o
                colors[at++] = alpha(color, (255f * level * ENDS[j] * PROFILE[i]).toInt())
            }
        }
    }

    /**
     * One sheet of characters lying along the beam. Sheets differ in distance from the axis and in
     * parallax. Characters travel toward the viewer and take their color from the light under them.
     */
    private fun sheet(canvas: Canvas, f: Frame, t: Float, reveal: Float, id: Int, offset: Float, lift: Float, strength: Float) {
        val scroll = t * (0.9f + 0.35f * id)
        val first = ceil(-0.42f / ROW + scroll).toInt()
        val slipX = f.shiftX(lift * 5f); val slipY = lift * f.h * 0.16f + f.shiftY(lift * 5f)
        val clock = floor(t * 9f).toInt()
        val front = (t * 0.22f + 0.3f * id).let { it - floor(it) } * 6f - 0.5f
        val h = f.h
        for (j in first until first + ROWS) {
            val z0 = (j - scroll) * ROW; val z1 = z0 + ROW * 0.92f
            val s0 = 1f / (1f + z0); val s1 = 1f / (1f + z1)
            if (s1 < 0.17f) break
            val x0 = farX + (nearX - farX + slipX) * s0; val y0 = farY + (nearY - farY + slipY) * s0
            val x1 = farX + (nearX - farX + slipX) * s1; val y1 = farY + (nearY - farY + slipY) * s1
            val fade = smooth((s1 - 0.17f) / 0.14f) * smooth((1.75f - s0) / 0.4f)
            val near = 1f - abs(z0 - front) / 0.5f
            for (i in -LANES..LANES) {
                val v = (i - 0.5f) * LANE
                val w = v + LANE * 0.92f
                val x = x0 + sideX * v * s0; val y = y0 + sideY * v * s0
                if (x < -60f || x > 1040f || y < -60f || y > h + 60f) continue
                val cell = j * 131 + i * 977 + id * 7919
                val mid = v + offset
                val env = if (id == 0) exp(-(mid / 135f) * (mid / 135f)) + 0.13f else 0.75f * exp(-(v / 120f) * (v / 120f))
                val flow = 0.62f + 0.38f * sin(z0 * 5f + t * 3.2f + sin(v * 0.021f + id) * 1.6f)
                val scramble = if (near > 0f) near * env.coerceAtMost(1f) else 0f
                val random = fraction(cell)
                if (id != 0 && random < 0.45f) continue
                if (reveal < 1f && fraction(cell * 7 + 3) > reveal * 1.2f) continue
                val lum = ((env * flow * (0.66f + 0.34f * random) + scramble * 0.35f) * fade * strength).coerceAtMost(1f)
                if (lum < 0.055f) continue
                val index = if (scramble > 0.4f) AsciiGlyphs.NOISE + hash(cell + clock * 7919) % AsciiGlyphs.NOISE_COUNT
                    else (lum * 8.6f + (random - 0.5f)).toInt().coerceIn(0, AsciiGlyphs.RAMP - 1)
                val color = mix(tint(f, mid), Color.WHITE, scramble * 0.5f)
                // The glyph stands across the beam: its top points toward the vanishing point.
                glyphs.add(canvas, index,
                    x1 + sideX * v * s1, y1 + sideY * v * s1, x1 + sideX * w * s1, y1 + sideY * w * s1,
                    x0 + sideX * w * s0, y0 + sideY * w * s0, x, y,
                    alpha(color, (245f * lum).toInt()))
            }
        }
    }

    fun release() = glyphs.release()

    private companion object {
        const val STRIPS = 150
        const val ACROSS = 5
        const val ALONG = 5
        val PROFILE = floatArrayOf(0f, 0.42f, 1f, 0.42f, 0f)
        val STATIONS = floatArrayOf(0f, 0.22f, 0.55f, 0.88f, 1f)
        val ENDS = floatArrayOf(0f, 0.3f, 0.75f, 1f, 0f)
        const val ROW = 0.062f
        const val ROWS = 90
        const val LANE = 27f
        const val LANES = 13
        val WARM = Color.rgb(255, 206, 130)
    }
}
