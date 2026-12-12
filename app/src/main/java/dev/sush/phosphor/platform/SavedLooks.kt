package dev.sush.phosphor.platform

import androidx.core.content.edit

import android.content.SharedPreferences
import dev.sush.phosphor.model.ScenePalette
import dev.sush.phosphor.model.WallpaperCatalog
import dev.sush.phosphor.model.WallpaperKind
import dev.sush.phosphor.model.WallpaperPreset
import dev.sush.phosphor.model.WallpaperSettings
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.util.UUID

internal data class SavedLook(val id: String, val name: String, val settings: WallpaperSettings, val folder: String = "")

internal fun WallpaperSettings.forPreset(preset: WallpaperPreset, importedPath: String?): WallpaperSettings {
    val path = importedPath.takeIf { preset.kind == WallpaperKind.IMAGE }
    return copy(
        presetId = preset.id,
        liveColors = presetId != preset.id || liveColors,
        seed = if (presetId == preset.id) seed else 0,
        imagePath = path,
        musicReactive = musicReactive && presetId == preset.id && dev.sush.phosphor.model.SceneRegistry.spec(preset.id).supportsMusic,
        composition = if (presetId == preset.id) composition else 0.5f,
        palette = if (presetId == preset.id) palette else ScenePalette.ORIGINAL,
        customColors = if (presetId == preset.id) customColors else preset.colors,
        customColorCount = if (presetId == preset.id) customColorCount else 3,
        imageFocusX = if (path != null && path == imagePath) imageFocusX else 0.5f,
        imageFocusY = if (path != null && path == imagePath) imageFocusY else 0.5f,
    )
}

/** Older installations bookmarked preset IDs. Capture those bookmarks before the next import or edit. */
internal class SavedLooks(private val preferences: SharedPreferences) {
    fun load(active: WallpaperSettings): List<SavedLook> {
        val raw = preferences.getString("saved_looks", null)
        if (raw != null) return decode(raw)

        val favorites = preferences.getStringSet("favorites", emptySet()).orEmpty()
        val image = preferences.getString("image_path", null) ?: active.imagePath
        val migrated = WallpaperCatalog.presets.filter { it.id in favorites }.map { preset ->
            SavedLook(UUID.randomUUID().toString(), preset.name, active.forPreset(preset, image))
        }
        replace(migrated)
        return migrated
    }

    fun save(look: SavedLook, active: WallpaperSettings): List<SavedLook> {
        val current = load(active)
        val next = if (current.any { it.id == look.id }) {
            current.map { if (it.id == look.id) look else it }
        } else listOf(look) + current
        replace(next)
        return next
    }

    fun remove(id: String, active: WallpaperSettings) = remove(setOf(id), active)

    fun remove(ids: Set<String>, active: WallpaperSettings): List<SavedLook> {
        val (removed, remaining) = load(active).partition { it.id in ids }
        val trash = (removed + deleted()).distinctBy { it.id }
        preferences.edit {
            putString("saved_looks", encode(remaining))
            putString("deleted_looks", encode(trash))
            if (preferences.getString("lock_look", null) in ids) remove("lock_look")
        }
        return remaining
    }

    fun deleted(): List<SavedLook> = decode(preferences.getString("deleted_looks", null) ?: "[]")

    fun recover(ids: Set<String>, active: WallpaperSettings) {
        val (restored, remaining) = deleted().partition { it.id in ids }
        val current = load(active)
        preferences.edit {
            putString("saved_looks", encode((current + restored).distinctBy { it.id }))
            putString("deleted_looks", encode(remaining))
        }
    }

    fun purge(ids: Set<String>) {
        preferences.edit { putString("deleted_looks", encode(deleted().filterNot { it.id in ids })) }
    }

    fun retainedImagePaths(active: WallpaperSettings, preview: WallpaperSettings, latest: String?): Set<String> =
        (load(active) + deleted()).mapNotNullTo(mutableSetOf()) { it.settings.imagePath } +
            setOfNotNull(active.imagePath, preview.imagePath, latest, preferences.getString("draft_photo", null))

    internal fun replace(looks: List<SavedLook>) {
        preferences.edit { putString("saved_looks", encode(looks)).remove("favorites") }
    }

    private fun decode(raw: String): List<SavedLook> {
        val records = try { JSONArray(raw) } catch (_: JSONException) { return emptyList() }
        return buildList {
            for (i in 0 until records.length()) {
                val item = records.optJSONObject(i) ?: continue
                val settings = item.optJSONObject("settings") ?: continue
                val id = item.optString("id").takeIf { it.isNotEmpty() } ?: continue
                add(SavedLook(id, item.optString("name"), SettingsStore.decode(settings), item.optString("folder")))
            }
        }
    }

    private fun encode(looks: List<SavedLook>): String {
        val records = JSONArray()
        for (look in looks) {
            records.put(JSONObject().apply {
                put("id", look.id)
                put("name", look.name)
                put("folder", look.folder)
                put("settings", SettingsStore.encode(look.settings))
            })
        }
        return records.toString()
    }
}
