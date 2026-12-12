package dev.sush.phosphor.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.sush.phosphor.R

/** Freeze both scenes at the same frame so the split compares colors and composition without drift. */
@Composable
internal fun BoxScope.SplitPreview(left: GalleryWallpaper, right: GalleryWallpaper, modifier: Modifier = Modifier) {
    var split by rememberSaveable { mutableFloatStateOf(.5f) }
    WallpaperPreview(right.preset, right.settings, Modifier.matchParentSize())
    WallpaperPreview(left.preset, left.settings, Modifier.matchParentSize().drawWithContent {
        val x = size.width * split
        clipRect(right = x) { this@drawWithContent.drawContent() }
        drawLine(Color.White, Offset(x, 0f), Offset(x, size.height), 1.dp.toPx())
    })
    val label = stringResource(R.string.compare_slider, left.title, right.title)
    Slider(
        split, { split = it }, modifier.align(Alignment.BottomCenter).semantics { contentDescription = label },
        colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = Color.White,
            inactiveTrackColor = Color.White.copy(alpha = .45f)),
    )
}

/** The selected grid and its viewer share a stable, filtered order. Only the resting page animates. */
@Composable
internal fun ImmersiveViewer(
    entries: List<GalleryWallpaper>, onDismiss: () -> Unit, onEdit: (GalleryWallpaper) -> Unit,
) {
    if (entries.isEmpty()) return
    var controls by rememberSaveable { mutableStateOf(true) }
    val pager = rememberPagerState { entries.size }
    var pinned by rememberSaveable { mutableStateOf<String?>(null) }
    val reference = entries.firstOrNull { (it.look?.id ?: it.preset.id) == pinned }
    val current = entries[pager.currentPage.coerceIn(entries.indices)]
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            VerticalPager(state = pager, modifier = Modifier.fillMaxSize()) { index ->
                val entry = entries[index]
                Box(Modifier.fillMaxSize().clickable(
                    onClickLabel = stringResource(if (controls) R.string.hide_viewer else R.string.show_viewer),
                    interactionSource = null, indication = null,
                ) { controls = !controls }) {
                    if (reference != null && reference != entry) {
                        SplitPreview(reference, entry, Modifier.navigationBarsPadding().padding(bottom = 128.dp))
                    } else {
                        WallpaperPreview(entry.preset, entry.settings, Modifier.fillMaxSize(),
                            animate = !pager.isScrollInProgress && index == pager.settledPage)
                    }
                }
            }
            if (!controls) return@Box
            IconButton(onDismiss, Modifier.statusBarsPadding().padding(12.dp).background(
                Color.Black.copy(alpha = .55f), MaterialTheme.shapes.large,
            )) { Glyph(R.drawable.ic_back, stringResource(R.string.back_gallery), tint = Color.White) }
            Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = .88f))))
                .navigationBarsPadding().padding(horizontal = 20.dp, vertical = 16.dp)) {
                Text(current.title, style = MaterialTheme.typography.headlineMedium, color = Color.White,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (entries.size > 1) Text(
                    when {
                        reference == null -> stringResource(R.string.viewer_swipe, pager.currentPage + 1, entries.size)
                        reference == current -> stringResource(R.string.swipe_compare)
                        else -> stringResource(R.string.comparing_to, reference.title)
                    }, color = Color.White, style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    if (entries.size > 1) TextButton({
                        pinned = if (reference == null) current.look?.id ?: current.preset.id else null
                    }) { Text(stringResource(if (reference == null) R.string.compare else R.string.end_compare), color = Color.White) }
                    Spacer(Modifier.weight(1f))
                    Button({ onEdit(current) }) { Text(stringResource(R.string.edit_look)) }
                }
            }
        }
    }
}
