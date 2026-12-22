package dev.sush.phosphor.render

import android.graphics.*
import dev.sush.phosphor.model.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.*
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SceneReelTest {
    @Test fun sceneReel() {
        org.junit.Assume.assumeTrue(System.getenv("PHOSPHOR_REEL") == "1")
        val scenes = listOf("orbit-event-horizon","orbit-skyline","orbit-ringfall","orbit-starfall","texture-basalt")
        val engines = scenes.map { WallpaperRenderer().apply { forcedDetail = .85f } }
        val settings = scenes.map { WallpaperSettings(presetId = it) }
        val dir = File("build/reports/reel").apply { mkdirs() }
        val bitmap = Bitmap.createBitmap(759, 360, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.scale(.75f, .75f)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 17f; color = Color.WHITE; textAlign = Paint.Align.CENTER }
        for (frame in 0 until 40) {
            canvas.drawColor(0xff060914.toInt())
            scenes.forEachIndexed { i, id ->
                val preset = WallpaperCatalog.find(id)
                val save = canvas.save()
                canvas.translate(12f + i*200f, 12f)
                canvas.clipRect(0,0,188,408)
                engines[i].draw(canvas,188,408,frame / 10f,preset,settings[i])
                canvas.restoreToCount(save)
                canvas.drawText(preset.name,106f+i*200f,455f,paint)
            }
            File(dir,"$frame.webp").outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.WEBP_LOSSY, 69, it)) }
        }
        engines.forEach { it.release() }
    }
}
