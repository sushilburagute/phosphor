package dev.sush.phosphor.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import dev.sush.phosphor.model.*
import dev.sush.phosphor.platform.*
import dev.sush.phosphor.render.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.*
import java.time.ZonedDateTime
import java.util.zip.*

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class StudioIntegrationTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val settings = WallpaperSettings(seed = 441, touch = true, weather = true,
        studioLayers = 7, seasonal = true, solarLighting = true, chargingGlow = true, gpuEffects = true,
        adaptiveContrast = true, batteryReactive = true, depth = .75f, photoDepth = true,
        lighting = Lighting.DAYLIGHT, playback = Playback.SETTLE, shadeTop = .2f, shadeBottom = .4f, shadeWidgets = .6f)
    private val look = SavedLook("1", "Night rain", settings)

    @Test fun backupRestoresNewIdsWithoutFollowingPaths() {
        val bytes = ByteArrayOutputStream()
        LookArchive.write(bytes, listOf(look), "-1")
        val (items, colors) = LookArchive.read(context, bytes.toByteArray().inputStream())
        assertEquals(settings, items.single().settings)
        assertNotEquals(look.id, items.single().id)
        assertEquals("-1", colors)
        val malformed = ByteArrayOutputStream()
        ZipOutputStream(malformed).use {
            it.putNextEntry(ZipEntry("../photos"))
            it.write(1)
        }
        assertThrows(IllegalArgumentException::class.java) {
            LookArchive.read(context, malformed.toByteArray().inputStream())
        }
    }

    @Test fun photoRoundTripMakesANewPrivateCopy() {
        val source = File.createTempFile("original", ".png", context.cacheDir)
        val bitmap = Bitmap.createBitmap(12, 12, Bitmap.Config.ARGB_8888)
        source.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        val photo = look.copy(settings = settings.copy(presetId = "image-custom", imagePath = source.absolutePath))
        val bytes = ByteArrayOutputStream()
        LookArchive.write(bytes, listOf(photo), "")
        val restored = LookArchive.read(context, bytes.toByteArray().inputStream()).first.single()
        val path = requireNotNull(restored.settings.imagePath)
        assertNotEquals(source.absolutePath, path)
        assertTrue(File(path).exists())
        assertThrows(IllegalArgumentException::class.java) { LookArchive.code(photo) }
        val directory = File(context.filesDir, "wallpapers")
        val before = directory.listFiles()!!.toSet()
        val again = LookArchive.read(context, bytes.toByteArray().inputStream(), listOf(restored))
        assertTrue(again.first.isEmpty())
        assertEquals(before, directory.listFiles()!!.toSet())
    }

    @Test fun aLegacyArchiveRestoresOnlyTheAvailableLooks() {
        val bytes = ByteArrayOutputStream()
        val removed = WallpaperCatalog.retired.map { look.copy(settings = settings.copy(presetId = it)) }
        LookArchive.write(bytes, removed + look, "")
        val restored = LookArchive.read(context, bytes.toByteArray().inputStream()).first
        assertEquals(settings, restored.single().settings)
        assertEquals(23, WallpaperCatalog.presets.count { it.kind != WallpaperKind.IMAGE })
        assertTrue(WallpaperCatalog.presets.none { it.id in WallpaperCatalog.retired })
    }

    @Test fun sharedArchiveIncludesFolderAndKeepsDifferentVariants() {
        val item = look.copy(folder = "Sky")
        val other = item.copy(settings = settings.copy(speed = 0.12f))
        val bytes = ByteArrayOutputStream()
        LookArchive.write(bytes, listOf(item, item, other), "")
        val result = LookArchive.read(context, bytes.toByteArray().inputStream(), listOf(item))
        assertEquals(other, result.first.single().copy(id = other.id))
    }

    @Test fun desktopBasaltQrImportsWhenFinderDetectionFails() {
        val file = File.createTempFile("desktop", ".png", context.cacheDir)
        requireNotNull(javaClass.getResourceAsStream("/studio-basalt.png")).use { input ->
            file.outputStream().use { input.copyTo(it) }
        }
        val result = LookArchive.scan(context, Uri.fromFile(file))
        assertEquals("texture-basalt", result.settings.presetId)
        assertEquals(.35f, result.settings.speed)
        assertEquals(.8f, result.settings.composition)
        assertEquals(0xff54c9d5.toInt(), result.settings.customColors[1])
    }

    @Test fun qrRoundTrip() {
        val file = File.createTempFile("code", ".png", context.cacheDir)
        file.outputStream().use { LookArchive.code(look).compress(Bitmap.CompressFormat.PNG, 100, it) }
        val result = LookArchive.scan(context, Uri.fromFile(file))
        assertEquals(look.name, result.name)
        assertEquals(settings, result.settings)
    }

    @Test fun variationsAreRepeatableAndDistinct() {
        val renderer = WallpaperRenderer()
        fun draw(seed: Int): Bitmap {
            val b = Bitmap.createBitmap(160, 320, Bitmap.Config.ARGB_8888)
            renderer.draw(Canvas(b), 160, 320, 1f, WallpaperCatalog.presets.first(), WallpaperSettings(seed = seed))
            return b
        }
        val a = draw(12)
        assertFalse(a.sameAs(draw(26)))
        assertTrue(a.sameAs(draw(12)))
        renderer.release()
    }

    @Test fun weatherShadingAndRipplesRespectTheirSwitches() {
        val renderer = WallpaperRenderer()
        fun draw(s: WallpaperSettings): Bitmap {
            val b = Bitmap.createBitmap(180, 390, Bitmap.Config.ARGB_8888)
            renderer.draw(Canvas(b), 180, 390, 1f, WallpaperCatalog.presets.first(), s)
            return b
        }
        val original = WallpaperSettings()
        val base = draw(original)
        renderer.effects.weatherCode = 61
        assertTrue(base.sameAs(draw(original)))
        assertFalse(base.sameAs(draw(original.copy(weather = true))))
        assertFalse(base.sameAs(draw(original.copy(shadeTop = 1f))))
        assertFalse(base.sameAs(draw(original.copy(shadeWidgets = 1f))))
        val now = android.os.SystemClock.uptimeMillis()
        renderer.effects.ripple(.5f, .5f, now)
        assertTrue(renderer.effects.moving(now))
        assertFalse(renderer.effects.moving(now + 851))
        assertFalse(base.sameAs(draw(original.copy(touch = true))))
        assertTrue(draw(original.copy(reducedMotion = true)).sameAs(draw(original.copy(touch = true, reducedMotion = true))))
        renderer.release()
    }

    @Test fun motionSettlesAndUnlockRequiresAnUnlock() {
        val clock = PlaybackWindow()
        clock.show(100)
        assertEquals(1f, clock.scale(Playback.SETTLE, 100))
        assertEquals(.5f, clock.scale(Playback.SETTLE, 8100))
        assertEquals(0f, clock.scale(Playback.SETTLE, 12100))
        assertEquals(0f, clock.scale(Playback.UNLOCK, 100))
        clock.unlock(100)
        assertEquals(1f, clock.scale(Playback.UNLOCK, 100))
        assertEquals(0f, clock.scale(Playback.UNLOCK, 5100))
        clock.lock()
        assertEquals(0f, clock.scale(Playback.UNLOCK, 101))
    }

    @Test fun skippedWeekendsAndShuffledIntervalsAreStable() {
        val items = (1..3).map { look.copy(id = it.toString()) }
        val friday = ZonedDateTime.parse("2026-12-11T23:00:00+05:30")
        val schedule = LookRotation(RotationMode.DAILY, items.map { it.id }, friday.toLocalDate().toEpochDay(),
            intervalHours = 6, weekdays = 31, shuffleSeed = 42)
        val slot = schedule.resolve(items, friday)!!
        assertEquals(slot, LookRotation.decode(schedule.encode()).resolve(items, friday.plusDays(1)))
        assertEquals(friday.plusDays(3).withHour(0).toInstant().toEpochMilli(), slot.endsAt)
        assertEquals(3, (0..2).map { schedule.resolve(items, friday.withHour(it * 6))!!.look.id }.distinct().size)
    }
}
