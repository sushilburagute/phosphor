package dev.sush.phosphor.ui

import android.hardware.Sensor
import androidx.compose.ui.res.stringResource
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import dev.sush.phosphor.model.SceneRegistry
import android.hardware.SensorManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalIconToggleButton
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.sush.phosphor.R
import dev.sush.phosphor.model.WallpaperKind
import dev.sush.phosphor.model.WallpaperPreset
import dev.sush.phosphor.model.WallpaperSettings
import dev.sush.phosphor.ui.theme.Motion

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Editor(
    preset: WallpaperPreset,
    settings: WallpaperSettings,
    uncertainApply: Boolean,
    title: String,
    onBack: () -> Unit,
    onSaveLook: () -> Unit,
    onChange: (WallpaperSettings) -> Unit,
    onApply: () -> Unit,
    onConfirm: () -> Unit,
    onPaletteHelp: () -> Unit,
    onSwipe: ((Int) -> Unit)? = null,
    expandedOnEntry: Boolean = false,
    copied: WallpaperSettings? = null,
    onCopy: (WallpaperSettings) -> Unit = {},
) {
    var overlay by rememberSaveable { mutableStateOf(Overlay.NONE) }
    var replay by rememberSaveable { mutableIntStateOf(0) }
    var expanded by rememberSaveable { mutableStateOf(expandedOnEntry) }
    var menu by remember { mutableStateOf(false) }
    var sheet by rememberSaveable { mutableStateOf(false) }
    var split by rememberSaveable { mutableStateOf(false) }
    val history = remember(preset.id) { EditHistory(settings) }
    var pendingSwipe by remember { mutableIntStateOf(0) }
    val change: (WallpaperSettings) -> Unit = {
        history.record(settings, it)
        onChange(it)
    }
    if (pendingSwipe != 0) AlertDialog(
        onDismissRequest = { pendingSwipe = 0 },
        title = { Text(stringResource(R.string.leave_design)) },
        text = { Text(stringResource(R.string.draft_swipe)) },
        dismissButton = { TextButton(onClick = { pendingSwipe = 0 }) { Text(stringResource(R.string.draft_stay)) } },
        confirmButton = { TextButton(onClick = { onSwipe?.invoke(pendingSwipe); pendingSwipe = 0 }) { Text(stringResource(R.string.draft_continue)) } },
    )
    fun back() { if (expanded) expanded = false else onBack() }
    BackHandler(expanded) { expanded = false }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = ::back) { Glyph(R.drawable.ic_back, if (expanded) "Back to tuning" else "Back to wallpapers") }
            Text(title, style = MaterialTheme.typography.headlineSmall, maxLines = 2, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).padding(start = 4.dp).semantics { heading() })
            TextButton(onClick = onSaveLook) { Text(stringResource(R.string.save_look)) }
            Box {
                IconButton({ menu = true }) { Glyph(R.drawable.ic_settings, stringResource(R.string.edit_more)) }
                DropdownMenu(menu, { menu = false }) {
                    DropdownMenuItem(text = { Text(stringResource(if (split) R.string.end_compare else R.string.compare)) },
                        enabled = split || history.original != settings, onClick = { menu = false; split = !split })
                    DropdownMenuItem(text = { Text(stringResource(R.string.edit_copy)) },
                        onClick = { menu = false; onCopy(settings) })
                    DropdownMenuItem(text = { Text(stringResource(R.string.edit_paste)) },
                        enabled = copied != null, onClick = { menu = false; copied?.let { change(settings.pasteTuning(it)) } })
                }
            }
        }
        BoxWithConstraints(Modifier.weight(1f)) {
            val wide = maxWidth >= 840.dp || (maxWidth >= 540.dp && maxWidth > maxHeight * 1.4f)
            val plateHeight = when {
                wide -> (maxHeight - 86.dp).coerceAtLeast(1.dp)
                expanded -> (maxHeight - 66.dp).coerceAtLeast(1.dp)
                else -> minOf(260.dp, maxHeight * if (LocalDensity.current.fontScale > 1.4f) 0.26f else 0.36f)
            }
            val stage: @Composable (Modifier) -> Unit = { modifier ->
                Stage(preset, settings, overlay, replay, plateHeight, modifier,
                    split = split, history = history, onUndo = { onChange(history.undo(settings)) },
                    onRedo = { onChange(history.redo(settings)) },
                    onSwipe = if (!expanded && !wide || onSwipe == null) null else { direction ->
                        if (settings == history.original) onSwipe(direction) else pendingSwipe = direction
                    },
                    onOverlay = { overlay = if (overlay == it) Overlay.NONE else it }, onReplay = { replay++ },
                    expanded = expanded, onExpand = if (wide) null else ({ expanded = !expanded }))
            }
            val controls: @Composable (Modifier) -> Unit = { modifier ->
                Controls(preset, settings, uncertainApply, change,
                    onConfirm, onPaletteHelp, modifier.groupEdits(history))
            }
            if (sheet) ModalBottomSheet(onDismissRequest = { sheet = false }) {
                controls(Modifier.fillMaxWidth().fillMaxHeight(.78f))
            }
            if (wide) {
                Row(Modifier.fillMaxSize().padding(horizontal = 24.dp), horizontalArrangement = Arrangement.spacedBy(32.dp)) {
                    stage(Modifier.weight(0.9f).fillMaxHeight().padding(vertical = 12.dp))
                    controls(Modifier.weight(1.1f).fillMaxHeight())
                }
            } else {
                Column(Modifier.fillMaxSize()) {
                    stage(Modifier.fillMaxWidth().padding(horizontal = 20.dp))
                    if (!expanded) controls(Modifier.fillMaxWidth().weight(1f))
                }
            }
        }
        Surface(tonalElevation = 2.dp, shadowElevation = 6.dp) {
            Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 20.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                if (expanded) TextButton({ sheet = true }) { Text(stringResource(R.string.edit_tune)) }
                Button(
                    onClick = onApply, modifier = Modifier.weight(1f).heightIn(min = 56.dp),
                    shape = MaterialTheme.shapes.large,
                ) {
                    Glyph(R.drawable.ic_check, null, Modifier.size(20.dp))
                    Text(stringResource(R.string.apply_wallpaper), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(start = 10.dp))
                }
            }
        }
    }
}

private enum class Overlay { NONE, HOME, LOCK }

/** The preview stays visible while the settings below it scroll. */
@Composable
private fun Stage(
    preset: WallpaperPreset, settings: WallpaperSettings, overlay: Overlay, replay: Int,
    plateHeight: Dp, modifier: Modifier, onOverlay: (Overlay) -> Unit, onReplay: () -> Unit,
    split: Boolean, history: EditHistory, onUndo: () -> Unit, onRedo: () -> Unit, onSwipe: ((Int) -> Unit)?,
    expanded: Boolean, onExpand: (() -> Unit)?,
) {
    val sizeAction = if (expanded) "Back to tuning" else "Expand preview"
    val swipe by rememberUpdatedState(onSwipe)
    val expand by rememberUpdatedState(onExpand)
    var comparing by remember { mutableStateOf(false) }
    val homeScreen = overlay == Overlay.HOME
    val lockScreen = overlay == Overlay.LOCK
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Box(
                Modifier.height(plateHeight).aspectRatio(PLATE_RATIO, matchHeightConstraintsFirst = true)
                    .clip(MaterialTheme.shapes.large)
                    .semantics {
                        contentDescription = preset.name + " preview"
                        if (onExpand != null) onClick(sizeAction) { onExpand(); true }
                        customActions = buildList {
                            if (onSwipe != null) {
                                add(CustomAccessibilityAction("Next wallpaper") { onSwipe(1); true })
                                add(CustomAccessibilityAction("Previous wallpaper") { onSwipe(-1); true })
                            }
                            add(CustomAccessibilityAction(if (comparing) "Show edits" else "Show original") {
                                comparing = !comparing
                                true
                            })
                        }
                    }
                    .pointerInput(split) {
                        if (!split) detectTapGestures(
                            onTap = { expand?.invoke() },
                            onLongPress = { comparing = true },
                            onPress = { try { tryAwaitRelease() } finally { comparing = false } },
                        )
                    }
                    .pointerInput(onSwipe != null, split) {
                        if (swipe != null && !split) {
                            var delta = 0f
                            detectHorizontalDragGestures(
                                onDragStart = { delta = 0f },
                                onDragEnd = {
                                    if (kotlin.math.abs(delta) >= 40.dp.toPx()) swipe?.invoke(if (delta < 0) 1 else -1)
                                },
                            ) { _, distance -> delta += distance }
                        }
                    },
            ) {
                if (split) SplitPreview(GalleryWallpaper(preset, history.original, null), GalleryWallpaper(preset, settings, null))
                else WallpaperPreview(preset, if (comparing) history.original else settings, Modifier.fillMaxSize(), animate = true, replayReveal = replay)
                androidx.compose.animation.AnimatedVisibility(visible = homeScreen, enter = fadeIn(tween(if (settings.reducedMotion) 0 else Motion.CALM)), exit = fadeOut(tween(if (settings.reducedMotion) 0 else Motion.QUICK))) {
                    HomeScreenOverlay()
                }
                androidx.compose.animation.AnimatedVisibility(visible = lockScreen, enter = fadeIn(tween(if (settings.reducedMotion) 0 else Motion.CALM)), exit = fadeOut(tween(if (settings.reducedMotion) 0 else Motion.QUICK))) {
                    LockScreenOverlay()
                }
                if (comparing) Surface(Modifier.align(Alignment.BottomCenter).padding(bottom = 8.dp), shape = MaterialTheme.shapes.small) {
                    Text("Before", Modifier.padding(horizontal = 8.dp, vertical = 2.dp), style = MaterialTheme.typography.labelSmall)
                }
            }
            if (!expanded && (history.canUndo || history.canRedo)) {
                IconButton(onClick = onUndo, enabled = history.canUndo, modifier = Modifier.align(Alignment.CenterStart)) {
                    Glyph(R.drawable.ic_undo, "Undo")
                }
                IconButton(onClick = onRedo, enabled = history.canRedo, modifier = Modifier.align(Alignment.CenterEnd)) {
                    Glyph(R.drawable.ic_redo, "Redo")
                }
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) {
            FilledTonalIconToggleButton(
                checked = homeScreen, onCheckedChange = { onOverlay(Overlay.HOME) },
                modifier = Modifier.semantics { contentDescription = if (homeScreen) "Hide home screen preview" else "Show home screen preview" },
            ) { Glyph(R.drawable.ic_home_screen, null) }
            FilledTonalIconToggleButton(
                checked = lockScreen, onCheckedChange = { onOverlay(Overlay.LOCK) },
                modifier = Modifier.semantics { contentDescription = if (lockScreen) "Hide lock screen preview" else "Show lock screen preview" },
            ) { Glyph(R.drawable.ic_lock_preview, null) }
            IconButton(
                onClick = onReplay, enabled = settings.wakeReveal && !settings.reducedMotion,
                modifier = Modifier.semantics { contentDescription = "Replay the wake animation" },
            ) { Glyph(R.drawable.ic_wake, null) }
            if (onExpand != null) TextButton(onClick = onExpand) { Text(sizeAction) }
        }
    }
}

@Composable
private fun Controls(
    preset: WallpaperPreset, settings: WallpaperSettings, uncertainApply: Boolean,
    onChange: (WallpaperSettings) -> Unit, onConfirm: () -> Unit,
    onPaletteHelp: () -> Unit, modifier: Modifier,
) {
    val context = LocalContext.current
    val hasTiltSensor = remember(context) {
        context.getSystemService(SensorManager::class.java).getDefaultSensor(Sensor.TYPE_ACCELEROMETER, false) != null
    }
    val defaults = remember(preset.id) { WallpaperSettings(presetId = preset.id) }
    val scene = SceneRegistry.spec(preset.id)
    Column(
        modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(top = 16.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        if (uncertainApply) Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = MaterialTheme.shapes.large) {
            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Did you choose Phosphor in the picker? Save these settings to finish. If not, your current wallpaper stays as it is.", style = MaterialTheme.typography.bodyMedium)
                TextButton(onClick = onConfirm, contentPadding = PaddingValues(0.dp)) { Text("Save wallpaper settings") }
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(preset.description, style = MaterialTheme.typography.bodyLarge)
            Text("Hold the preview to compare. Double-tap a slider label to reset it.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            FlowRow(itemVerticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Swatches(settings.selectedColors(preset), 18.dp)
                TextButton(onClick = onPaletteHelp) { Text("Match your phone’s colors") }
            }
        }

        TuningGroup(R.string.edit_scene, R.drawable.ic_moon, {
            onChange(settings.copy(composition = defaults.composition, depth = defaults.depth, imageFocusX = .5f, imageFocusY = .5f))
        }, initiallyOpen = true) {
            if (preset.kind == WallpaperKind.IMAGE) PhotoFraming(settings, onChange)
            scene.controls.forEach { control ->
                SliderRow(control.label, control.read(settings)) { onChange(control.update(settings, it)) }
            }
        }

        TuningGroup(R.string.edit_colors, R.drawable.ic_palette, {
            onChange(settings.copy(palette = defaults.palette, customColors = defaults.customColors,
                customColorCount = defaults.customColorCount, liveColors = defaults.liveColors, darken = defaults.darken))
        }, initiallyOpen = true) {
            PaletteControl(preset, settings, onChange)
            SliderRow("Calm the artwork", settings.darken, "Darkens the wallpaper so icons and widgets stand out.", defaultValue = 0f) { onChange(settings.copy(darken = it)) }
        }

        TuningGroup(R.string.edit_lighting, R.drawable.ic_sun, {
            onChange(settings.copy(seed = 0, lighting = defaults.lighting, weather = false, shadeTop = 0f, shadeBottom = 0f, shadeWidgets = 0f))
        }) { StudioControls(settings, onChange) }

        TuningGroup(R.string.edit_motion, R.drawable.ic_motion, {
            onChange(settings.copy(speed = defaults.speed, intensity = defaults.intensity, parallax = defaults.parallax,
                tiltParallax = false, reducedMotion = false, fps = defaults.fps, musicReactive = false, touch = false,
                playback = defaults.playback))
        }, initiallyOpen = true) {
            if (scene.supportsMusic) MusicResponseControl(settings.musicReactive) { onChange(settings.copy(musicReactive = it)) }
            SliderRow("Speed", settings.speed, enabled = !settings.reducedMotion) { onChange(settings.copy(speed = it)) }
            SliderRow("Intensity", settings.intensity, "How far the artwork moves and how much detail it shows.", defaultValue = .6f) { onChange(settings.copy(intensity = it)) }
            PlaybackControls(settings, onChange)
            ToggleRow("Home-screen parallax", "Nearby layers drift farther and ease into place as you swipe between pages.", settings.parallax, { onChange(settings.copy(parallax = it)) }, !settings.reducedMotion)
            ToggleRow(
                "Tilt parallax",
                if (hasTiltSensor) "Tilt your phone to shift the viewpoint. Pauses in battery-saving mode."
                else "This device has no supported accelerometer.",
                settings.tiltParallax, { onChange(settings.copy(tiltParallax = it)) },
                hasTiltSensor && settings.parallax && !settings.reducedMotion && settings.speed > 0f,
            )
            ToggleRow("Still mode", "Keep the artwork, stop all animation.", settings.reducedMotion, { onChange(settings.copy(reducedMotion = it)) })
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Frame rate", style = MaterialTheme.typography.titleMedium)
                Segmented(listOf(15, 30, 60).map { Triple(it, "$it fps", null) }, settings.fps, { onChange(settings.copy(fps = it)) }, enabled = !settings.reducedMotion)
                Text("The lock screen uses up to 15 fps. Animation pauses when the wallpaper is hidden or the screen is off.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }

        TuningGroup(R.string.edit_battery, R.drawable.ic_battery, {
            onChange(settings.copy(wakeReveal = true, unlockAnimation = true, lowBatteryMode = true))
        }) {
            ToggleRow("Light up on wake", "Gradually reveal the scene when you turn on the screen.", settings.wakeReveal, { onChange(settings.copy(wakeReveal = it)) }, !settings.reducedMotion)
            ToggleRow("Lock and unlock animation", "Gently settle on lock and reveal on unlock. Availability depends on your phone.", settings.unlockAnimation, { onChange(settings.copy(unlockAnimation = it)) }, !settings.reducedMotion)
            ToggleRow("Save battery when low", "Below 20% and unplugged, motion slows to 15 fps. At 5%, it holds still. Battery Saver is always respected.", settings.lowBatteryMode, { onChange(settings.copy(lowBatteryMode = it)) })
        }

        TuningGroup(R.string.edit_advanced, R.drawable.ic_settings, {
            onChange(settings.copy(gpuEffects = false, adaptiveContrast = false, seasonal = false, chargingGlow = false,
                batteryReactive = false, solarLighting = false, studioLayers = 0, photoDepth = false))
        }) { StudioExtras(settings, onChange) }

        ExportControl(settings)
        AppAttribution(Modifier.align(Alignment.CenterHorizontally))
        Spacer(Modifier.height(4.dp))
    }
}
