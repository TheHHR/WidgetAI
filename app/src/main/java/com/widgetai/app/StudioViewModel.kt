package com.widgetai.app

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.widgetai.app.data.AppPreferences
import com.widgetai.app.data.SavedWidget
import com.widgetai.app.data.StudioSettings
import com.widgetai.app.data.WidgetGenerationException
import com.widgetai.app.data.WidgetRepository
import com.widgetai.app.spec.WidgetSpecParser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class WidgetApplication : Application() {
    internal val settings by lazy { AppPreferences.get(this) }
    internal val widgets by lazy { WidgetRepository.get(this) }
}

internal data class GenerationRequest(val prompt: String, val baseJson: String?)

internal data class GenerationDraft(
    val title: String = "My widget",
    val prompt: String = "",
    val previewJson: String? = null,
    val lastRequest: GenerationRequest? = null,
    val usage: String? = null,
    val error: String? = null,
    val generating: Boolean = false,
    val saving: Boolean = false,
    val saved: Boolean = false,
) {
    val busy get() = generating || saving || saved
}

/** Scoped to one generation back stack entry; rotation never resends a request. */
internal class GenerationViewModel(application: Application) : AndroidViewModel(application) {
    private val container = application as WidgetApplication
    private val _draft = MutableStateFlow(GenerationDraft())
    val draft = _draft.asStateFlow()
    private var initial: GenerationDraft? = null
    private var job: Job? = null

    fun start(source: SavedWidget?) {
        if (initial != null) return
        val seed = if (source == null) GenerationDraft() else GenerationDraft(
            title = "${source.title.take(110)} (copy)", previewJson = source.specJson,
        )
        initial = seed
        _draft.value = seed
    }

    fun setPrompt(text: String) {
        if (!_draft.value.busy && text.length <= 2000) _draft.value = _draft.value.copy(prompt = text, error = null)
    }

    fun setTitle(text: String) {
        if (!_draft.value.busy && text.length <= 120) _draft.value = _draft.value.copy(title = text)
    }

    fun cancel() {
        job?.cancel()
        _draft.value = _draft.value.copy(generating = false)
    }

    fun reset() {
        if (_draft.value.saving || _draft.value.saved) return
        cancel()
        initial?.let { _draft.value = it }
    }

    fun generate(repeatLast: Boolean = false) {
        val current = _draft.value
        if (initial == null || current.busy) return
        val request = if (repeatLast) current.lastRequest ?: return else GenerationRequest(current.prompt.trim(), current.previewJson)
        if (request.prompt.isBlank()) return
        _draft.value = current.copy(generating = true, error = null)
        job = viewModelScope.launch {
            try {
                val result = container.settings.generateWidget(request.prompt, request.baseJson)
                ensureActive()
                WidgetSpecParser.parse(result.specJson)
                _draft.value = current.copy(
                    previewJson = result.specJson, lastRequest = request, usage = result.usageDescription,
                    prompt = if (repeatLast) current.prompt else "", error = null,
                )
            } catch (e: CancellationException) {
                // A provider's own timeout need not cancel our outer job.
                ensureActive()
                _draft.value = current.copy(error = "Request stopped before a preview was ready. You can retry.")
            } catch (e: Exception) {
                ensureActive()
                _draft.value = current.copy(error = if (e is WidgetGenerationException) e.message ?: "Check your provider settings."
                    else "Could not generate a valid preview. Check your prompt and provider settings, then retry.")
            }
        }
    }

    fun saveCopy() {
        val current = _draft.value
        val json = current.previewJson ?: return
        val request = current.lastRequest ?: return
        if (current.busy || current.title.isBlank() || current.prompt.isNotBlank()) return
        _draft.value = current.copy(saving = true, error = null)
        viewModelScope.launch {
            try {
                container.widgets.create(current.title, json, request.prompt)
                _draft.value = current.copy(saved = true, error = null)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _draft.value = current.copy(error = if (e is IllegalArgumentException) e.message ?: "Check the widget name."
                    else "Could not save this widget. Your preview is still here.")
            }
        }
    }
}

class StudioViewModel(application: Application) : AndroidViewModel(application) {
    private val container = application as WidgetApplication
    private val settings = container.settings
    private val library = container.widgets
    private val notices = Channel<String>(Channel.CONFLATED)
    val messages = notices.receiveAsFlow()
    private val working = MutableStateFlow(false)
    val busy = working.asStateFlow()
    val preferences = settings.settings.catch { notices.trySend("Could not read device settings.") }
        .stateIn(viewModelScope, SharingStarted.Eagerly, StudioSettings())
    val widgets: StateFlow<List<SavedWidget>?> = library.widgets.catch { notices.trySend("Could not read the widget library.") }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    fun setTheme(value: Boolean?) = action("Could not save theme.") { settings.setTheme(value) }
    fun setDynamic(value: Boolean) = action("Could not save wallpaper colors setting.") { settings.setDynamicColor(value) }

    fun saveApi(name: String, endpoint: String, model: String, timeout: Int, key: String?, headers: Map<String, String>?, saved: () -> Unit) =
        action("Could not save API settings.") {
            settings.saveApi(endpoint, model, key, headers, providerName = name, timeoutSeconds = timeout)
            saved()
            notices.trySend("API settings saved.")
        }

    fun clearKey() = action("Could not remove the saved API key.") { settings.clearApiKey() }
    fun clearHeaders() = action("Could not remove the saved headers.") { settings.clearCustomHeaders() }
    fun testConnection() = action("Could not test the connection.") { notices.trySend(settings.testConnection().message) }

    fun saveWidget(id: Long, name: String, prompt: String, json: String, saved: () -> Unit) = action("Could not save widget.") {
        if (id == 0L) library.create(name, json, prompt)
        else if (!library.update(id, name, json, prompt)) {
            notices.trySend("Widget no longer exists.")
            return@action
        }
        saved()
        notices.trySend("Widget saved.")
    }

    fun duplicate(id: Long) = action("Could not duplicate widget.") {
        notices.trySend(if (library.duplicate(id) != null) "Widget duplicated." else "Widget no longer exists.")
    }

    fun delete(id: Long) = action("Could not delete widget.") {
        notices.trySend(if (library.delete(id)) "Widget deleted." else "Widget no longer exists.")
    }

    private fun action(failure: String, block: suspend () -> Unit) {
        if (!working.compareAndSet(expect = false, update = true)) return
        viewModelScope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: IllegalArgumentException) {
                notices.trySend(e.message ?: failure)
            } catch (_: Exception) {
                notices.trySend(failure)
            } finally {
                working.value = false
            }
        }
    }
}
