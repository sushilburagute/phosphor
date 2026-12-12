package dev.sush.phosphor.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import com.google.zxing.*
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import com.google.zxing.qrcode.QRCodeWriter
import dev.sush.phosphor.model.WallpaperCatalog
import dev.sush.phosphor.platform.SavedLook
import dev.sush.phosphor.platform.SettingsStore
import org.json.JSONArray
import org.json.JSONObject
import java.io.*
import java.util.UUID
import java.util.zip.*

internal object LookArchive {
    private const val FORMAT = "phosphor/1"
    private const val LIMIT = 512
    private const val MAX_JSON = 2 * 1024 * 1024

    private fun record(look: SavedLook) = JSONObject()
        .put("name", look.name.take(100))
        .put("settings", SettingsStore.encode(look.settings.copy(imagePath = null)))

    private fun parse(item: JSONObject, path: String?): SavedLook {
        val json = item.getJSONObject("settings")
        val id = json.getString("presetId")
        require(WallpaperCatalog.presets.any { it.id == id })
        require((id == "image-custom") == (path != null))
        val settings = SettingsStore.decode(json).copy(imagePath = path)
        return SavedLook(UUID.randomUUID().toString(), item.getString("name").take(100), settings)
    }

    fun write(output: OutputStream, looks: List<SavedLook>, palettes: String) {
        require(looks.size in 1..LIMIT)
        val items = JSONArray()
        val paths = looks.mapNotNull { it.settings.imagePath }.distinct()
        // Apply the same limits on both sides so every export can be restored.
        require(paths.all { File(it).length() in 1L..32L * 1024 * 1024 })
        require(paths.sumOf { File(it).length() } <= 256L * 1024 * 1024)
        for (look in looks) {
            val item = record(look)
            look.settings.imagePath?.let { item.put("photo", paths.indexOf(it)) }
            items.put(item)
        }
        val manifest = JSONObject().put("format", FORMAT).put("looks", items).put("palettes", palettes)
            .toString().toByteArray()
        require(manifest.size <= MAX_JSON)
        ZipOutputStream(BufferedOutputStream(output)).use { zip ->
            zip.setLevel(Deflater.BEST_SPEED)
            zip.putNextEntry(ZipEntry("looks.json"))
            zip.write(manifest)
            paths.forEachIndexed { i, path ->
                zip.putNextEntry(ZipEntry("$i.png"))
                File(path).inputStream().use { it.copyTo(zip) }
            }
        }
    }

    // Never use file names or absolute image paths from the archive as destinations.
    fun read(context: Context, input: InputStream): Pair<List<SavedLook>, String> {
        val photos = mutableListOf<String>()
        var complete = false
        try {
            ZipInputStream(BufferedInputStream(input)).use { zip ->
                require(zip.nextEntry?.name == "looks.json")
                val bytes = ByteArrayOutputStream()
                zip.copyBounded(bytes, MAX_JSON)
                val root = JSONObject(bytes.toString("UTF-8"))
                require(root.getString("format") == FORMAT)
                val items = root.getJSONArray("looks")
                require(items.length() in 1..LIMIT)
                val entries = List(items.length()) { items.getJSONObject(it) }
                val indices = entries.filter { it.has("photo") }.map { it.getInt("photo") }.distinct().sorted()
                require(indices == indices.indices.toList())
                var budget = 256 * 1024 * 1024
                for (i in indices) {
                    require(zip.nextEntry?.name == "$i.png")
                    val tmp = File.createTempFile("restore", ".png", context.cacheDir)
                    try {
                        tmp.outputStream().use { zip.copyBounded(it, minOf(budget, 32 * 1024 * 1024)) }
                        budget -= tmp.length().toInt()
                        photos += importImage(context, Uri.fromFile(tmp))
                    } finally { tmp.delete() }
                }
                val looks = entries.filterNot {
                    it.getJSONObject("settings").getString("presetId") in WallpaperCatalog.retired && !it.has("photo")
                }.map { parse(it, photos.getOrNull(it.optInt("photo", -1))) }
                require(looks.isNotEmpty())
                val palettes = decodePaletteLibrary(root.optString("palettes")).take(256)
                    .joinToString(";") { it.joinToString(",") }
                complete = true
                return looks to palettes
            }
        } finally {
            if (!complete) photos.forEach { deletePrivateImport(context, it) }
        }
    }

    private fun InputStream.copyBounded(output: OutputStream, max: Int) {
        val buffer = ByteArray(8192)
        var remaining = max
        while (true) {
            val count = read(buffer)
            if (count < 0) break
            remaining -= count
            require(remaining >= 0)
            output.write(buffer, 0, count)
        }
    }

    fun code(look: SavedLook): Bitmap {
        require(look.settings.imagePath == null)
        val text = record(look).put("format", FORMAT).toString()
        val matrix = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 900, 900,
            mapOf(EncodeHintType.CHARACTER_SET to "UTF-8"))
        val pixels = IntArray(900 * 900) { if (matrix[it % 900, it / 900]) android.graphics.Color.BLACK else -1 }
        return Bitmap.createBitmap(pixels, 900, 900, Bitmap.Config.ARGB_8888)
    }

    fun scan(context: Context, uri: Uri): SavedLook {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
        require(options.outWidth > 0 && options.outHeight > 0)
        options.inSampleSize = 1
        while (maxOf(options.outWidth, options.outHeight) / options.inSampleSize > 2048) options.inSampleSize *= 2
        options.inJustDecodeBounds = false
        val bitmap = requireNotNull(context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) })
        try {
            val pixels = IntArray(bitmap.width * bitmap.height)
            bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
            val source = RGBLuminanceSource(bitmap.width, bitmap.height, pixels)
            val item = JSONObject(QRCodeReader().decode(BinaryBitmap(HybridBinarizer(source))).text)
            require(item.getString("format") == FORMAT)
            return parse(item, null)
        } finally { bitmap.recycle() }
    }
}
