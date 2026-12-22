package dev.sush.phosphor.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.sush.phosphor.model.*
import kotlin.random.Random

@Composable
internal fun StudioControls(settings: WallpaperSettings, onChange: (WallpaperSettings) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (settings.presetId != "image-custom") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(onClick = { onChange(settings.copy(seed = Random.nextInt(1, Int.MAX_VALUE))) }) {
                    Text("New variation")
                }
                if (settings.seed != 0) TextButton(onClick = { onChange(settings.copy(seed = 0)) }) { Text("Reset variation") }
            }
        }
        Text("Lighting", style = MaterialTheme.typography.titleMedium)
        Segmented(listOf(Triple(Lighting.ORIGINAL, "Fixed", null), Triple(Lighting.DAYLIGHT, "Time", null),
            Triple(Lighting.SYSTEM, "System", null)), settings.lighting, { onChange(settings.copy(lighting = it)) })
        when (settings.lighting) {
            Lighting.DAYLIGHT -> Text("Warm at sunrise and sunset, cooler after dark. Follows local time.")
            Lighting.SYSTEM -> Text("Dims with your phone's dark theme.")
            else -> Unit
        }
        WeatherControl(settings.weather) { onChange(settings.copy(weather = it)) }
        var expanded by rememberSaveable { mutableStateOf(false) }
        TextButton(onClick = { expanded = !expanded }) { Text(if (expanded) "Hide shading" else "Shade behind widgets") }
        if (expanded) {
            SliderRow("Clock", settings.shadeTop, defaultValue = 0f) { onChange(settings.copy(shadeTop = it)) }
            SliderRow("Widgets", settings.shadeWidgets, "Darkens the middle of the screen so widget text stands out.",
                defaultValue = 0f) { onChange(settings.copy(shadeWidgets = it)) }
            SliderRow("Dock", settings.shadeBottom, defaultValue = 0f) { onChange(settings.copy(shadeBottom = it)) }
        }
    }
}

@Composable
internal fun PlaybackControls(settings: WallpaperSettings, onChange: (WallpaperSettings) -> Unit) {
    if (!settings.reducedMotion) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Animation duration", style = MaterialTheme.typography.titleMedium)
            Segmented(listOf(Triple(Playback.CONTINUOUS, "Always", null), Triple(Playback.SETTLE, "Settle", null),
                Triple(Playback.UNLOCK, "Unlock", null)), settings.playback, { onChange(settings.copy(playback = it)) })
            when (settings.playback) {
                Playback.SETTLE -> Text("Slows to a stop after 12 seconds on your home screen.")
                Playback.UNLOCK -> Text("Plays for five seconds after unlocking.")
                else -> Unit
            }
            ToggleRow("Touch ripples", "Light follows taps and swipes on supported launchers.",
                settings.touch, { onChange(settings.copy(touch = it)) })
        }
    }
}
