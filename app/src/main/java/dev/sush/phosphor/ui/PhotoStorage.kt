package dev.sush.phosphor.ui

import androidx.core.content.edit

import android.content.Context
import android.text.format.Formatter
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import dev.sush.phosphor.R
import dev.sush.phosphor.platform.SavedLooks
import dev.sush.phosphor.platform.SettingsStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@Composable
internal fun PhotoStorage(library: SavedLooks, store: SettingsStore, onChange: () -> Unit, onClose: () -> Unit) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("phosphor_ui", Context.MODE_PRIVATE) }
    val scope = rememberCoroutineScope()
    var latest by remember { mutableStateOf(prefs.getString("image_path", null)) }
    var files by remember { mutableStateOf<Map<String, Long>>(emptyMap()) }
    var busy by remember { mutableStateOf(true) }
    var failed by remember { mutableStateOf(false) }
    fun keep() = library.retainedImagePaths(store.load(), store.loadPreview(), prefs.getString("image_path", null))
    suspend fun reload() {
        files = withContext(Dispatchers.IO) {
            File(context.filesDir, "wallpapers").listFiles().orEmpty()
                .filter { it.isFile && it.name.startsWith("import-") && it.extension == "png" }
                .associate { it.absolutePath to it.length() }
        }
        busy = false
    }
    LaunchedEffect(Unit) { reload() }
    fun clear(paths: Set<String>) {
        busy = true
        scope.launch {
            val unused = paths - keep()
            withContext(Dispatchers.IO) { unused.forEach { deletePrivateImport(context, it) } }
            reload()
            failed = unused.any { it in files }
            onChange()
        }
    }
    val unused = files - keep()
    AlertDialog(onDismissRequest = { if (!busy) onClose() },
        title = { Text(stringResource(R.string.library_storage)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (busy) LinearProgressIndicator()
                Text(stringResource(R.string.library_space, files.size, Formatter.formatFileSize(context, files.values.sum())))
                Text(stringResource(R.string.library_protected))
                TextButton({ clear(unused.keys) }, enabled = !busy && unused.isNotEmpty()) {
                    Text(stringResource(R.string.library_free, Formatter.formatFileSize(context, unused.values.sum())))
                }
                latest?.let { path ->
                    HorizontalDivider()
                    Text(stringResource(R.string.library_last))
                    TextButton({
                        prefs.edit { remove("image_path") }
                        latest = null
                        clear(setOf(path))
                    }, enabled = !busy) { Text(stringResource(R.string.library_forget)) }
                }
                if (failed) Text(stringResource(R.string.library_failure))
            }
        },
        confirmButton = { TextButton(onClose, enabled = !busy) { Text(stringResource(R.string.library_done)) } })
}
