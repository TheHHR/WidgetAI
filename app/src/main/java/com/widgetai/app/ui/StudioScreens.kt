package com.widgetai.app.ui

import android.os.Build
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

@Composable
internal fun StudioPage(content: @Composable ColumnScope.() -> Unit) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(
            modifier = Modifier.widthIn(max = 640.dp).fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            content = content,
        )
    }
}

@Composable
internal fun SectionTitle(text: String) {
    Text(text, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
}

@Composable
internal fun SupportingText(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
internal fun HomeScreen(
    keyStatus: String,
    openEditor: () -> Unit,
    openLibrary: () -> Unit,
    openApi: () -> Unit,
    pinSample: () -> Unit,
    openGeneration: () -> Unit,
) = StudioPage {
    Surface(
        color = MaterialTheme.colorScheme.primaryContainer,
        shape = RoundedCornerShape(36.dp, 36.dp, 36.dp, 12.dp),
    ) {
        Column(Modifier.fillMaxWidth().padding(24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("AI DESIGN STUDIO", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                Surface(color = MaterialTheme.colorScheme.tertiaryContainer, shape = RoundedCornerShape(16.dp, 16.dp, 4.dp, 16.dp)) {
                    Column(Modifier.padding(horizontal = 14.dp, vertical = 8.dp)) {
                        Text("08:45", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        Text("MORNING", style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
            Text("Describe your next widget", Modifier.semantics { heading() }, style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold)
            Text("Turn an idea into a canvas preview. Fine-tune the details before it joins your library.", style = MaterialTheme.typography.bodyLarge)
            Button(onClick = openGeneration, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
                Text("Create with AI")
            }
        }
    }
    SectionTitle("Your workspace")
    StudioLink("Widget library", "Browse and refine your saved designs", StudioGlyph.Library, openLibrary)
    StudioLink("Sample editor", "Start from a template, no provider needed", StudioGlyph.Sample, openEditor)
    StudioLink("API settings", keyStatus, StudioGlyph.Key, openApi)
    SectionTitle("Add to your home screen")
    OutlinedButton(onClick = pinSample) { Text("Add sample to home screen") }
    SupportingText("Long-press an empty spot on your home screen, open Widgets, then find WidgetAI and drag it into place. Launcher menus vary by device.")
}

@Composable
internal fun StudioLink(title: String, detail: String, icon: StudioGlyph, onClick: () -> Unit) {
    Surface(onClick = onClick, shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 72.dp).padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            StudioIcon(icon)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                SupportingText(detail)
            }
        }
    }
}

@Composable
internal fun GeneralScreen(
    darkOverride: Boolean?,
    dynamicColor: Boolean,
    busy: Boolean,
    onTheme: (Boolean?) -> Unit,
    onDynamic: (Boolean) -> Unit,
    openApi: () -> Unit,
) = StudioPage {
    SectionTitle("Appearance")
    Surface(shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(Modifier.selectableGroup()) {
            listOf("Follow system" to null, "Light" to false, "Dark" to true).forEach { (label, value) ->
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 56.dp).selectable(
                        selected = darkOverride == value,
                        enabled = !busy,
                        role = Role.RadioButton,
                        onClick = { onTheme(value) },
                    ).padding(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(selected = darkOverride == value, onClick = null, enabled = !busy)
                    Text(label, style = MaterialTheme.typography.bodyLarge)
                }
            }
        }
    }
    val dynamicAvailable = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    Surface(shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 64.dp).toggleable(
                value = dynamicAvailable && dynamicColor,
                enabled = dynamicAvailable && !busy,
                role = Role.Switch,
                onValueChange = onDynamic,
            ).padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Wallpaper colors", style = MaterialTheme.typography.titleMedium)
                SupportingText(if (dynamicAvailable) "Match your device’s wallpaper palette." else "Requires Android 12 or later.")
            }
            Switch(checked = dynamicAvailable && dynamicColor, onCheckedChange = null, enabled = dynamicAvailable && !busy)
        }
    }
    HorizontalDivider()
    SectionTitle("Device access")
    MediaAccessCard()
    SectionTitle("Provider")
    StudioLink("API settings", "Manage endpoint, model, and API key", StudioGlyph.Key, openApi)
}

@Composable
internal fun EmptyLibrary(openEditor: () -> Unit) {
    Surface(shape = RoundedCornerShape(28.dp), color = MaterialTheme.colorScheme.secondaryContainer) {
        Column(Modifier.fillMaxWidth().padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            StudioIcon(StudioGlyph.Library, 30)
            Text("No saved widgets yet", Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineSmall)
            Text("Tap AI Studio to create your first widget, or start with an offline sample.", style = MaterialTheme.typography.bodyLarge)
            OutlinedButton(onClick = openEditor) { Text("Open sample editor") }
        }
    }
}

internal enum class StudioGlyph { Home, Library, Settings, Sample, Key, Back }

@Composable
internal fun StudioIcon(glyph: StudioGlyph, sizeDp: Int = 24) {
    val color = LocalContentColor.current
    Canvas(Modifier.size(sizeDp.dp)) {
        val u = size.width / 24f
        val stroke = 1.8f * u
        fun line(x: Int, y: Int, x2: Int, y2: Int) = drawLine(
            color, Offset(x * u, y * u), Offset(x2 * u, y2 * u), stroke, StrokeCap.Round,
        )
        fun rect(x: Int, y: Int, w: Int, h: Int) = drawRoundRect(
            color, Offset(x * u, y * u), Size(w * u, h * u), CornerRadius(u * 1.5f), style = Stroke(stroke),
        )
        when (glyph) {
            StudioGlyph.Home -> {
                line(3, 11, 12, 4); line(12, 4, 21, 11)
                line(5, 10, 5, 20); line(19, 10, 19, 20); line(5, 20, 19, 20)
                line(10, 20, 10, 15); line(14, 20, 14, 15); line(10, 15, 14, 15)
            }
            StudioGlyph.Library -> {
                rect(4, 7, 16, 13); line(6, 4, 18, 4); line(9, 12, 15, 12)
            }
            StudioGlyph.Settings -> {
                line(4, 7, 20, 7); line(4, 17, 20, 17)
                line(9, 4, 9, 10); line(15, 14, 15, 20)
            }
            StudioGlyph.Sample -> {
                rect(3, 3, 8, 8); rect(3, 14, 8, 7); rect(14, 14, 7, 7)
                line(17, 3, 17, 10); line(14, 7, 21, 7)
            }
            StudioGlyph.Key -> {
                drawCircle(color, radius = 4 * u, center = Offset(8 * u, 8 * u), style = Stroke(stroke))
                line(11, 11, 20, 20); line(15, 15, 18, 12); line(18, 18, 21, 15)
            }
            StudioGlyph.Back -> {
                line(19, 12, 5, 12); line(5, 12, 11, 6); line(5, 12, 11, 18)
            }
        }
    }
}
