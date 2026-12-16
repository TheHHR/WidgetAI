package com.widgetai.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.widgetai.app.data.DEFAULT_API_TIMEOUT_SECONDS
import com.widgetai.app.data.MAX_API_TIMEOUT_SECONDS
import com.widgetai.app.data.MIN_API_TIMEOUT_SECONDS
import com.widgetai.app.data.StudioSettings

@Composable
internal fun ApiScreen(
    settings: StudioSettings,
    busy: Boolean,
    save: (String, String, String, Int, String?, Map<String, String>?, () -> Unit) -> Unit,
    clearKey: () -> Unit,
    clearHeaders: () -> Unit,
    test: () -> Unit,
) = key(settings.providerName, settings.endpoint, settings.model, settings.timeoutSeconds) {
    var name by rememberSaveable { mutableStateOf(settings.providerName) }
    var endpoint by rememberSaveable { mutableStateOf(settings.endpoint) }
    var model by rememberSaveable { mutableStateOf(settings.model) }
    var timeout by rememberSaveable { mutableStateOf(settings.timeoutSeconds.toString()) }
    // Never serialize draft credentials into SavedState or load old ones into fields.
    var apiKey by remember { mutableStateOf("") }
    var headerText by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var testing by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(busy) { if (!busy) testing = false }
    val dirty = name.trim() != settings.providerName || endpoint.trim() != settings.endpoint ||
        model.trim() != settings.model || timeout.toIntOrNull() != settings.timeoutSeconds ||
        apiKey.isNotBlank() || headerText.isNotBlank()
    StudioPage {
        Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = MaterialTheme.shapes.large) {
            Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(if (settings.keyConfigured) "API key saved" else "No API key saved", style = MaterialTheme.typography.titleMedium)
                Text("Connection tests only list models. AI requests send your instructions and the design being refined to this endpoint. Your provider may charge for them.")
            }
        }
        SectionTitle("Connection details")
        OutlinedTextField(name, { name = it.take(80) }, label = { Text("Provider name") }, singleLine = true,
            enabled = !busy, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(endpoint, { endpoint = it.take(2048) }, label = { Text("API base URL") },
            placeholder = { Text("https://api.example.com/v1") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            supportingText = { Text("Changing endpoints removes saved credentials unless you enter replacements.") },
            singleLine = true, enabled = !busy, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(model, { model = it.take(200) }, label = { Text("Model ID") }, singleLine = true,
            enabled = !busy, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(timeout, { if (it.length <= MAX_API_TIMEOUT_SECONDS.toString().length && it.all(Char::isDigit)) timeout = it },
            label = { Text("Provider request timeout (seconds)") },
            supportingText = { Text("$MIN_API_TIMEOUT_SECONDS–$MAX_API_TIMEOUT_SECONDS seconds for each generation or connection test (default: $DEFAULT_API_TIMEOUT_SECONDS). Allow more time for slower models.") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true,
            enabled = !busy, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(apiKey, { apiKey = it.take(4096) }, label = { Text(if (settings.keyConfigured) "Replace API key" else "API key") },
            visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            singleLine = true, enabled = !busy, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(headerText, { headerText = it.take(17_000) },
            label = { Text(if (settings.customHeadersConfigured) "Replace custom headers" else "Custom headers (optional)") },
            supportingText = { Text("One Name: value per line. Values are hidden and encrypted when saved.") },
            visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            maxLines = 4, enabled = !busy, modifier = Modifier.fillMaxWidth())
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        Button(
            onClick = {
                val seconds = timeout.toIntOrNull()
                try {
                    require(seconds != null) { "Enter a request timeout in seconds." }
                    val headers = headerText.takeUnless { it.isBlank() }?.let(::parseHeaderInput)
                    error = null
                    testing = false
                    save(name.trim(), endpoint.trim(), model.trim(), seconds, apiKey.trim().ifEmpty { null }, headers) {
                        apiKey = ""
                        headerText = ""
                    }
                } catch (e: IllegalArgumentException) { error = e.message }
            },
            enabled = !busy && dirty && endpoint.isNotBlank() && model.isNotBlank(),
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Save API settings") }
        OutlinedButton(onClick = { testing = true; test() }, enabled = !busy && !dirty && settings.endpoint.isNotBlank(), modifier = Modifier.fillMaxWidth()) {
            Text(if (testing && busy) "Testing connection (up to ${settings.timeoutSeconds}s)…" else "Test saved connection")
        }
        if (settings.keyConfigured) TextButton(onClick = { confirm = "API key" }, enabled = !busy) { Text("Remove saved key") }
        if (settings.customHeadersConfigured) TextButton(onClick = { confirm = "custom headers" }, enabled = !busy) { Text("Remove saved headers") }
    }
    if (confirm.isNotEmpty()) AlertDialog(
        onDismissRequest = { confirm = "" },
        title = { Text("Remove saved $confirm?") },
        text = { Text("This removes the encrypted credential from this device. Endpoint and model stay saved.") },
        confirmButton = {
            TextButton(onClick = {
                testing = false
                if (confirm == "API key") { apiKey = ""; clearKey() } else { headerText = ""; clearHeaders() }
                confirm = ""
            }) { Text("Remove") }
        },
        dismissButton = { TextButton(onClick = { confirm = "" }) { Text("Cancel") } },
    )
}

private fun parseHeaderInput(text: String): Map<String, String> = buildMap {
    val names = mutableSetOf<String>()
    for (line in text.lineSequence().filterNot { it.isBlank() }) {
        val delimiter = line.indexOf(':')
        require(delimiter > 0) { "Use Name: value for each custom header." }
        val name = line.substring(0, delimiter).trim()
        require(names.add(name.lowercase())) { "Custom header names must be unique." }
        put(name, line.substring(delimiter + 1).trim())
    }
}
