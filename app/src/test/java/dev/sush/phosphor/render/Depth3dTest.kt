package dev.sush.phosphor.render

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class Depth3dTest {
    private fun camera(pitch: Float = 0f, yaw: Float = 0f) =
        Camera3().apply { set(0f, 0f, 0f, yaw, pitch, 1000f, 500f, 1000f) }

    @Test fun cameraFollowsWorldAxes() {
        val camera = camera()
        assertTrue(camera.project(10f, 20f, 100f))
        assertEquals(600f, camera.x, .01f)
        assertEquals(800f, camera.y, .01f)
        assertEquals(10f, camera.scale, .01f)
        assertFalse(camera.project(0f, 0f, -5f))

        val down = camera(pitch = .3f)
        assertTrue(down.project(0f, 0f, 100f))
        assertTrue("Looking down lifts what is straight ahead", down.y < 1000f)
        val right = camera(yaw = .3f)
        assertTrue(right.project(0f, 0f, 100f))
        assertTrue("Looking right moves what is straight ahead left", right.x < 500f)
    }

    @Test fun groundNormalsPointUpAndSheetNormalsFaceTheViewer() {
        val ground = Surface3(3, 3)
        val sheet = Surface3(3, 3)
        for (j in 0..2) for (i in 0..2) {
            ground.set(i, j, i.toFloat(), 0f, -j.toFloat())
            sheet.set(i, j, i.toFloat(), -j.toFloat(), 0f)
        }
        ground.normals()
        sheet.normals()
        for (at in 0 until 9) {
            assertEquals(1f, ground.ny[at], .001f)
            assertEquals(-1f, sheet.nz[at], .001f)
        }
    }

    @Test fun lightFollowsTheNormalAndRollsHighlightsOff() {
        val light = Light3().apply {
            aim(0f, 1f, -1f)
            colors(Color.WHITE, Color.WHITE, Color.WHITE)
            rimStrength = 0f
        }
        val base = Color.rgb(120, 120, 120)
        val facing = light.shade(0f, .7071f, -.7071f, base)
        val away = light.shade(0f, -.7071f, .7071f, base)
        assertTrue(Color.red(facing) > Color.red(away) + 60)
        assertTrue(Color.red(light.shade(0f, .7071f, -.7071f, base, shadow = 0f)) < Color.red(facing))
        var last = -1
        for (value in 0..900 step 10) {
            val next = Light3.shoulder(value.toFloat())
            assertTrue(next in last..255)
            last = next
        }
    }

    @Test fun nearRowsCoverFarRowsAndHiddenPointsDropTheirCells() {
        val bitmap = Bitmap.createBitmap(100, 200, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap).apply { scale(.1f, .1f) }
        val surface = Surface3(2, 4)
        val z = floatArrayOf(200f, 150f, 100f, -50f)
        for (j in 0..3) for (i in 0..1) surface.set(i, j, (i - .5f) * 60f, if (j < 2) 0f else 1f, z[j])
        surface.colors.fill(Color.RED, 0, 4)
        surface.colors.fill(Color.GREEN, 4, 8)
        surface.project(camera())
        assertTrue(surface.hidden[6])
        surface.draw(canvas, Paint())
        val near = bitmap.getPixel(50, 99)
        assertEquals(255, Color.alpha(near))
        assertTrue(Color.green(near) > 60)
        assertEquals("Cells behind the camera are skipped", 0, bitmap.getPixel(50, 199))
        bitmap.recycle()
    }
}
