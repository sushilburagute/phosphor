package dev.sush.phosphor.ui

import androidx.core.content.edit

import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import dev.sush.phosphor.model.ScenePalette
import dev.sush.phosphor.model.WallpaperPreset
import dev.sush.phosphor.model.WallpaperSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.pow

// Use ordinary custom slots so these looks remain editable and portable across versions.
internal val sceneColors = mapOf(
    "orbit-starfall" to listOf(
        "Perseids" to listOf(0xFF020816.toInt(), 0xFF4ADCC9.toInt(), 0xFFAC94FF.toInt()),
        "Blue hour" to listOf(0xFF08051B.toInt(), 0xFF977BFF.toInt(), 0xFFFF947C.toInt()),
    ),
    "orbit-exposure" to listOf(
        "Polar lake" to listOf(0xFF01090D.toInt(), 0xFF59BFDF.toInt(), 0xFF8BFFB1.toInt()),
        "Copper trails" to listOf(0xFF0B0407.toInt(), 0xFFF29965.toInt(), 0xFFFF4865.toInt()),
    ),
    "orbit-threshold" to listOf(
        "Ultraviolet" to listOf(0xFF030213.toInt(), 0xFF7659FF.toInt(), 0xFF4FE5FF.toInt()),
        "Laser rose" to listOf(0xFF0A0108.toInt(), 0xFFFF4983.toInt(), 0xFFFFB263.toInt()),
    ),
    "aurora-solstice" to listOf(
        "Winter sun" to listOf(0xFF041020.toInt(), 0xFF629ED3.toInt(), 0xFFFFC994.toInt()),
        "Apricot haze" to listOf(0xFF150820.toInt(), 0xFFC269A4.toInt(), 0xFFFFAF65.toInt()),
    ),
    "texture-basalt" to listOf(
        "Obsidian" to listOf(0xFF010104.toInt(), 0xFF65718B.toInt(), 0xFFB2C4DD.toInt()),
        "Malachite" to listOf(0xFF010907.toInt(), 0xFF33D5A8.toInt(), 0xFFDFB571.toInt()),
        "Volcanic glass" to listOf(0xFF06020D.toInt(), 0xFF7953BF.toInt(), 0xFFFF5429.toInt()),
    ),
)

internal fun harmonize(accent: Int, offset: Float): List<Int> {
    val hsv = FloatArray(3)
    Color.colorToHSV(accent, hsv)
    fun tone(degrees: Float, saturation: Float, value: Float) =
        Color.HSVToColor(floatArrayOf((hsv[0] + degrees + 360f) % 360f, saturation, value))
    return listOf(tone(-15f, .70f, .075f), accent, tone(offset, hsv[1].coerceIn(.42f, .85f), .96f))
}

// Ignore transparent pixels. Weight a second accent by both its distance from the first
// and its frequency, so a single compression artifact cannot dominate a large flat field.
internal fun photoColors(pixels: IntArray): List<Int> {
    val buckets = IntArray(4096)
    for (pixel in pixels) {
        if (Color.alpha(pixel) < 128) continue
        buckets[(Color.red(pixel) shr 4 shl 8) or (Color.green(pixel) shr 4 shl 4) or (Color.blue(pixel) shr 4)]++
    }
    val colors = buckets.indices.filter { buckets[it] > 0 }.associate {
        Color.rgb((it shr 8) * 17, (it shr 4 and 15) * 17, (it and 15) * 17) to buckets[it]
    }
    require(colors.isNotEmpty())
    fun score(color: Int): Float {
        val hsv = FloatArray(3)
        Color.colorToHSV(color, hsv)
        return colors.getValue(color).toFloat().pow(.5f) * (.1f + hsv[1]) * (.05f + hsv[2])
    }
    fun distance(a: Int, b: Int): Int {
        val r = Color.red(a) - Color.red(b)
        val g = Color.green(a) - Color.green(b)
        val bDelta = Color.blue(a) - Color.blue(b)
        return r * r + g * g + bDelta * bDelta
    }
    val accent = colors.keys.maxBy { score(it) }
    val second = colors.keys.maxBy { score(it) * distance(accent, it) }
    val generated = harmonize(accent, 55f)
    return if (distance(accent, second) < 4096) generated else listOf(generated.first(), accent, second)
}

private fun samplePhoto(context: Context, uri: Uri): List<Int> {
    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
    require(options.outWidth > 0 && options.outHeight > 0)
    while (maxOf(options.outWidth, options.outHeight) / options.inSampleSize.coerceAtLeast(1) > 128) {
        options.inSampleSize = options.inSampleSize.coerceAtLeast(1) * 2
    }
    options.inJustDecodeBounds = false
    val bitmap = requireNotNull(context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) })
    try {
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        return photoColors(pixels)
    } finally { bitmap.recycle() }
}

internal fun decodePaletteLibrary(raw: String): List<List<Int>> = raw.split(';').mapNotNull { row ->
    val values = row.split(',').map { it.toIntOrNull() }
    if (values.size in 1..3 && values.all { it != null && it ushr 24 == 255 }) values.filterNotNull() else null
}.distinct()

@Composable
internal fun ColorLibrary(preset: WallpaperPreset, settings: WallpaperSettings, onChange: (WallpaperSettings) -> Unit) {
    val context = LocalContext.current
    val prefs = remember(context) { context.getSharedPreferences("phosphor_ui", Context.MODE_PRIVATE) }
    val scope = rememberCoroutineScope()
    val selected = settings.selectedColors(preset)
    val slots = settings.paletteSlots(preset)
    var saved by remember { mutableStateOf(decodePaletteLibrary(prefs.getString("palette_library", "").orEmpty())) }
    var open by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    var sampling by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf(false) }
    val useColors by rememberUpdatedState<(List<Int>) -> Unit> { colors ->
        val custom = slots.toMutableList()
        colors.forEachIndexed { i, color -> custom[if (colors.size == 1) 1 else i] = color }
        onChange(settings.copy(palette = ScenePalette.CUSTOM, customColors = custom, customColorCount = colors.size))
        open = false
    }
    fun save(rows: List<List<Int>>) {
        saved = rows
        prefs.edit { putString("palette_library", rows.joinToString(";") { it.joinToString(",") }) }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            sampling = true
            error = false
            try {
                useColors(withContext(Dispatchers.IO) { samplePhoto(context, uri) })
            } catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
            catch (_: Exception) { error = true }
            catch (_: OutOfMemoryError) { error = true }
            finally { sampling = false }
        }
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        TextButton(onClick = { open = true }) { Text("Palette library") }
        TextButton(onClick = { picker.launch(arrayOf("image/*")) }, enabled = !sampling) {
            Text(if (sampling) "Sampling…" else "From photo")
        }
    }
    if (error) Text("Choose a different photo to sample its colors.", color = MaterialTheme.colorScheme.error)
    if (open) AlertDialog(
        onDismissRequest = { open = false },
        title = { Text("Palette library") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                sceneColors[preset.id]?.let { options ->
                    Text("For " + preset.name, style = MaterialTheme.typography.titleMedium)
                    for ((name, colors) in options) {
                        TextButton(onClick = { useColors(colors) }) {
                            Swatches(colors, 24.dp)
                            Text(name, Modifier.padding(start = 12.dp))
                        }
                    }
                }
                Text("Harmonies from your first accent", style = MaterialTheme.typography.titleMedium)
                for ((name, angle) in listOf("Analogous" to 35f, "Triadic" to 120f, "Complementary" to 180f)) {
                    val colors = harmonize(slots[1], angle)
                    TextButton(onClick = { useColors(colors) }) {
                        Swatches(colors, 24.dp)
                        Text(name, Modifier.padding(start = 12.dp))
                    }
                }
                Text("Saved palettes", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 12.dp))
                if (saved.isEmpty()) Text("Save colors here to reuse them on other wallpapers.", style = MaterialTheme.typography.bodyMedium)
                saved.forEachIndexed { index, colors ->
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = { useColors(colors) }, modifier = Modifier.weight(1f)) {
                            Swatches(colors, 24.dp)
                            Text("Use ${index + 1}", Modifier.padding(start = 8.dp))
                        }
                        TextButton(onClick = { save(saved - listOf(colors)) }) { Text("Remove") }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { save(listOf(selected) + saved) }, enabled = selected !in saved) {
                Text(if (selected in saved) "Palette saved" else "Save current palette")
            }
        },
        dismissButton = { TextButton(onClick = { open = false }) { Text("Close") } },
    )
}
