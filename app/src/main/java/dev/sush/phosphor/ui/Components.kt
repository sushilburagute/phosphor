package dev.sush.phosphor.ui

import androidx.annotation.DrawableRes
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.sush.phosphor.R
import dev.sush.phosphor.ui.theme.Motion
import dev.sush.phosphor.ui.theme.PhosphorType

@Composable
fun Glyph(@DrawableRes id: Int, description: String?, modifier: Modifier = Modifier, tint: Color = androidx.compose.material3.LocalContentColor.current) {
    Icon(painterResource(id), contentDescription = description, modifier = modifier.size(22.dp), tint = tint)
}

/** A labelled group of related settings, separated by space rather than boxes. */
@Composable
fun Section(title: String, @DrawableRes icon: Int, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Glyph(icon, null, tint = MaterialTheme.colorScheme.primary)
            Text(title, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.semantics { heading() })
        }
        content()
    }
}

@Composable
fun SliderRow(label: String, value: Float, description: String? = null, enabled: Boolean = true, defaultValue: Float = .5f, onChange: (Float) -> Unit) {
    val change by rememberUpdatedState(onChange)
    Column {
        Row(Modifier.fillMaxWidth().pointerInput(enabled, defaultValue) {
            if (enabled) detectTapGestures(onDoubleTap = { change(defaultValue) })
        }, horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Bottom) {
            Text(label, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f).padding(end = 12.dp))
            Text(
                "${(value * 100).toInt()}%",
                style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (description != null) Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 2.dp))
        Slider(
            value = value, onValueChange = onChange, enabled = enabled,
            modifier = Modifier.semantics {
                contentDescription = label
                stateDescription = "${(value * 100).toInt()} percent"
                if (enabled) customActions = listOf(CustomAccessibilityAction("Reset $label") { change(defaultValue); true })
            },
        )
    }
}

/** Label, explanation and switch form one accessible, 48dp-plus toggle. */
@Composable
fun ToggleRow(title: String, description: String, checked: Boolean, onChecked: (Boolean) -> Unit, enabled: Boolean = true) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).clip(MaterialTheme.shapes.small)
            .toggleable(checked, enabled = enabled, role = Role.Switch, onValueChange = onChecked)
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = if (enabled) Color.Unspecified else MaterialTheme.colorScheme.onSurface.copy(alpha = .45f))
            Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = null, enabled = enabled)
    }
}

/** A connected row of options, used for appearance and frame rate. */
@Composable
fun <T> Segmented(options: List<Triple<T, String, Int?>>, selected: T, onSelect: (T) -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier.fillMaxWidth().height(48.dp).clip(RoundedCornerShape(14.dp))
            .border(1.dp, scheme.outlineVariant, RoundedCornerShape(14.dp)).selectableGroup(),
    ) {
        options.forEachIndexed { index, (value, label, icon) ->
            val on = value == selected
            val background by animateColorAsState(if (on) scheme.primaryContainer else Color.Transparent, tween(Motion.QUICK), label = "seg")
            Row(
                Modifier.weight(1f).fillMaxHeight().background(background)
                    .selectable(on, enabled = enabled, role = Role.RadioButton) { onSelect(value) },
                horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
            ) {
                val tint = when { !enabled -> scheme.onSurface.copy(alpha = .38f); on -> scheme.onPrimaryContainer; else -> scheme.onSurfaceVariant }
                if (icon != null) { Glyph(icon, null, Modifier.size(18.dp), tint); Spacer(Modifier.width(6.dp)) }
                Text(label, style = MaterialTheme.typography.labelLarge, color = tint)
            }
            if (index < options.lastIndex) Box(Modifier.width(1.dp).fillMaxHeight().background(scheme.outlineVariant))
        }
    }
}

/**
 * A stand-in home screen over a preview, drawn as launchers show it in dark mode: a clear clock and
 * weather widget with white text straight on the art, a dark card widget, icons with labels and a dock.
 * The clear widgets are the hardest to read, so they sit where the art is busiest.
 */
@Composable
fun HomeScreenOverlay(modifier: Modifier = Modifier) {
    val ink = Color.White
    val tile = Color(0x33FFFFFF)
    val names = listOf("Camera", "Maps", "Notes", "Music", "Photos", "Mail", "Clock", "Files")
    BoxWithConstraints(modifier.fillMaxSize().clearAndSetSemantics { contentDescription = "Sample home screen with widgets" }) {
        // Scale with the plate so the proportions match a 360dp-wide phone.
        val scale = maxWidth.value / 360f
        val fontScale = androidx.compose.ui.platform.LocalDensity.current.fontScale
        val tall = maxHeight
        fun d(v: Float) = (v * scale).dp
        fun t(v: Float) = (v * scale / fontScale).sp
        @Composable
        fun line(text: String, size: Float, family: androidx.compose.ui.text.font.FontFamily = PhosphorType.Text) =
            Text(text, color = ink, fontFamily = family, fontSize = t(size), lineHeight = t(size * 1.3f), maxLines = 1)
        Column(Modifier.fillMaxSize().padding(horizontal = d(22f))) {
            Spacer(Modifier.height(tall * 0.075f))
            Text("12:45", color = ink, fontFamily = PhosphorType.Display, fontSize = t(64f), lineHeight = t(64f))
            line("Thursday, 13 November", 14f)
            Spacer(Modifier.height(tall * 0.12f))
            Row(Modifier.fillMaxWidth().height(d(132f)), horizontalArrangement = Arrangement.spacedBy(d(12f))) {
                Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.Center) {
                    line("24°", 48f, PhosphorType.Display)
                    line("Clear until evening", 13f)
                    line("High 27°, low 18°", 13f)
                }
                Column(Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(d(24f))).background(Color(0xE617181C))
                    .padding(d(16f)), verticalArrangement = Arrangement.SpaceBetween) {
                    line("Today", 13f, PhosphorType.Title)
                    Column {
                        line("Lunch with Mira", 14f, PhosphorType.Title)
                        line("1:00 to 2:00", 13f)
                    }
                }
            }
            Spacer(Modifier.height(d(26f)))
            for (row in 0 until 2) {
                Row(Modifier.fillMaxWidth().padding(bottom = d(18f)), horizontalArrangement = Arrangement.SpaceBetween) {
                    for (col in 0 until 4) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(d(70f))) {
                            Box(Modifier.size(d(52f)).clip(RoundedCornerShape(d(16f))).background(tile))
                            Text(names[row * 4 + col], color = ink, fontFamily = PhosphorType.Text, fontSize = t(11.5f),
                                lineHeight = t(15f), maxLines = 1, textAlign = TextAlign.Center, modifier = Modifier.padding(top = d(5f)))
                        }
                    }
                }
            }
            Spacer(Modifier.weight(1f))
            Row(Modifier.fillMaxWidth().padding(bottom = tall * 0.075f), horizontalArrangement = Arrangement.SpaceBetween) {
                repeat(4) { Box(Modifier.size(d(52f)).clip(RoundedCornerShape(d(16f))).background(tile)) }
            }
        }
    }
}

@Composable
internal fun LockScreenOverlay() {
    BoxWithConstraints(Modifier.fillMaxSize().clearAndSetSemantics { contentDescription = "Sample clock and notification" }) {
        val scale = maxWidth.value / 360f
        val fontScale = androidx.compose.ui.platform.LocalDensity.current.fontScale
        fun d(value: Int) = (value * scale).dp
        fun t(value: Int) = (value * scale / fontScale).sp
        Column(Modifier.fillMaxWidth().padding(horizontal = d(16)), horizontalAlignment = Alignment.CenterHorizontally) {
            Spacer(Modifier.height(d(65)))
            Text("Thursday, 13 November", color = Color.White, fontFamily = PhosphorType.Text, fontSize = t(16), lineHeight = t(20))
            Text("12:45", color = Color.White, fontFamily = PhosphorType.Display, fontSize = t(96), lineHeight = t(104))
            Spacer(Modifier.height(d(35)))
            Row(Modifier.fillMaxWidth().background(Color(0xD91A1C22), RoundedCornerShape(d(22))).padding(d(16)),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(d(12))) {
                Glyph(R.drawable.ic_wake, null, Modifier.size(d(24)), Color.White)
                Column {
                    Text("Calendar", color = Color.White, fontFamily = PhosphorType.Title, fontSize = t(14), lineHeight = t(19))
                    Text("Lunch in 15 minutes", color = Color.White, fontFamily = PhosphorType.Text, fontSize = t(14), lineHeight = t(19))
                }
            }
        }
    }
}

/** Outline palette swatches so the ground stays visible on dark surfaces. */
@Composable
fun Swatches(colors: List<Int>, size: Dp = 16.dp) {
    Row(horizontalArrangement = Arrangement.spacedBy((-4).dp)) {
        colors.take(3).forEach { color ->
            Box(Modifier.size(size).clip(CircleShape).background(Color(color)).border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape))
        }
    }
}
