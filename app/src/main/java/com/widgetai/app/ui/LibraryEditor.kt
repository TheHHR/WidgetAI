package com.widgetai.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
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
import androidx.compose.ui.Modifier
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
    edit: (T) -> Unit,
    duplicate: (T) -> Unit,
    pin: (T) -> Unit,
    delete: (T) -> Unit,
) {
    var deleting by remember { mutableStateOf<T?>(null) }
    StudioPage {
        when {
            widgets == null -> SupportingText("Loading library…")
            widgets.isEmpty() -> EmptyLibrary(openNew)
            else -> {
                Button(onClick = openNew, modifier = Modifier.fillMaxWidth()) { Text("New from sample") }
                widgets.forEach { widget ->
                    Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerLow) {
                        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(name(widget), style = MaterialTheme.typography.titleMedium)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(onClick = { edit(widget) }, enabled = !busy) { Text("Edit") }
                                TextButton(onClick = { pin(widget) }, enabled = !busy) { Text("Add to home screen") }
                                TextButton(onClick = { duplicate(widget) }, enabled = !busy) { Text("Duplicate") }
                                TextButton(onClick = { deleting = widget }, enabled = !busy) {
                                    Text("Delete", color = MaterialTheme.colorScheme.error)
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
        SectionTitle("Canvas preview")
        result.getOrNull()?.let { preview(it) }
        result.exceptionOrNull()?.message?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        if (json != previewJson) SupportingText("Refresh preview to check your JSON changes before saving.")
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
            supportingText = { Text("Local only. AI generation is not available in this build.") },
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
