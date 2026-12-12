package dev.sush.phosphor.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import dev.sush.phosphor.model.ScenePalette
import dev.sush.phosphor.model.WallpaperSettings
import dev.sush.phosphor.platform.SavedLook
import dev.sush.phosphor.platform.SettingsStore
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w400dp-h840dp-notnight")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ExperienceTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun collectionColorAndFolderUseTheActualDisplayedSettings() {
        val settings = WallpaperSettings()
        val looks = listOf(
            SavedLook("cool", "Cool", settings.copy(palette = ScenePalette.LAGOON), "Quiet"),
            SavedLook("warm", "Warm", settings.copy(palette = ScenePalette.EMBER)),
        )
        val entries = galleryWallpapers(true, looks, settings, null)
        fun names(filter: String) = filteredWallpapers(entries, filter, emptyList()).map { it.title }
        assertEquals(listOf("Cool", "Warm"), names("Collection/Cosmic"))
        assertEquals(listOf("Cool"), names("Color/Blue"))
        assertEquals(listOf("Warm"), names("Color/Gold"))
        assertEquals(listOf("Cool"), names("Folder/Quiet"))
    }

    @Test fun copyDoesNotTransferPhotoOrPermissions() {
        val source = WallpaperSettings("image-custom", speed = .08f, palette = ScenePalette.EMBER,
            imagePath = "private", weather = true, musicReactive = true, composition = .2f,
            photoDepth = true, studioLayers = 5)
        val target = WallpaperSettings()
        assertEquals(target.copy(speed = .08f, palette = ScenePalette.EMBER, studioLayers = 5), target.pasteTuning(source))
        val photo = WallpaperSettings("image-custom", imagePath = "other").pasteTuning(source)
        assertTrue(photo.photoDepth)
        assertEquals("other", photo.imagePath)
    }

    @Test fun unfinishedEditSurvivesOpeningAnotherSceneAndCanBeDiscarded() {
        val store = SettingsStore(compose.activity)
        store.save(WallpaperSettings(reducedMotion = true))
        compose.setContent { PhosphorApp() }
        fun open(name: String) = compose.onNode(hasText(name) and hasClickAction()).performClick()
        fun back() = compose.onNodeWithContentDescription("Back to wallpapers").performClick()
        open("Long exposure")
        compose.onNodeWithText("Lagoon").performScrollTo().performClick()
        back()
        open("Signal bloom")
        back()
        open("Resume Long exposure draft")
        assertEquals(ScenePalette.LAGOON, store.loadPreview().palette)
        assertEquals(ScenePalette.ORIGINAL, store.load().palette)
        back()
        open("Discard")
        compose.onNode(hasText("Discard") and hasAnyAncestor(isDialog())).performClick()
        compose.onNodeWithText("Resume Long exposure draft").assertDoesNotExist()
    }

    @Test fun fullScreenCompareAndTuningUseTheFilteredSelection() {
        val store = SettingsStore(compose.activity)
        store.save(WallpaperSettings(reducedMotion = true))
        compose.setContent { PhosphorApp() }
        compose.onNodeWithText("Orbit").performClick()
        compose.onNodeWithContentDescription("Browse full screen").performClick()
        compose.onNodeWithText("Compare").performClick()
        compose.onNode(isDialog()).performTouchInput { swipeUp() }
        compose.mainClock.advanceTimeBy(900)
        compose.onNodeWithContentDescription("Long exposure on the left, Threshold on the right").assertExists()
        compose.onNodeWithText("Edit").performClick()
        assertEquals("orbit-threshold", store.loadPreview().presetId)
        compose.onNodeWithText("Expand preview").performClick()
        compose.onNodeWithText("Tune").performClick()
        compose.onNodeWithText("Lagoon").performScrollTo().performClick()
        assertEquals(ScenePalette.LAGOON, store.loadPreview().palette)
    }
}
