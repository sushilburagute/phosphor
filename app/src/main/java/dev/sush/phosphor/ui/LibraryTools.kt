package dev.sush.phosphor.ui

import android.content.Context
import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.*
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import dev.sush.phosphor.R
import dev.sush.phosphor.platform.SavedLook
import kotlinx.coroutines.*

@Composable
internal fun LibraryTools(looks: List<SavedLook>, onRestore: (List<SavedLook>, String) -> Unit) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("phosphor_ui", Context.MODE_PRIVATE) }
    val scope = rememberCoroutineScope()
    var open by rememberSaveable { mutableStateOf(false) }
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    var lock by remember { mutableStateOf(prefs.getString("lock_look", null)) }
    var backup by rememberSaveable { mutableStateOf(false) }
    var code by remember { mutableStateOf<Bitmap?>(null) }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    val look = looks.find { it.id == selected } ?: looks.firstOrNull()
    fun perform(block: suspend () -> String) {
        busy = true
        scope.launch {
            try { status = block() }
            catch (e: CancellationException) { throw e }
            catch (_: OutOfMemoryError) { status = "This file is too large for this phone." }
            catch (_: Exception) { status = "Could not read or save this file. Check its format and available space." }
            finally { busy = false }
        }
    }
    val save = rememberLauncherForActivityResult(CreateDocument("application/octet-stream")) { uri ->
        if (uri != null) perform {
            val items = if (backup) looks else listOf(requireNotNull(look))
            withContext(Dispatchers.IO) {
                requireNotNull(context.contentResolver.openOutputStream(uri)).use {
                    LookArchive.write(it, items, if (backup) prefs.getString("palette_library", "").orEmpty() else "")
                }
            }
            "Saved " + items.size + if (items.size == 1) " look." else " looks."
        }
    }
    val restore = rememberLauncherForActivityResult(OpenDocument()) { uri ->
        if (uri != null) perform {
            val (items, palettes) = withContext(Dispatchers.IO) {
                requireNotNull(context.contentResolver.openInputStream(uri)).use { LookArchive.read(context, it) }
            }
            onRestore(items, palettes)
            "Added " + items.size + if (items.size == 1) " look." else " looks."
        }
    }
    val scan = rememberLauncherForActivityResult(OpenDocument()) { uri ->
        if (uri != null) perform {
            val item = withContext(Dispatchers.Default) { LookArchive.scan(context, uri) }
            onRestore(listOf(item), "")
            "Added " + item.name
        }
    }
    IconButton(onClick = { open = true }) { Glyph(R.drawable.ic_export, "Manage saved looks") }
    if (!open) return
    AlertDialog(onDismissRequest = { if (!busy) { open = false; code = null } },
        title = { Text("Manage saved looks") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (status.isNotEmpty()) Text(status)
                if (look != null) {
                    var menu by remember { mutableStateOf(false) }
                    Box {
                        OutlinedButton({ menu = true }, enabled = !busy) { Text("Look - " + look.name) }
                        DropdownMenu(menu, { menu = false }) {
                            looks.forEach { item ->
                                DropdownMenuItem({ Text(item.name) }, {
                                    selected = item.id
                                    menu = false
                                    code = null
                                    status = ""
                                })
                            }
                        }
                    }
                    ToggleRow("Use on lock screen", "Requires Phosphor on both screens. Only one look can be pinned.",
                        lock == look.id, {
                            lock = if (it) look.id else null
                            prefs.edit().putString("lock_look", lock).apply()
                        })
                    if (look.settings.imagePath == null) {
                        TextButton({
                            if (code != null) code = null else perform {
                                code = withContext(Dispatchers.Default) { LookArchive.code(look) }
                                "Take a screenshot to share this code."
                            }
                        }, enabled = !busy) { Text(if (code == null) "Show QR code" else "Hide code") }
                        code?.let { Image(it.asImageBitmap(), "QR code for " + look.name, Modifier.fillMaxWidth().aspectRatio(1f)) }
                    }
                    if (looks.any { it.settings.imagePath != null }) Text("Exports include the original private copy of each selected photo.")
                    TextButton({ backup = false; save.launch("look.phosphor") }, enabled = !busy) { Text("Export selected look") }
                    TextButton({ backup = true; save.launch("collection.phosphor") }, enabled = !busy) { Text("Back up all looks and palettes") }
                }
                HorizontalDivider()
                Text("Imports add copies and keep your existing looks.")
                TextButton({ restore.launch(arrayOf("*/*")) }, enabled = !busy) { Text("Import .phosphor file") }
                TextButton({ scan.launch(arrayOf("image/*")) }, enabled = !busy) { Text("Read QR from image") }
            }
        },
        confirmButton = { TextButton({ open = false; code = null }, enabled = !busy) { Text("Done") } })
}
