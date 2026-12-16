package com.widgetai.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import com.widgetai.app.renderer.WidgetPreview
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import com.widgetai.app.spec.WidgetSpecParser
import com.widgetai.app.spec.WidgetSpecException

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun <T> LibraryScreen(
    widgets: List<T>?,
    busy: Boolean,
    name: (T) -> String,
    openNew: () -> Unit,
    liveClock: () -> Unit,
    mediaControls: () -> Unit,
    edit: (T) -> Unit,
    duplicate: (T) -> Unit,
    pin: (T) -> Unit,
    delete: (T) -> Unit,
    refine: (T) -> Unit,
    specJson: (T) -> String,
) {
    var deleting by remember { mutableStateOf<T?>(null) }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier.widthIn(max = 640.dp).fillMaxWidth(),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    SectionTitle("Live widgets")
                    SupportingText("Open a design, save it, then add it to your home screen.")
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(liveClock) { Text("Live clock") }
                        OutlinedButton(mediaControls) { Text("Media controls") }
                    }
                }
            }
            item { SectionTitle("Saved widgets") }
            when {
                widgets == null -> item {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                        SupportingText("Loading library…")
                    }
                }
                widgets.isEmpty() -> item { EmptyLibrary(openNew) }
                else -> {
                    item { OutlinedButton(onClick = openNew, enabled = !busy) { Text("New from sample") } }
                    items(widgets) { widget ->
                        val json = specJson(widget)
                        val spec = remember(json) {
                            try { WidgetSpecParser.parse(json) } catch (_: WidgetSpecException) { null }
                        }
                        var menu by remember(widget) { mutableStateOf(false) }
                        Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerLow) {
                            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                                        Box(Modifier.size(96.dp, 68.dp).clearAndSetSemantics { }.padding(6.dp), contentAlignment = Alignment.Center) {
                                            if (spec != null) WidgetPreview(spec) else StudioIcon(StudioGlyph.Library)
                                        }
                                    }
                                    Column(Modifier.weight(1f)) {
                                        Text(name(widget), style = MaterialTheme.typography.titleMedium)
                                        SupportingText(spec?.let { "${it.width} × ${it.height}" } ?: "Preview unavailable")
                                    }
                                }
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    OutlinedButton(onClick = { edit(widget) }, enabled = !busy) { Text("Edit") }
                                    TextButton(onClick = { refine(widget) }, enabled = !busy) { Text("Refine with AI") }
                                    Box {
                                        TextButton(onClick = { menu = true }, enabled = !busy) { Text("More") }
                                        DropdownMenu(expanded = menu && !busy, onDismissRequest = { menu = false }) {
                                            DropdownMenuItem(text = { Text("Add to home screen") }, onClick = { menu = false; pin(widget) })
                                            DropdownMenuItem(text = { Text("Duplicate") }, onClick = { menu = false; duplicate(widget) })
                                            DropdownMenuItem(text = { Text("Delete", color = MaterialTheme.colorScheme.error) }, onClick = { menu = false; deleting = widget })
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    deleting?.let { widget ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Delete widget?") },
            text = { Text("“${name(widget)}” will be removed from your local library.") },
            confirmButton = { TextButton(onClick = { deleting = null; delete(widget) }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Cancel") } },
        )
    }
}

@Composable
internal fun EditorScreen(
    initialName: String,
    initialPrompt: String,
    initialJson: String,
    busy: Boolean,
    preview: @Composable (com.widgetai.app.spec.WidgetSpec) -> Unit,
    save: (String, String, String) -> Unit,
) {
    var name by rememberSaveable { mutableStateOf(initialName) }
    var prompt by rememberSaveable { mutableStateOf(initialPrompt) }
    var json by rememberSaveable { mutableStateOf(initialJson) }
    var previewJson by rememberSaveable { mutableStateOf(initialJson) }
    val result = remember(previewJson) {
        try { Result.success(WidgetSpecParser.parse(previewJson)) }
        catch (error: WidgetSpecException) { Result.failure(error) }
    }
    StudioPage {
        Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerLow) {
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                SectionTitle("Canvas preview")
                result.fold(
                    onSuccess = { spec ->
                        preview(spec)
                        SupportingText("${spec.width} × ${spec.height} · ${spec.layers.size} ${if (spec.layers.size == 1) "layer" else "layers"}")
                    },
                    onFailure = { error ->
                        Text("Preview unavailable", style = MaterialTheme.typography.titleMedium)
                        Text(error.message ?: "Check the widget JSON below.", color = MaterialTheme.colorScheme.error)
                    },
                )
                if (json != previewJson) SupportingText("Refresh the preview below to see your changes.")
            }
        }
        SectionTitle("Widget details")
        OutlinedTextField(
            value = name,
            onValueChange = { name = it.take(80) },
            label = { Text("Name") },
            singleLine = true,
            enabled = !busy,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = prompt,
            onValueChange = { prompt = it.take(2000) },
            label = { Text("Design notes") },
            supportingText = { Text("Saved with this widget on this device.") },
            maxLines = 4,
            enabled = !busy,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = json,
            onValueChange = { if (it.length <= WidgetSpecParser.MAX_INPUT_CHARS) json = it },
            label = { Text("Widget JSON") },
            textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
            minLines = 5,
            maxLines = 12,
            isError = json == previewJson && result.isFailure,
            enabled = !busy,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedButton(onClick = { previewJson = json }, enabled = !busy && json != previewJson) { Text("Refresh preview") }
        Button(
            onClick = { save(name.trim(), prompt.trim(), json) },
            enabled = !busy && name.isNotBlank() && json == previewJson && result.isSuccess,
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Save widget") }
    }
}
