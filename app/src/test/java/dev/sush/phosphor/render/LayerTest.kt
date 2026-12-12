package dev.sush.phosphor.render

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import dev.sush.phosphor.model.WallpaperSettings
import dev.sush.phosphor.platform.SettingsStore
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LayerTest {
    private fun frame() = Bitmap.createBitmap(240, 480, Bitmap.Config.ARGB_8888)

    @Test fun importedLayerSettingsAreBoundedAndOptIn() {
        assertEquals(WallpaperSettings(), SettingsStore.decode(JSONObject()))
        val value = SettingsStore.decode(JSONObject().put("studioLayers", -1).put("depth", 50))
        assertEquals(0, value.studioLayers)
        assertEquals(1f, value.depth)
    }

    @Test fun eachLayerDrawsAndStillModeFreezesMotion() {
        fun draw(mask: Int, time: Float) = frame().also {
            val canvas = Canvas(it)
            canvas.scale(.24f, .24f)
            StudioLayers.draw(canvas, WallpaperSettings(studioLayers = mask, reducedMotion = true), time)
        }
        for (mask in listOf(1, 2, 4)) {
            assertFalse(frame().sameAs(draw(mask, 0f)))
            assertTrue(draw(mask, 0f).sameAs(draw(mask, 5f)))
        }
    }

    @Test fun meshSeparatesContrastingSubjectAndPinsEdges() {
        val input = frame().apply { eraseColor(Color.BLUE) }
        val paint = Paint().apply { color = Color.WHITE }
        Canvas(input).drawRect(50f, 120f, 190f, 360f, paint)
        val mesh = PhotoMesh(input)
        fun move(offset: Float) = frame().also {
            mesh.draw(Canvas(it), input, RectF(0f, 0f, 240f, 480f), paint, offset, 0f)
        }
        val moved = move(12f)
        assertFalse(moved.sameAs(move(0f)))
        assertEquals(Color.BLUE, moved.getPixel(0, 200))
        assertEquals(Color.BLUE, moved.getPixel(239, 200))
    }
}
