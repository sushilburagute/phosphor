package dev.sush.phosphor.ui

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import dev.sush.phosphor.R
import dev.sush.phosphor.model.WallpaperSettings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal fun validExportSize(width: Int, height: Int) =
    width in 128..8192 && height in 128..8192 && width * height <= 12_000_000 &&
        maxOf(width, height) <= minOf(width, height) * 4

@Composable
internal fun ExportControl(settings: WallpaperSettings) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val display = androidx.compose.ui.platform.LocalView.current.display?.mode
    val short = minOf(display?.physicalWidth ?: 1080, display?.physicalHeight ?: 2400)
    val long = maxOf(display?.physicalWidth ?: 1080, display?.physicalHeight ?: 2400)
    val sizes = listOf("Screen" to (short to long), "Standard" to (1080 to 2400), "4K" to (2160 to 3840))
        .distinctBy { it.second }
    var selected by rememberSaveable { mutableIntStateOf(0) }
    var width by rememberSaveable { mutableStateOf(short.toString()) }
    var height by rememberSaveable { mutableStateOf(long.toString()) }
    var options by rememberSaveable { mutableStateOf(false) }
    var job by remember { mutableStateOf<Job?>(null) }
    var progress by remember { mutableIntStateOf(0) }
    val w = width.toIntOrNull() ?: 0
    val h = height.toIntOrNull() ?: 0
    fun notify(text: String) = Toast.makeText(context, text, Toast.LENGTH_LONG).show()
    fun export(uri: Uri?, movie: Boolean) {
        if (uri == null) return
        progress = 0
        job = scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    if (movie) exportLoop(context, uri, settings) { progress = it }
                    else exportFrame(context, uri, settings, w, h)
                }
                notify(if (movie) "Video saved" else "Still image saved")
            } catch (cancel: CancellationException) { throw cancel }
            catch (_: OutOfMemoryError) { notify("This export is too large. Try a smaller size.") }
            catch (error: Exception) {
                android.util.Log.w("PhosphorExport", "Export failed", error)
                notify(if (movie) "Couldn’t encode video on this device or write to this folder." else "Couldn’t save the image. Try another folder.")
            } finally { job = null }
        }
    }
    val png = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/png")) { export(it, false) }
    val mp4 = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("video/mp4")) { export(it, true) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = { options = true }, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
            Glyph(R.drawable.ic_export, null, Modifier.size(20.dp))
            Text("Save a still image", modifier = Modifier.padding(start = 10.dp))
        }
        if (!settings.reducedMotion && settings.speed > 0f) {
            OutlinedButton(onClick = { mp4.launch("phosphor-${settings.presetId}.mp4") }, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
                Text("Save a 4-second loop")
            }
            Text("Silent MP4 · 576 × 1024 · 24 fps", style = MaterialTheme.typography.bodySmall)
        }
    }
    if (job != null) AlertDialog(
        onDismissRequest = {},
        title = { Text("Exporting wallpaper") },
        text = {
            if (progress == 0) LinearProgressIndicator(Modifier.fillMaxWidth())
            else LinearProgressIndicator(progress = { progress / 100f }, modifier = Modifier.fillMaxWidth())
        },
        confirmButton = { TextButton(onClick = { job?.cancel() }) { Text("Cancel") } },
    )
    if (options) AlertDialog(
        onDismissRequest = { options = false },
        title = { Text("Image size") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                for (index in 0..sizes.size) {
                    val item = sizes.getOrNull(index)
                    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).selectable(selected == index, role = Role.RadioButton) {
                        selected = index
                        item?.second?.let { width = it.first.toString(); height = it.second.toString() }
                    }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        RadioButton(selected == index, onClick = null)
                        Text(if (item == null) "Custom" else "${item.first} · ${item.second.first} × ${item.second.second}")
                    }
                }
                if (selected == sizes.size) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("Width" to width, "Height" to height).forEachIndexed { index, (label, value) ->
                        OutlinedTextField(value, {
                            val digits = it.filter(Char::isDigit).take(4)
                            if (index == 0) width = digits else height = digits
                        }, label = { Text(label) }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f))
                    }
                }
                if (!validExportSize(w, h)) Text("Use 128–8192 pixels per side, up to 12 MP and a 4:1 aspect ratio.", color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = {
            TextButton(onClick = { options = false; png.launch("phosphor-${settings.presetId}.png") }, enabled = validExportSize(w, h)) { Text("Save PNG") }
        },
        dismissButton = { TextButton(onClick = { options = false }) { Text("Cancel") } },
    )
}
