package dev.sush.phosphor.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.sush.phosphor.R
import dev.sush.phosphor.model.WallpaperCatalog
import dev.sush.phosphor.platform.SavedLook
import dev.sush.phosphor.platform.SavedLooks
import dev.sush.phosphor.platform.SettingsStore
import java.util.UUID

@Composable
internal fun OrganizeLooks(
    looks: List<SavedLook>,
    library: SavedLooks,
    store: SettingsStore,
    onChange: () -> Unit,
    onShare: (List<SavedLook>) -> Unit,
    onClose: () -> Unit,
) {
    var trash by rememberSaveable { mutableStateOf(false) }
    var deleted by remember { mutableStateOf(library.deleted()) }
    var selection by rememberSaveable { mutableStateOf<List<String>>(emptyList()) }
    var editing by rememberSaveable { mutableStateOf<String?>(null) }
    var value by rememberSaveable { mutableStateOf("") }
    val visible = if (trash) deleted else looks
    val selected = visible.filter { it.id in selection }
    val single = selected.singleOrNull()
    val copyLabel = stringResource(R.string.library_copy)
    fun refresh() {
        deleted = library.deleted()
        editing = null
        selection = emptyList()
        onChange()
    }
    fun update(transform: (SavedLook) -> SavedLook) {
        library.replace(library.load(store.load()).map { if (it.id in selection) transform(it) else it })
        refresh()
    }
    fun move(by: Int) {
        val other = visible[visible.indexOf(single) + by]
        val all = library.load(store.load()).toMutableList()
        val from = all.indexOfFirst { it.id == single?.id }
        val to = all.indexOfFirst { it.id == other.id }
        if (from >= 0 && to >= 0) {
            java.util.Collections.swap(all, from, to)
            library.replace(all)
            onChange()
        }
    }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.padding(12.dp).widthIn(max = 520.dp).fillMaxWidth().fillMaxHeight(.94f),
            shape = MaterialTheme.shapes.extraLarge) {
            Column(Modifier.padding(horizontal = 20.dp, vertical = 12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(if (trash) R.string.library_deleted else R.string.library_saved),
                        Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                    TextButton(onClose) { Text(stringResource(R.string.library_done)) }
                }
                Row {
                    TextButton({ trash = !trash; selection = emptyList() }, Modifier.weight(1f)) {
                        Text(stringResource(if (trash) R.string.library_saved else R.string.library_deleted))
                    }
                    TextButton({ selection = if (selected.size == visible.size) emptyList() else visible.map { it.id } },
                        enabled = visible.isNotEmpty()) {
                        Text(stringResource(if (selected.size == visible.size) R.string.library_clear else R.string.library_all))
                    }
                }
                if (trash) Text(stringResource(R.string.library_recovery), style = MaterialTheme.typography.bodySmall)
                if (visible.isEmpty()) Text(stringResource(R.string.library_empty))
                LazyColumn(Modifier.weight(1f)) {
                    items(visible, key = { it.id }) { item ->
                        val checked = item.id in selection
                        Row(Modifier.fillMaxWidth().toggleable(checked, role = Role.Checkbox) {
                            selection = if (checked) selection - item.id else selection + item.id
                        }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            GalleryThumbnail(WallpaperCatalog.find(item.settings.presetId), item.settings,
                                Modifier.size(36.dp, 62.dp).clip(MaterialTheme.shapes.small))
                            Column(Modifier.weight(1f)) {
                                Text(item.name, style = MaterialTheme.typography.titleMedium)
                                Text(item.folder.ifEmpty { stringResource(R.string.library_unfiled) },
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Checkbox(checked, onCheckedChange = null)
                        }
                    }
                }
                HorizontalDivider()
                if (selected.isEmpty()) Text(stringResource(R.string.library_hint), Modifier.padding(vertical = 16.dp))
                else {
                    if (single != null && !trash) Row {
                        TextButton({ move(-1) }, enabled = visible.first() != single) { Text(stringResource(R.string.library_up)) }
                        TextButton({ move(1) }, enabled = visible.last() != single) { Text(stringResource(R.string.library_down)) }
                        TextButton({ editing = "name"; value = single.name }) { Text(stringResource(R.string.library_rename)) }
                    }
                    LazyRow {
                        if (trash) item {
                            TextButton({ library.recover(selection.toSet(), store.load()); refresh() }) {
                                Text(stringResource(R.string.library_restore))
                            }
                        } else {
                            item { TextButton({ editing = "folder"; value = single?.folder.orEmpty() }) { Text(stringResource(R.string.library_folder)) } }
                            item { TextButton({ onShare(selected) }) { Text(stringResource(R.string.library_share)) } }
                            item { TextButton({
                                val copies = selected.map { it.copy(id = UUID.randomUUID().toString(), name = it.name.take(90) + " " + copyLabel) }
                                library.replace(copies + library.load(store.load()))
                                refresh()
                            }) { Text(stringResource(R.string.library_duplicate)) } }
                        }
                        item { TextButton({ editing = "delete" }) {
                            Text(stringResource(R.string.library_delete), color = MaterialTheme.colorScheme.error)
                        } }
                    }
                }
            }
        }
    }
    val action = editing ?: return
    val deleting = action == "delete"
    val folder = action == "folder"
    AlertDialog(onDismissRequest = { editing = null },
        title = { Text(stringResource(when {
            deleting && trash -> R.string.library_permanent
            deleting -> R.string.library_delete
            folder -> R.string.library_folder
            else -> R.string.library_rename
        })) },
        text = {
            if (deleting) Text(stringResource(if (trash) R.string.library_purge else R.string.library_recovery))
            else Column {
                OutlinedTextField(value, { value = it.take(if (folder) 60 else 100) }, singleLine = true,
                    label = { Text(stringResource(if (folder) R.string.library_folder_name else R.string.library_name)) })
                if (folder) LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items((listOf("") + looks.map { it.folder }).distinct()) { name ->
                        FilterChip(value == name, { value = name }, { Text(name.ifEmpty { stringResource(R.string.library_unfiled) }) })
                    }
                }
            }
        },
        confirmButton = {
            TextButton({
                when {
                    deleting -> {
                        if (trash) library.purge(selection.toSet()) else library.remove(selection.toSet(), store.load())
                        refresh()
                    }
                    folder -> update { it.copy(folder = value.trim()) }
                    else -> update { it.copy(name = value.trim()) }
                }
            }, enabled = deleting || folder || value.isNotBlank()) {
                Text(stringResource(if (deleting) R.string.library_delete else R.string.library_save))
            }
        },
        dismissButton = { TextButton({ editing = null }) { Text(stringResource(R.string.library_cancel)) } })
}
