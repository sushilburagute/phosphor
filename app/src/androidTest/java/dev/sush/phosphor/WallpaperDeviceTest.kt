package dev.sush.phosphor

import android.content.Intent
import android.os.SystemClock
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import dev.sush.phosphor.platform.SettingsStore
import dev.sush.phosphor.platform.WallpaperActions
import dev.sush.phosphor.platform.SavedLook
import dev.sush.phosphor.ui.LookArchive
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.lang.ref.WeakReference
import java.util.regex.Pattern

@RunWith(AndroidJUnit4::class)
class WallpaperDeviceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val device = UiDevice.getInstance(instrumentation)

    @Test fun shareIsReadableThroughRestrictedProvider() {
        val item = SavedLook("id", "Shared", SettingsStore(context).load().copy(presetId = "orbit-exposure", imagePath = null))
        val share = LookArchive.share(context, listOf(item))
        val uri = requireNotNull(share.clipData?.getItemAt(0)?.uri)
        assertEquals("content", uri.scheme)
        assertEquals(context.packageName + ".looks", uri.authority)
        assertEquals(Intent.FLAG_GRANT_READ_URI_PERMISSION, share.flags)
        val restored = context.contentResolver.openInputStream(uri)!!.use { LookArchive.read(context, it) }
        assertEquals(item, restored.first.single().copy(id = item.id))
    }

    @Test fun gallerySurvivesRecreation() {
        val previous = mutableListOf<WeakReference<MainActivity>>()
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            repeat(3) {
                scenario.onActivity { previous.add(WeakReference(it)) }
                scenario.recreate()
            }
            assertTrue(device.wait(Until.hasObject(By.pkg(context.packageName)), 10_000))
            device.waitForIdle(1500)
            val dir = File(context.getExternalFilesDir(null), "screens").apply { mkdirs() }
            assertTrue(device.takeScreenshot(File(dir, "gallery.png")))
        }
        instrumentation.waitForIdleSync()
        // Allow the framework to retain the most recently destroyed window briefly.
        repeat(10) {
            System.gc()
            SystemClock.sleep(300)
            if (previous.all { it.get() == null }) return
        }
        assertTrue("Repeated recreation retained multiple activities", previous.count { it.get() != null } < 2)
    }

    // Only opt in on a disposable English-language emulator. The second pass replaces its wallpaper.
    @Test fun cancelThenApply() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("disposable") == "true")
        val store = SettingsStore(context)
        val original = store.load()
        store.savePreview(original.copy(seed = 584))
        fun preview() {
            context.startActivity(WallpaperActions.previewIntent(context).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            assertNotNull(device.wait(Until.findObject(By.text(Pattern.compile("(?i)set( live)? wallpaper|apply"))), 30000))
        }
        preview()
        device.pressBack()
        device.waitForIdle()
        assertEquals(original, store.load())
        preview()
        device.findObject(By.text(Pattern.compile("(?i)set( live)? wallpaper|apply"))).click()
        device.wait(Until.findObject(By.text(Pattern.compile("(?i)home screen( and lock screen)?"))), 4000)?.click()
        device.wait(Until.findObject(By.text(Pattern.compile("(?i)set wallpaper|apply"))), 2000)?.click()
        val deadline = SystemClock.uptimeMillis() + 10000
        while (!WallpaperActions.isActive(context) && SystemClock.uptimeMillis() < deadline) SystemClock.sleep(200)
        assertTrue(WallpaperActions.isActive(context))
    }
}
