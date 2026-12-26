package com.widgetai.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import com.widgetai.app.STARTERS
import com.widgetai.app.runtime.WidgetEngine

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun <T> LibraryScreen(
    widgets: List<T>?,
    busy: Boolean,
    name: (T) -> String,
    openNew: () -> Unit,
    openStarter: (String) -> Unit,
    edit: (T) -> Unit,
    duplicate: (T) -> Unit,
    pin: (T) -> Unit,
    delete: (T) -> Unit,
    refine: (T) -> Unit,
    code: (T) -> String,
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
                    SectionTitle("Start from a working widget")
                    SupportingText("Try one, change it, save it, then add it to your home screen.")
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        STARTERS.forEach { (file, title) -> OutlinedButton({ openStarter(file) }) { Text(title) } }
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
                    items(widgets) { widget ->
                        var menu by remember(widget) { mutableStateOf(false) }
                        Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerLow) {
                            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(name(widget), style = MaterialTheme.typography.titleMedium)
                                Box(Modifier.fillMaxWidth().clearAndSetSemantics { }, contentAlignment = Alignment.Center) { WidgetThumbnail(code(widget)) }
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    OutlinedButton(onClick = { pin(widget) }, enabled = !busy) { Text("Add to home screen") }
                                    TextButton(onClick = { refine(widget) }, enabled = !busy) { Text("Refine with AI") }
                                    Box {
                                        TextButton(onClick = { menu = true }, enabled = !busy) { Text("More") }
                                        DropdownMenu(expanded = menu && !busy, onDismissRequest = { menu = false }) {
                                            DropdownMenuItem(text = { Text("Edit code") }, onClick = { menu = false; edit(widget) })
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
    initialCode: String,
    busy: Boolean,
    save: (String, String, String) -> Unit,
) {
    var name by rememberSaveable { mutableStateOf(initialName) }
    var prompt by rememberSaveable { mutableStateOf(initialPrompt) }
    var code by rememberSaveable { mutableStateOf(initialCode) }
    var previewCode by rememberSaveable { mutableStateOf(initialCode) }
    // Null until the preview has run once.
    var works by remember(previewCode) { mutableStateOf<Boolean?>(null) }
    StudioPage {
        LivePreview(previewCode) { works = it == null }
        if (code != previewCode) SupportingText("Run the code below to see your changes.")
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
        Button(
            onClick = { save(name.trim(), prompt.trim(), code) },
            enabled = !busy && name.isNotBlank() && code == previewCode && works == true,
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Save widget") }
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
            value = code,
            onValueChange = { if (it.length <= WidgetEngine.MAX_CODE_CHARS) code = it },
            label = { Text("Widget code") },
            textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
            minLines = 5,
            maxLines = 24,
            isError = code == previewCode && works == false,
            enabled = !busy,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedButton(onClick = { previewCode = code }, enabled = !busy && code != previewCode) { Text("Run") }
    }
}
