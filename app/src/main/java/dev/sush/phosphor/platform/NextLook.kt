package dev.sush.phosphor.platform

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.widget.RemoteViews
import android.widget.Toast
import dev.sush.phosphor.R
import dev.sush.phosphor.model.WallpaperCatalog
import dev.sush.phosphor.model.WallpaperKind
import dev.sush.phosphor.model.WallpaperSettings
import java.io.File

internal fun nextLook(active: WallpaperSettings, saved: List<SavedLook>): SavedLook? {
    val available = saved.filter { look ->
        val preset = WallpaperCatalog.presets.firstOrNull { it.id == look.settings.presetId }
        preset != null && (preset.kind != WallpaperKind.IMAGE || look.settings.imagePath?.let { File(it).isFile } == true)
    }.distinctBy { it.settings }
    val index = available.indexOfFirst { it.settings == active }
    if (available.isEmpty() || (index == 0 && available.size == 1)) return null
    return available[(index + 1) % available.size]
}

private fun cycleSavedLook(context: Context) {
    val message = if (!WallpaperActions.isActive(context)) {
        R.string.next_look_inactive
    } else {
        val store = SettingsStore(context)
        val active = store.load()
        val saved = SavedLooks(context.getSharedPreferences("phosphor_ui", Context.MODE_PRIVATE))
        val next = nextLook(active, saved.load(active))
        if (next != null) {
            // Manual overrides last until the next rotation slot. Never replace a draft.
            store.save(next.settings)
            return
        }
        R.string.next_look_empty
    }
    Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
}

/** A momentary command, not a persistent on/off switch. */
class NextLookTile : TileService() {
    override fun onStartListening() {
        super.onStartListening()
        qsTile?.apply {
            state = Tile.STATE_INACTIVE
            updateTile()
        }
    }

    override fun onClick() {
        super.onClick()
        if (isLocked) unlockAndRun { cycleSavedLook(this) } else cycleSavedLook(this)
    }
}

class NextLookWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val intent = Intent(context, NextLookWidget::class.java).setAction(NEXT)
        val next = PendingIntent.getBroadcast(context, 0, intent, PendingIntent.FLAG_IMMUTABLE)
        val views = RemoteViews(context.packageName, R.layout.next_look_widget)
        views.setOnClickPendingIntent(R.id.next_look, next)
        manager.updateAppWidget(ids, views)
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == NEXT) cycleSavedLook(context) else super.onReceive(context, intent)
    }

    private companion object {
        const val NEXT = "dev.sush.phosphor.NEXT_LOOK"
    }
}
