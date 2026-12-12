package dev.sush.phosphor.ui

import android.os.Build
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import dev.sush.phosphor.R
import dev.sush.phosphor.model.SceneRegistry
import dev.sush.phosphor.model.WallpaperSettings

@Composable
internal fun StudioExtras(settings: WallpaperSettings, onChange: (WallpaperSettings) -> Unit) {
    val s = settings
    if (s.presetId == "image-custom") ToggleRow(stringResource(R.string.subject_depth),
        stringResource(R.string.subject_depth_hint),
        s.photoDepth, { onChange(s.copy(photoDepth = it)) })
    if (Build.VERSION.SDK_INT >= 33 && SceneRegistry.spec(s.presetId).supportsGpu) {
        ToggleRow(stringResource(R.string.gpu), stringResource(R.string.gpu_hint), s.gpuEffects,
            { onChange(s.copy(gpuEffects = it)) })
    }
    ToggleRow(stringResource(R.string.auto_shade), stringResource(R.string.auto_shade_hint), s.adaptiveContrast,
        { onChange(s.copy(adaptiveContrast = it)) })
    ToggleRow(stringResource(R.string.solar), stringResource(R.string.solar_hint), s.solarLighting,
        { onChange(s.copy(solarLighting = it)) })
    ToggleRow(stringResource(R.string.seasonal), stringResource(R.string.seasonal_hint), s.seasonal,
        { onChange(s.copy(seasonal = it)) })
    ToggleRow(stringResource(R.string.charging), stringResource(R.string.charging_hint), s.chargingGlow,
        { onChange(s.copy(chargingGlow = it)) })
    ToggleRow(stringResource(R.string.battery_color), stringResource(R.string.battery_color_hint), s.batteryReactive,
        { onChange(s.copy(batteryReactive = it)) })
    Text(stringResource(R.string.layers), style = MaterialTheme.typography.titleMedium)
    @Composable
    fun layer(bit: Int, title: Int, hint: Int) {
        ToggleRow(stringResource(title), stringResource(hint), s.studioLayers and bit != 0, {
            onChange(s.copy(studioLayers = if (it) s.studioLayers or bit else s.studioLayers and bit.inv()))
        })
    }
    layer(1, R.string.light_source, R.string.light_hint)
    layer(2, R.string.dust, R.string.dust_hint)
    layer(4, R.string.weave, R.string.weave_hint)
}
