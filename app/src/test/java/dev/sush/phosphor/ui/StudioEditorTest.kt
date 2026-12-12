package dev.sush.phosphor.ui

import android.graphics.Color
import dev.sush.phosphor.model.WallpaperSettings
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class StudioEditorTest {
    @Test fun draggingIsOneEditAndNewChangesInvalidateRedo() {
        val original = WallpaperSettings()
        val history = EditHistory(original)
        val halfway = original.copy(speed = .3f)
        val end = original.copy(speed = .1f)
        history.begin()
        history.record(original, halfway)
        history.record(halfway, end)
        history.end()
        assertEquals(original, history.undo(end))
        assertFalse(history.canUndo)
        assertEquals(end, history.redo(original))
        assertEquals(original, history.undo(end))
        history.record(original, halfway)
        assertFalse(history.canRedo)
        assertEquals(original, history.undo(halfway))
    }

    @Test fun curatedColorsRemainValidCustomPalettes() {
        for ((id, options) in sceneColors) {
            assertEquals(id, dev.sush.phosphor.model.WallpaperCatalog.find(id).id)
            for ((_, colors) in options) {
                assertEquals(3, colors.distinct().size)
                assertEquals(listOf(colors), decodePaletteLibrary(colors.joinToString(",")))
            }
        }
    }

    @Test fun colorsAreOpaqueAndTransparentPixelsAreIgnored() {
        val pixels = IntArray(100) { if (it < 70) Color.TRANSPARENT else if (it < 90) Color.RED else Color.GREEN }
        val colors = photoColors(pixels)
        assertEquals(Color.RED, colors[1])
        assertEquals(Color.GREEN, colors[2])
        assertTrue(colors.all { Color.alpha(it) == 255 })
        assertEquals(listOf(colors), decodePaletteLibrary("0;bad;"+colors.joinToString(",")))
        assertEquals(3, photoColors(intArrayOf(Color.BLACK)).size)
    }

    @Test fun limitBitmapAllocationAndKeepTheLoopPeriodic() {
        assertTrue(validExportSize(2160, 3840))
        assertTrue(validExportSize(1080, 2400))
        assertFalse(validExportSize(8192, 8192))
        assertFalse(validExportSize(128, 8192))
        assertFalse(validExportSize(Int.MAX_VALUE, Int.MAX_VALUE))
        assertEquals(loopTime(0), loopTime(96), 0f)
        assertEquals(loopTime(1), loopTime(95), .001f)
        assertTrue(loopTime(48) > loopTime(0))
    }
}
