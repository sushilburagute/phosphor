package dev.sush.phosphor.ui

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import dev.sush.phosphor.model.WallpaperSettings

/** A slider drag or photo pan is one edit, regardless of how many frames it spans. */
internal class EditHistory(val original: WallpaperSettings) {
    private val past = ArrayDeque<WallpaperSettings>()
    private val future = ArrayDeque<WallpaperSettings>()
    private var grouping = false
    private var grouped = false
    var canUndo by mutableStateOf(false)
        private set
    var canRedo by mutableStateOf(false)
        private set

    fun begin() { grouping = true; grouped = false }
    fun end() { grouping = false }

    fun record(from: WallpaperSettings, to: WallpaperSettings) {
        if (from == to || (grouping && grouped)) return
        if (past.size >= 64) past.removeFirst()
        past.addLast(from)
        future.clear()
        canUndo = true
        canRedo = false
        grouped = grouping
    }

    fun undo(current: WallpaperSettings): WallpaperSettings {
        val next = past.removeLastOrNull() ?: return current
        future.addLast(current)
        canUndo = past.isNotEmpty()
        canRedo = true
        return next
    }

    fun redo(current: WallpaperSettings): WallpaperSettings {
        val next = future.removeLastOrNull() ?: return current
        past.addLast(current)
        canUndo = true
        canRedo = future.isNotEmpty()
        return next
    }
}

internal fun Modifier.groupEdits(history: EditHistory) = pointerInput(history) {
    awaitEachGesture {
        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        history.begin()
        try {
            do {
                val event = awaitPointerEvent(PointerEventPass.Final)
            } while (event.changes.any { it.pressed })
        } finally {
            history.end()
        }
    }
}
