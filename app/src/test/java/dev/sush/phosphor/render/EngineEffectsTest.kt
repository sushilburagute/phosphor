package dev.sush.phosphor.render

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.RuntimeShader
import dev.sush.phosphor.model.Scene
import dev.sush.phosphor.model.SceneRegistry
import dev.sush.phosphor.model.WallpaperCatalog
import dev.sush.phosphor.model.WallpaperSettings
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class EngineEffectsTest {
    private val renderer = WallpaperRenderer()
    private fun render(s: WallpaperSettings): Bitmap {
        val image = Bitmap.createBitmap(160, 320, Bitmap.Config.ARGB_8888)
        renderer.draw(Canvas(image), 160, 320, 2f, WallpaperCatalog.find(s.presetId), s)
        return image
    }

    @Test fun shaderProgramsCompileAndSoftwareFallbackIsPixelIdentical() {
        for (spec in SceneRegistry.all.filter { it.supportsGpu }) {
            RuntimeShader(shaderSource(spec.scene))
            val s = WallpaperSettings(spec.preset.id)
            assertTrue(spec.preset.name, render(s).sameAs(render(s.copy(gpuEffects = true))))
        }
        renderer.release()
    }

    @Test fun secondaryControlsChangeArtworkAndRevisitingSeedsRestoresTheScene() {
        for (spec in SceneRegistry.all.filter { it.controls.size > 1 && it.scene != Scene.PHOTO }) {
            val s = WallpaperSettings(spec.preset.id, seed = 184)
            val frame = render(s)
            assertFalse(spec.preset.name, frame.sameAs(render(s.copy(depth = .1f))))
            assertFalse(spec.preset.name, frame.sameAs(render(s.copy(seed = 817))))
            assertTrue(spec.preset.name, frame.sameAs(render(s)))
        }
        renderer.release()
    }

    @Test fun batteryAndChargingAreIndependentOptIns() {
        val s = WallpaperSettings()
        val frame = render(s)
        renderer.effects.batteryPercent = 12
        assertTrue(frame.sameAs(render(s)))
        assertFalse(frame.sameAs(render(s.copy(batteryReactive = true))))
        renderer.effects.charging = true
        assertTrue(frame.sameAs(render(s.copy(batteryReactive = true))))
        assertFalse(frame.sameAs(render(s.copy(chargingGlow = true))))
        assertFalse(frame.sameAs(render(s.copy(adaptiveContrast = true))))
        renderer.release()
    }
}
