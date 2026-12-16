package com.widgetai.app.ui

import android.os.SystemClock
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.widgetai.app.GenerationViewModel
import com.widgetai.app.data.SavedWidget
import com.widgetai.app.data.StudioSettings
import com.widgetai.app.renderer.WidgetPreview
import com.widgetai.app.spec.WidgetSpecException
import com.widgetai.app.spec.WidgetSpecParser
import kotlinx.coroutines.delay

@Composable
internal fun GenerationScreen(
    source: SavedWidget?,
    settings: StudioSettings,
    openApi: () -> Unit,
    onSaved: () -> Unit,
) {
    val model: GenerationViewModel = viewModel(key = "generation:${source?.id ?: 0L}")
    val draft by model.draft.collectAsStateWithLifecycle()
    LaunchedEffect(model, source?.id) { model.start(source) }
    LaunchedEffect(draft.saved) { if (draft.saved) onSaved() }
    val preview = remember(draft.previewJson) {
        try { draft.previewJson?.let(WidgetSpecParser::parse) } catch (_: WidgetSpecException) { null }
    }
    val refining = draft.previewJson != null
    val ready = settings.endpoint.isNotBlank() && settings.model.isNotBlank()
    var confirmReset by rememberSaveable { mutableStateOf(false) }
    var canceled by rememberSaveable(draft.prompt) { mutableStateOf(false) }

    StudioPage {
        SectionTitle(if (refining) "Refine your widget" else "Design a widget")
        if (refining) {
            SupportingText(if (draft.lastRequest == null) "Starting design · ${source?.title.orEmpty()}" else "Unsaved preview · review before saving")
            if (preview != null) WidgetPreview(preview, Modifier.fillMaxWidth())
            else Text("This design cannot be previewed.", color = MaterialTheme.colorScheme.error)
        } else SupportingText("Describe a layout, colors, and the text you want to see.")

        OutlinedTextField(
            value = draft.prompt, onValueChange = model::setPrompt, enabled = !draft.busy,
            label = { Text(if (refining) "What should change?" else "Design prompt") },
            placeholder = { Text(if (refining) "Make the heading blue and keep the layout." else "A charcoal card with a mint stripe and ‘Focus time’ in white.") },
            supportingText = { Text(if (refining) "Only requested changes should be made. Check the rest of the preview too." else "Up to 2,000 characters") },
            modifier = Modifier.fillMaxWidth(), minLines = 3, maxLines = 6,
        )
        Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.secondaryContainer) {
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(if (ready) "${settings.providerName.ifBlank { "Provider" }} · ${settings.model}" else "Connect your provider", style = MaterialTheme.typography.titleMedium)
                if (ready) Text(settings.endpoint, style = MaterialTheme.typography.bodySmall)
                Text("Your provider receives your prompt and, for edits, the widget JSON including its text. Your provider may charge for the request even if you cancel or it times out.", style = MaterialTheme.typography.bodyMedium)
                TextButton(onClick = openApi, enabled = !draft.busy) { Text("API settings") }
            }
        }
        if (draft.generating || draft.saving) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            if (draft.generating) {
                SupportingText("Waiting for provider…", Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                GenerationElapsed(settings.timeoutSeconds)
                OutlinedButton(onClick = { model.cancel(); canceled = true }) { Text("Cancel request") }
            } else SupportingText("Saving to library…", Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        } else {
            if (canceled) SupportingText("Request canceled. Your draft is unchanged.", Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            Button(onClick = { canceled = false; model.generate() }, enabled = ready && !draft.busy && draft.prompt.isNotBlank(), modifier = Modifier.fillMaxWidth()) {
                Text(if (refining) "Apply changes to preview" else "Generate preview")
            }
            draft.lastRequest?.let { last ->
                SupportingText("Last request: ${last.prompt}")
                OutlinedButton(onClick = { canceled = false; model.generate(repeatLast = true) }, enabled = ready && !draft.busy && draft.prompt.isBlank()) {
                    Text("Regenerate last preview")
                }
            }
        }
        draft.error?.let { message ->
            Text(message, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, color = MaterialTheme.colorScheme.error)
            if (message.contains("timed out", ignoreCase = true)) {
                TextButton(onClick = openApi) { Text("Review provider and timeout settings") }
            }
        }
        if (draft.lastRequest != null) {
            SupportingText("Preview usage: ${draft.usage ?: "Not reported by provider"}")
            SectionTitle("Keep this preview")
            SupportingText(if (source == null) "Save a local copy to your library." else "Save as a new library item. “${source.title}” will not be changed.")
            OutlinedTextField(value = draft.title, onValueChange = model::setTitle, label = { Text("Library name") },
                enabled = !draft.busy, singleLine = true, modifier = Modifier.fillMaxWidth())
            if (draft.prompt.isNotBlank()) SupportingText("Apply or clear your change request before saving.")
            Button(onClick = model::saveCopy, enabled = !draft.busy && preview != null && draft.title.isNotBlank() && draft.prompt.isBlank(), modifier = Modifier.fillMaxWidth()) {
                Text("Save as new widget")
            }
        }
        if (draft.lastRequest != null || draft.prompt.isNotEmpty() || draft.error != null) {
            TextButton(onClick = { confirmReset = true }, enabled = !draft.busy) { Text("Reset draft") }
        }
    }
    if (confirmReset) AlertDialog(
        onDismissRequest = { confirmReset = false }, title = { Text("Reset this draft?") },
        text = { Text("Discard unsaved changes and return to the starting design. Your library will not change.") },
        confirmButton = { TextButton(onClick = { confirmReset = false; canceled = false; model.reset() }) { Text("Reset") } },
        dismissButton = { TextButton(onClick = { confirmReset = false }) { Text("Keep draft") } },
    )
}

@Composable
private fun GenerationElapsed(timeoutSeconds: Int) {
    val started = rememberSaveable { SystemClock.elapsedRealtime() }
    var seconds by remember { mutableStateOf((SystemClock.elapsedRealtime() - started) / 1000) }
    LaunchedEffect(started) {
        while (true) {
            delay(1000)
            seconds = (SystemClock.elapsedRealtime() - started) / 1000
        }
    }
    SupportingText("${seconds}s elapsed · ${timeoutSeconds}s per request")
}
