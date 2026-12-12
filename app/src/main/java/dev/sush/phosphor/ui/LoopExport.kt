package dev.sush.phosphor.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.media.Image
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.os.SystemClock
import dev.sush.phosphor.model.WallpaperCatalog
import dev.sush.phosphor.model.WallpaperSettings
import dev.sush.phosphor.render.WallpaperRenderer
import java.io.File
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlin.math.PI
import kotlin.math.cos

private const val WIDTH = 576
private const val HEIGHT = 1024
private const val FPS = 24
private const val FRAMES = FPS * 4

/** A periodic camera clock avoids a discontinuity in scenes with non-periodic motion. */
internal fun loopTime(frame: Int): Float = (12.0 - 2.0 * cos(frame * 2.0 * PI / FRAMES)).toFloat()

internal suspend fun exportLoop(context: Context, uri: Uri, settings: WallpaperSettings, progress: (Int) -> Unit) {
    // Keep the completed movie out of cache. Android may evict a cached file
    // while the encoder still holds its descriptor on low-storage devices.
    val temp = File.createTempFile("loop-", ".mp4", context.noBackupFilesDir)
    try {
        val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        try {
            val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, WIDTH, HEIGHT).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
                setInteger(MediaFormat.KEY_FRAME_RATE, FPS)
                setInteger(MediaFormat.KEY_BIT_RATE, 3_500_000)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 2)
            }
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            codec.start()
            val muxer = MediaMuxer(temp.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            try {
                encodeFrames(codec, muxer, settings, progress, if (settings.weather) dev.sush.phosphor.platform.Weather.cached(context) else null)
                muxer.stop()
            } finally { muxer.release() }
        } finally { codec.release() }
        currentCoroutineContext().ensureActive()
        val length = temp.length()
        check(length > 0)
        temp.inputStream().use { input ->
            checkNotNull(context.contentResolver.openOutputStream(uri, "w")).use { output ->
                check(input.copyTo(output) == length)
                output.flush()
            }
        }
    } finally { temp.delete() }
}

private suspend fun encodeFrames(codec: MediaCodec, muxer: MediaMuxer, settings: WallpaperSettings, progress: (Int) -> Unit, weatherCode: Int?) {
    val info = MediaCodec.BufferInfo()
    val preset = WallpaperCatalog.find(settings.presetId)
    val pixels = IntArray(WIDTH * HEIGHT)
    val renderer = WallpaperRenderer().apply { effects.weatherCode = weatherCode }
    val bitmap = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    var frame = 0
    var track = -1
    var lastActivity = SystemClock.elapsedRealtime()
    try {
        while (true) {
            currentCoroutineContext().ensureActive()
            check(SystemClock.elapsedRealtime() - lastActivity < 15_000) { "Video encoder stalled" }
            val input = if (frame <= FRAMES) codec.dequeueInputBuffer(10_000L) else -1
            if (input >= 0) {
                val time = 1_000_000L * frame / FPS
                if (frame == FRAMES) {
                    codec.queueInputBuffer(input, 0, 0, time, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                } else {
                    renderer.draw(canvas, WIDTH, HEIGHT, loopTime(frame), preset, settings)
                    bitmap.getPixels(pixels, 0, WIDTH, 0, 0, WIDTH, HEIGHT)
                    fillYuv(checkNotNull(codec.getInputImage(input)), pixels)
                    codec.queueInputBuffer(input, 0, WIDTH * HEIGHT * 3 / 2, time, 0)
                    progress((frame + 1) * 100 / FRAMES)
                }
                frame++
                lastActivity = SystemClock.elapsedRealtime()
            }
            val index = codec.dequeueOutputBuffer(info, if (input < 0) 10_000L else 0L)
            if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                track = muxer.addTrack(codec.outputFormat)
                muxer.start()
            } else if (index >= 0) {
                try {
                    if (info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                        muxer.writeSampleData(track, checkNotNull(codec.getOutputBuffer(index)), info)
                    }
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                } finally { codec.releaseOutputBuffer(index, false) }
                lastActivity = SystemClock.elapsedRealtime()
            }
        }
    } finally { renderer.release(); bitmap.recycle() }
}

// Input planes may have padding and interleaved chroma. Write limited-range BT.601.
private fun fillYuv(image: Image, pixels: IntArray) {
    val (yPlane, uPlane, vPlane) = image.planes
    val yBytes = yPlane.buffer
    val uBytes = uPlane.buffer
    val vBytes = vPlane.buffer
    val yStride = yPlane.pixelStride
    val uStride = uPlane.pixelStride
    val vStride = vPlane.pixelStride
    // Most encoders expose planar or semi-planar data. Batch contiguous writes
    // to avoid crossing a direct ByteBuffer boundary for every pixel.
    val luma = ByteArray(WIDTH)
    val cb = ByteArray(WIDTH / 2)
    val cr = ByteArray(WIDTH / 2)
    for (row in 0 until HEIGHT) {
        var y = row * yPlane.rowStride
        var u = row / 2 * uPlane.rowStride
        var v = row / 2 * vPlane.rowStride
        for (col in 0 until WIDTH) {
            val pixel = pixels[row * WIDTH + col]
            val red = pixel ushr 16 and 255
            val green = pixel ushr 8 and 255
            val blue = pixel and 255
            val light = (((66 * red + 129 * green + 25 * blue + 128) shr 8) + 16).toByte()
            if (yStride == 1) luma[col] = light else yBytes.put(y, light)
            y += yStride
            if ((row or col) and 1 == 0) {
                val blueDelta = (((-38 * red - 74 * green + 112 * blue + 128) shr 8) + 128).toByte()
                val redDelta = (((112 * red - 94 * green - 18 * blue + 128) shr 8) + 128).toByte()
                if (uStride == 1) cb[col / 2] = blueDelta else uBytes.put(u, blueDelta)
                if (vStride == 1) cr[col / 2] = redDelta else vBytes.put(v, redDelta)
                u += uStride
                v += vStride
            }
        }
        if (yStride == 1) {
            yBytes.position(row * yPlane.rowStride)
            yBytes.put(luma)
        }
        if (row % 2 == 0 && uStride == 1) {
            uBytes.position(row / 2 * uPlane.rowStride)
            uBytes.put(cb)
        }
        if (row % 2 == 0 && vStride == 1) {
            vBytes.position(row / 2 * vPlane.rowStride)
            vBytes.put(cr)
        }
    }
}
