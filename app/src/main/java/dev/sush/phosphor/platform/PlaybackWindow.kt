package dev.sush.phosphor.platform

import dev.sush.phosphor.model.Playback

/** Time since becoming visible or unlocking. Broadcasts about battery level never restart motion. */
internal class PlaybackWindow {
    private var visibleAt = 0L
    private var unlockedAt: Long? = null
    fun show(now: Long) { visibleAt = now }
    fun unlock(now: Long) { unlockedAt = now; show(now) }
    fun lock() { unlockedAt = null }
    fun scale(mode: Playback, now: Long): Float = when (mode) {
        Playback.CONTINUOUS -> 1f
        Playback.SETTLE -> ((12000 - (now - visibleAt)) / 8000f).coerceIn(0f, 1f)
        Playback.UNLOCK -> unlockedAt?.let { ((5000 - (now - it)) / 1500f).coerceIn(0f, 1f) } ?: 0f
    }
}
