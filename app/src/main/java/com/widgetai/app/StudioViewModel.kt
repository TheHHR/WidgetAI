package com.widgetai.app

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.widgetai.app.data.AppPreferences
import com.widgetai.app.data.SavedWidget
import com.widgetai.app.data.StudioSettings
import com.widgetai.app.data.WidgetRepository
import kotlinx.coroutines.CancellationException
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
