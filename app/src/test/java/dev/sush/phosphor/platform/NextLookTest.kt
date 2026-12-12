package dev.sush.phosphor.platform

import dev.sush.phosphor.model.WallpaperSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NextLookTest {
    private val first = SavedLook("1", "Slow", WallpaperSettings(speed = 0.1f))
    private val second = SavedLook("2", "Fast", WallpaperSettings(speed = 0.8f))

    @Test
    fun cycleStartsAtFirstDistinctLookThenWrapsInLibraryOrder() {
        val saved = listOf(first, first.copy(id = "3"), second)
        assertEquals(first, nextLook(WallpaperSettings(), saved))
        assertEquals(second, nextLook(first.settings, saved))
        assertEquals(first, nextLook(second.settings, saved))
    }

    @Test
    fun unavailableScenesAndMissingImagesCannotReplaceTheCurrentWallpaper() {
        val missing = WallpaperSettings(presetId = "image-custom", imagePath = null)
        val retired = WallpaperSettings(presetId = "retired")
        val saved = listOf(first, second.copy(settings = missing), second.copy(settings = retired))
        assertNull(nextLook(first.settings, saved))
        assertNull(nextLook(first.settings, emptyList()))
    }
}
