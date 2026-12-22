package dev.sush.phosphor.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import dev.sush.phosphor.R
import dev.sush.phosphor.model.ScenePalette
import dev.sush.phosphor.model.WallpaperCatalog
import dev.sush.phosphor.model.WallpaperSettings

/** Only portable visual properties transfer. The target owns its artwork, photo and device permissions. */
internal fun WallpaperSettings.pasteTuning(source: WallpaperSettings) = copy(
    palette = if (source.palette == ScenePalette.ORIGINAL && source.presetId != presetId) ScenePalette.CUSTOM else source.palette,
    customColors = when (source.palette) {
        ScenePalette.ORIGINAL -> if (source.presetId == presetId) customColors else WallpaperCatalog.find(source.presetId).colors
        ScenePalette.CUSTOM -> source.customColors
        else -> customColors
    },
    customColorCount = if (source.palette == ScenePalette.CUSTOM) source.customColorCount else 3,
    liveColors = source.liveColors, darken = source.darken, lighting = source.lighting,
    shadeTop = source.shadeTop, shadeBottom = source.shadeBottom, shadeWidgets = source.shadeWidgets,
    speed = source.speed, intensity = source.intensity, parallax = source.parallax, tiltParallax = source.tiltParallax,
    reducedMotion = source.reducedMotion, playback = source.playback, touch = source.touch, fps = source.fps,
    studioLayers = source.studioLayers,
    photoDepth = if (presetId == "image-custom" && source.presetId == presetId) source.photoDepth else photoDepth,
)

@Composable
internal fun TuningGroup(
    label: Int, icon: Int, reset: () -> Unit, initiallyOpen: Boolean = false, content: @Composable () -> Unit,
) {
    var open by rememberSaveable { mutableStateOf(initiallyOpen) }
    val title = stringResource(label)
    val action = stringResource(if (open) R.string.edit_collapse else R.string.edit_expand, title)
    val resetLabel = stringResource(R.string.edit_section_reset, title)
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Row(
                Modifier.weight(1f).heightIn(min = 48.dp).clickable(role = Role.Button, onClickLabel = action) { open = !open },
                horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically,
            ) {
                Glyph(icon, null, tint = MaterialTheme.colorScheme.primary)
                Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f).semantics { heading() })
                Glyph(R.drawable.ic_back, null, Modifier.rotate(if (open) 90f else -90f))
            }
            if (open) TextButton(reset, Modifier.semantics { contentDescription = resetLabel }) {
                Text(stringResource(R.string.edit_reset))
            }
        }
        if (open) content()
    }
}
