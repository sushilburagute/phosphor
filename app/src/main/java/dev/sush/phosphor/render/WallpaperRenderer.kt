package dev.sush.phosphor.render

import androidx.core.graphics.withScale

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrixColorFilter
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import androidx.core.graphics.withSave
import dev.sush.phosphor.model.Scene
import dev.sush.phosphor.model.SceneRegistry
import dev.sush.phosphor.model.ScenePalette
import dev.sush.phosphor.model.WallpaperKind
import dev.sush.phosphor.model.WallpaperPreset
import dev.sush.phosphor.model.WallpaperSettings
import dev.sush.phosphor.render.RenderKit.Companion.alpha
import dev.sush.phosphor.render.RenderKit.Companion.fraction
import dev.sush.phosphor.render.RenderKit.Companion.hash
import dev.sush.phosphor.render.RenderKit.Companion.mix
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/**
 * The renderer shared by the gallery, editor, exported stills and the WallpaperService.
 *
 * Give each surface its own instance: it caches shaders, noise, imported bitmaps and scene geometry.
 * Call [release] when that surface is destroyed. Offsets are -1..1.
 * Artwork is drawn in a 1000-unit-wide space so it is independent of screen density.
 *
 * Readability is part of the composition. Artwork stays dark behind the clock and dock.
 * [LEGIBILITY_TOP] and [LEGIBILITY_BOTTOM] add a soft veil of
 * ground color in those zones; the renderer tests measure label contrast for every preset.
 */
class WallpaperRenderer {
    internal val effects = StudioEffects()
    private val kit = RenderKit()
    private val shaders = SceneShaders()
    private val frame = Frame()
    private val halftone = Halftone()
    private val orbit = OrbitScene(kit)
    private val aurora = AuroraScene(kit)
    private val ascii = AsciiScene(kit)
    private val gradient = GradientScene(kit)
    private val glass = GlassScene(kit)
    private val texture = TextureScene(kit, halftone)
    private val sky = NightSky(kit)
    private val sea = Underwater(kit)
    private val material = MaterialStudies(kit)
    private val weave = SilkStudies(kit)
    private val bokeh = Bokeh()

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val rect = RectF()
    private var noise: Bitmap? = null
    private var noiseShader: Shader? = null
    private var importedBitmap: Bitmap? = null
    private var importedPath: String? = null
    private val toneLayer = Paint()
    private var toneFilter: ColorMatrixColorFilter? = null
    private var toneShadow = 0
    private var toneHighlight = 0
    private var veilKey = 0L
    private var veilTop: Shader? = null
    private var veilBottom: Shader? = null
    private var groundShader: Shader? = null
    private var groundColor = 0
    private var groundLift = 0
    private var groundHeight = 0f

    /** Tests measure small bitmaps at full on-device density; 0 means derive from width. */
    internal var forcedDetail = 0f
    internal var musicSpectrum: EchoSpectrum? = null

    fun draw(
        canvas: Canvas,
        width: Int,
        height: Int,
        timeSeconds: Float,
        preset: WallpaperPreset,
        settings: WallpaperSettings,
        offsetX: Float = 0f,
        offsetY: Float = 0f,
        reveal: Float = 1f,
        unlockReveal: Float = 1f,
        detailScale: Float = 1f,
        tiltX: Float = 0f,
        tiltY: Float = 0f,
    ) {
        if (width <= 0 || height <= 0) return
        val h = 1000f * height / width
        val still = settings.reducedMotion
        val f = frame
        f.h = h
        val spec = SceneRegistry.spec(preset.id)
        val scene = spec.scene
        f.seed = settings.seed
        f.depth = if (settings.depth.isFinite()) settings.depth.coerceIn(0f, 1f) - .5f else 0f
        f.music = if (spec.supportsMusic && settings.musicReactive && !still && settings.speed > 0f) musicSpectrum else null
        f.composition = if (settings.composition.isFinite()) settings.composition.coerceIn(0f, 1f) - 0.5f else 0f
        f.liveColors = settings.liveColors && settings.colorCount == 3
        f.amount = finiteUnit(settings.intensity)
        f.t = if (still) 0f else timeSeconds.takeIf { it.isFinite() }?.times(finiteUnit(settings.speed) * 1.35f) ?: 0f
        if (settings.seed != 0 && preset.kind != WallpaperKind.IMAGE) {
            val variation = hash(settings.seed)
            f.t += (variation and 1023) * .069f
            f.composition = (f.composition * .65f + ((variation ushr 10 and 1023) / 1023f - .5f) * .7f)
        }
        f.reveal = if (still || !settings.wakeReveal) 1f else finiteUnit(reveal)
        val awake = if (still || !settings.unlockAnimation) 1f else finiteUnit(unlockReveal)
        // Size determines the default density. Only a live engine adapts it under load.
        f.detail = if (forcedDetail > 0f) forcedDetail else {
            val scale = if (detailScale.isFinite()) detailScale.coerceIn(0.1f, 1f) else 1f
            (width / 1080f).coerceIn(0.35f, 1f) * scale
        }
        // Layered camera movement also works on launchers that never report page offsets.
        if (settings.parallax && !still) {
            // The shorter sweep rides on a slower drift. Keep the combined camera
            // inside [-1, 1] even at the edge of a launcher page.
            val tilt = if (settings.tiltParallax) 0.48f else 0f
            f.offsetX = (0.64f * safeOffset(offsetX) + 0.28f * sin(f.t * 0.43f) + 0.08f * sin(f.t * 0.19f) +
                tilt * safeOffset(tiltX)).coerceIn(-1f, 1f)
            f.offsetY = (0.60f * safeOffset(offsetY) + 0.30f * sin(f.t * 0.31f) - 0.10f * sin(f.t * 0.53f) +
                tilt * safeOffset(tiltY)).coerceIn(-1f, 1f)
        } else {
            f.offsetX = 0f
            f.offsetY = 0f
        }
        // Short palettes are luminance treatments of the finished scene, including any
        // fixed material colors, reflections and stars. Preserve the original light field.
        val useTones = settings.colorCount < 3
        val palette = if (useTones) preset.colors else settings.resolvedColors(preset)
        f.c0 = palette.getOrElse(0) { Color.BLACK }
        f.c1 = palette.getOrElse(1) { 0xFF92D9CE.toInt() }
        f.c2 = palette.getOrElse(2) { 0xFFC2A2E2.toInt() }
        kit.prepare(f)

        canvas.withScale(width / 1000f, width / 1000f, 0f, 0f) {
            canvas.clipRect(0f, 0f, 1000f, h)
            val toneSave = if (useTones) {
                val tones = settings.resolvedColors(preset)
                toneLayer.colorFilter = duotoneFilter(tones[0], tones[1])
                canvas.saveLayer(0f, 0f, 1000f, h, toneLayer)
            } else -1
            paint.shader = null
            paint.xfermode = null
            paint.alpha = 255
            paint.color = f.c0
            // The ground gradient already fills every pixel for opaque palettes.
            if (Color.alpha(f.c0) < 255) canvas.drawRect(0f, 0f, 1000f, h, paint)
            ground(canvas, f, space = preset.kind == WallpaperKind.ORBIT)

            canvas.withSave {
                val zoom = 1f + (1f - awake) * 0.055f
                scale(zoom, zoom, 500f, h * 0.5f)
                if (settings.seed != 0 && preset.kind != WallpaperKind.IMAGE) {
                    val v = hash(settings.seed)
                    val scale = 1.03f + (v ushr 20 and 255) * .0007f
                    scale(if (v and (1 shl 28) == 0) scale else -scale, scale, 500f, h * .5f)
                }
                when (scene) {
                    Scene.STARFALL -> sky.starfall(canvas, f)
                    Scene.TOPOGRAPHY -> material.topography(canvas, f)
                    Scene.HALFTONE -> material.halftone(canvas, f)
                    Scene.SILK -> weave.silk(canvas, f)
                    Scene.LEAK -> weave.film(canvas, f)
                    Scene.EXPOSURE, Scene.THRESHOLD, Scene.RINGFALL, Scene.FIRST_LIGHT, Scene.NEBULA,
                    Scene.EVENT_HORIZON, Scene.SKYLINE -> orbit.draw(canvas, f, scene)
                    Scene.VEIL, Scene.SOLSTICE -> aurora.draw(canvas, f, scene == Scene.SOLSTICE)
                    Scene.SIGNAL, Scene.ECHO -> ascii.draw(canvas, f, terminal = scene == Scene.ECHO)
                    Scene.DAYBREAK, Scene.TIDE -> gradient.draw(canvas, f, scene == Scene.TIDE)
                    Scene.PRISM -> glass.draw(canvas, f)
                    Scene.BLOOM -> sea.jellies(canvas, f)
                    Scene.SATIN, Scene.BASALT, Scene.PIXELS -> texture.draw(canvas, f, scene)
                    Scene.PHOTO -> drawImage(canvas, f, settings, detailScale)
                }
                if (settings.gpuEffects && spec.supportsGpu && detailScale >= .72f) shaders.draw(canvas, f, scene)
                if (settings.studioLayers != 0) StudioLayers.draw(canvas, settings, f.t)
            }

            veil(canvas, f, preset.kind == WallpaperKind.IMAGE)
            if (preset.kind != WallpaperKind.IMAGE && scene != Scene.PIXELS) {
                drawNoise(canvas, h, 15, heavy = scene == Scene.SATIN)
            }
            if (useTones) canvas.restoreToCount(toneSave)
            effects.draw(canvas, h, settings, f.c1, f.t)
            // "Calm" darkens the artwork to give launcher labels more contrast.
            paint.shader = null
            paint.color = Color.BLACK
            paint.alpha = max(finiteUnit(settings.darken) * 210f, (1f - awake) * 78f).toInt()
            if (paint.alpha > 0) canvas.drawRect(0f, 0f, 1000f, h, paint)
            if (f.reveal < 1f) {
                val v = 1f - RenderKit.smooth(f.reveal)
                paint.alpha = (v * v * 255f).toInt()
                canvas.drawRect(0f, 0f, 1000f, h, paint)
            }
            paint.alpha = 255
        }
    }

    /** A quiet base gradient. Space keeps the bare ground, which OLED panels show as near black. */
    private fun ground(canvas: Canvas, f: Frame, space: Boolean) {
        val lift = if (space) f.c0 else mix(f.c0, f.c1, 0.07f)
        if (groundShader == null || groundColor != f.c0 || groundLift != lift || groundHeight != f.h) {
            groundColor = f.c0
            groundLift = lift
            groundHeight = f.h
            groundShader = LinearGradient(0f, 0f, 1000f, f.h, intArrayOf(f.c0, lift, f.c0), null, Shader.TileMode.CLAMP)
        }
        paint.shader = groundShader
        canvas.drawRect(0f, 0f, 1000f, f.h, paint)
        paint.shader = null
    }

    /** Ground-colored veils behind the clock/status area and the dock. */
    private fun veil(canvas: Canvas, f: Frame, image: Boolean) {
        val strength = if (image) 1.15f else 1f
        val key = (f.c0.toLong() shl 8) + (f.h.toLong() shl 2) + if (image) 1 else 0
        if (key != veilKey || veilTop == null) {
            veilKey = key
            val base = mix(f.c0, Color.BLACK, 0.4f)
            veilTop = LinearGradient(0f, 0f, 0f, f.h * 0.33f,
                intArrayOf(alpha(base, (LEGIBILITY_TOP * 255 * strength).toInt()), alpha(base, (LEGIBILITY_TOP * 140 * strength).toInt()), alpha(base, 0)),
                floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
            veilBottom = LinearGradient(0f, f.h * 0.76f, 0f, f.h,
                intArrayOf(alpha(base, 0), alpha(base, (LEGIBILITY_BOTTOM * 160 * strength).toInt()), alpha(base, (LEGIBILITY_BOTTOM * 255 * strength).toInt())),
                floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP)
        }
        paint.shader = veilTop
        canvas.drawRect(0f, 0f, 1000f, f.h * 0.33f, paint)
        paint.shader = veilBottom
        canvas.drawRect(0f, f.h * 0.76f, 1000f, f.h, paint)
        paint.shader = null
    }

    private var photoMesh: PhotoMesh? = null

    private fun drawImage(canvas: Canvas, f: Frame, settings: WallpaperSettings, detailScale: Float) {
        loadImage(settings.imagePath)
        val bitmap = importedBitmap
        if (bitmap == null) {
            gradient.draw(canvas, f, false)
            return
        }
        val travel = 1f + f.depth * 1.5f
        val motion = if (settings.reducedMotion) 0f else f.amount * travel
        val h = f.h
        // Reserve overscan in both axes, including landscape and foldables,
        // for the combined image drift and surface parallax.
        val travelX = 32f * motion + if (settings.parallax && !settings.reducedMotion) f.travelX * travel else 0f
        val travelY = 38f * motion + if (settings.parallax && !settings.reducedMotion) f.travelY * travel else 0f
        val scale = max((1000f + 2f * travelX) / bitmap.width, (h + 2f * travelY) / bitmap.height)
        val bw = bitmap.width * scale
        val bh = bitmap.height * scale
        val driftX = sin(f.t * 0.4f) * 32f * motion + f.shiftX(travel)
        val driftY = cos(f.t * 0.31f) * 38f * motion + f.shiftY(travel)
        val left = cropOrigin(1000f, bw, settings.imageFocusX, travelX) + driftX
        val top = cropOrigin(h, bh, settings.imageFocusY, travelY) + driftY
        rect.set(left, top, left + bw, top + bh)
        paint.shader = null
        paint.alpha = 255
        val tinted = settings.palette != ScenePalette.ORIGINAL && settings.colorCount == 3
        paint.colorFilter = if (tinted) duotoneFilter(f.c0, f.c1) else null
        if (settings.photoDepth && !settings.reducedMotion && detailScale >= .72f) {
            val mesh = photoMesh ?: PhotoMesh(bitmap).also { photoMesh = it }
            mesh.draw(canvas, bitmap, rect, paint, driftX * .24f, driftY * .24f)
        } else canvas.drawBitmap(bitmap, null, rect, paint)
        paint.colorFilter = null
        motes(canvas, f, (36f + 72f * f.composition).toInt(), if (tinted) f.c2 else f.c1)
    }

    /** Map source luminance linearly to the selected shadow/highlight pair. */
    private fun duotoneFilter(shadow: Int, highlight: Int): ColorMatrixColorFilter {
        toneFilter?.let { if (shadow == toneShadow && highlight == toneHighlight) return it }
        val matrix = FloatArray(20)
        for (channel in 0..2) {
            val shift = 16 - 8 * channel
            val low = (shadow ushr shift) and 255
            val high = (highlight ushr shift) and 255
            val scale = (high - low) / 255f
            val row = channel * 5
            matrix[row] = 0.2126f * scale
            matrix[row + 1] = 0.7152f * scale
            matrix[row + 2] = 0.0722f * scale
            matrix[row + 4] = low.toFloat()
        }
        matrix[18] = 1f
        toneShadow = shadow
        toneHighlight = highlight
        return ColorMatrixColorFilter(matrix).also { toneFilter = it }
    }

    /** Center the subject while reserving enough photo on both sides for the full camera path. */
    private fun cropOrigin(view: Float, image: Float, focus: Float, travel: Float): Float {
        val coordinate = if (focus.isFinite()) focus.coerceIn(0f, 1f) else 0.5f
        val farEdge = (view - image + travel).coerceAtMost(-travel)
        return (view * 0.5f - image * coordinate).coerceIn(farEdge, -travel)
    }

    /** Lights at different distances: sharp near the focal plane, wide and faint in front of it. */
    private fun motes(canvas: Canvas, f: Frame, count: Int, color: Int) {
        for (i in 0 until count) {
            val near = fraction(i * 53 + 907).let { it * it }
            val x0 = fraction(i * 17 + 101) * 1100f - 50f
            val y0 = fraction(i * 31 + 503) * (f.h + 100f) - 50f
            val pace = 0.6f + 1.5f * near
            val x = x0 + sin(f.t * 0.33f + i * 0.83f) * 48f * f.amount * pace + f.shiftX(0.7f + 2.1f * near)
            val y = ((y0 + 70f - f.t * 14f * f.amount * pace) % (f.h + 140f) + f.h + 140f) % (f.h + 140f) - 70f +
                cos(f.t * 0.27f + i * 1.37f) * 45f * f.amount + f.shiftY(0.7f + 2.1f * near)
            val twinkle = 0.8f + 0.2f * sin(f.t * 0.9f + i * 2.1f)
            val slot = i and 3
            bokeh.draw(canvas, kit, slot, mix(color, Color.WHITE, slot * 0.25f), x, y,
                1.1f + 2f * fraction(i + 810) + 3f * near, 30f * max(0f, near - 0.22f),
                ((40f + 90f * fraction(i + 430) + 190f * near) * twinkle).toInt())
        }
    }

    private fun loadImage(path: String?) {
        if (path == importedPath) return
        importedBitmap?.recycle()
        importedBitmap = null
        photoMesh = null
        importedPath = path
        if (path.isNullOrBlank()) return
        try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(path, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return
            var sample = 1
            while (max(bounds.outWidth, bounds.outHeight) / sample > 2048) sample *= 2
            importedBitmap = BitmapFactory.decodeFile(path, BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.ARGB_8888
            })
        } catch (_: RuntimeException) {
            // Corrupt or removed private imports show the procedural fallback.
        } catch (_: OutOfMemoryError) {
            // Keep the wallpaper service alive even under system memory pressure.
        }
    }

    private fun ensureNoise() {
        if (noise != null) return
        val pixels = IntArray(160 * 160)
        for (i in pixels.indices) {
            val shade = hash(i + 1847) and 255
            pixels[i] = if (shade > 127) alpha(Color.WHITE, (shade - 127) * 2) else alpha(Color.BLACK, (127 - shade) * 2)
        }
        val bitmap = Bitmap.createBitmap(pixels, 160, 160, Bitmap.Config.ARGB_8888)
        noise = bitmap
        noiseShader = BitmapShader(bitmap, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT).apply {
            setLocalMatrix(Matrix().apply { setScale(1.35f, 1.35f) })
        }
    }

    // Fine grain ties the procedural artwork together without animated noise shimmer.
    private fun drawNoise(canvas: Canvas, h: Float, opacity: Int, heavy: Boolean) {
        ensureNoise()
        paint.shader = noiseShader
        paint.alpha = if (heavy) opacity * 2 else opacity
        canvas.drawRect(0f, 0f, 1000f, h, paint)
        paint.alpha = 255
        paint.shader = null
    }

    fun release() {
        musicSpectrum = null
        shaders.release()
        frame.music = null
        importedBitmap?.recycle()
        importedBitmap = null
        importedPath = null
        photoMesh = null
        toneFilter = null
        toneLayer.colorFilter = null
        noise?.recycle()
        noise = null
        noiseShader = null
        halftone.release()
        texture.release()
        orbit.release()
        aurora.release()
        ascii.release()
        gradient.release()
        glass.release()
        sky.release()
        sea.release()
        material.release()
        weave.release()
        bokeh.release()
        kit.release()
        veilTop = null
        veilBottom = null
        veilKey = 0
        groundShader = null
    }

    private fun finiteUnit(value: Float): Float = if (value.isFinite()) value.coerceIn(0f, 1f) else 0f
    private fun safeOffset(value: Float): Float = if (value.isFinite()) value.coerceIn(-1f, 1f) else 0f

    companion object {
        /** Peak veil opacity behind the status bar and clock. */
        const val LEGIBILITY_TOP = 0.5f
        /** Peak veil opacity behind the dock and navigation area. */
        const val LEGIBILITY_BOTTOM = 0.55f
    }
}
