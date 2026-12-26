package com.widgetai.app

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.widgetai.app.data.AppPreferences
import com.widgetai.app.data.SavedWidget
import com.widgetai.app.data.StudioSettings
import com.widgetai.app.data.WidgetGenerationException
import com.widgetai.app.data.WidgetRepository
import com.widgetai.app.runtime.DeviceHost
import com.widgetai.app.runtime.WidgetCheck
import com.widgetai.app.runtime.WidgetRuntime
import android.content.Context
import android.content.res.Configuration
import com.widgetai.app.launcher.WidgetUpdater
import android.hardware.camera2.CameraManager
import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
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
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class WidgetApplication : Application() {
    internal val settings by lazy { AppPreferences.get(this) }
    internal val widgets by lazy { WidgetRepository.get(this) }

    override fun onCreate() {
        super.onCreate()
        // Android reports the current torch state right after registering, and later changes made anywhere.
        try {
            getSystemService(CameraManager::class.java)?.registerTorchCallback(object : CameraManager.TorchCallback() {
                override fun onTorchModeChanged(cameraId: String, enabled: Boolean) { DeviceHost.torchOn = enabled }
            }, Handler(Looper.getMainLooper()))
        } catch (_: RuntimeException) {
            // Some devices have no working camera service. The torch then just reads as off.
        }
    }

    // shortcut: only while the process lives; otherwise a placed widget follows dark mode at its next refresh.
    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        WidgetUpdater.redrawAll(this)
    }
}

/** Ready-made widgets in assets/starters: file name to title. */
internal val STARTERS = listOf("tasks" to "Tasks", "water" to "Water", "weather" to "Weather", "agenda" to "Agenda", "media" to "Now playing", "controls" to "Phone controls", "clock" to "Clock")

internal data class GenerationRequest(val prompt: String, val base: String?)

internal data class GenerationDraft(
    val title: String = "My widget",
    val prompt: String = "",
    val code: String? = null,
    val lastRequest: GenerationRequest? = null,
    val usage: String? = null,
    val notes: String = "",
    val progress: String = "",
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
            title = "${source.title.take(110)} (copy)", code = source.code,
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
        val request = if (repeatLast) current.lastRequest ?: return else GenerationRequest(current.prompt.trim(), current.code)
        if (request.prompt.isBlank()) return
        _draft.value = current.copy(generating = true, error = null, progress = "")
        job = viewModelScope.launch {
            try {
                val guide = withContext(Dispatchers.IO) { WidgetRuntime.guide(container) }
                val result = container.settings.generateWidget(guide, request.prompt, request.base, { WidgetCheck.run(container, it) }) { step ->
                    // Progress arrives from another thread and may trail a cancellation.
                    _draft.update { if (it.generating) it.copy(progress = step) else it }
                }
                ensureActive()
                val name = withContext(Dispatchers.IO) { nameOf(container, result.code) }
                _draft.value = current.copy(
                    code = result.code, lastRequest = request, usage = result.usageDescription, notes = result.notes,
                    title = if (current.lastRequest == null && request.base == null && current.title == GenerationDraft().title) name ?: current.title else current.title,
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
        val code = current.code ?: return
        val request = current.lastRequest ?: return
        if (current.busy || current.title.isBlank() || current.prompt.isNotBlank()) return
        _draft.value = current.copy(saving = true, error = null)
        viewModelScope.launch {
            try {
                container.widgets.create(current.title, code, request.prompt)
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

private suspend fun nameOf(context: Context, code: String): String? = try {
    WidgetRuntime.engine(context).run(code, { _, _ -> kotlinx.serialization.json.JsonNull }, WidgetRuntime.env(context), emptyList()).name.takeIf { it.isNotBlank() }
} catch (_: IllegalArgumentException) { null }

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

    fun saveWidget(id: Long, name: String, prompt: String, code: String, saved: () -> Unit) = action("Could not save widget.") {
        if (id == 0L) library.create(name, code, prompt)
        else if (!library.update(id, name, code, prompt)) {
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
