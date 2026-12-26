package com.widgetai.app.data

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.widgetai.app.runtime.CheckReport
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

private val Context.studioDataStore by preferencesDataStore(name = "studio_settings")

data class StudioSettings(
    val darkOverride: Boolean? = null,
    val dynamicColor: Boolean = true,
    val endpoint: String = DEFAULT_API_ENDPOINT,
    val model: String = DEFAULT_API_MODEL,
    val keyConfigured: Boolean = false,
    val customHeadersConfigured: Boolean = false,
    val providerName: String = "",
    val timeoutSeconds: Int = DEFAULT_API_TIMEOUT_SECONDS,
)

class AppPreferences private constructor(context: Context) {
    private val store = context.applicationContext.studioDataStore

    val settings: Flow<StudioSettings> = store.data.map { prefs ->
        StudioSettings(
            darkOverride = prefs[THEME],
            dynamicColor = prefs[DYNAMIC] ?: true,
            endpoint = prefs.endpoint(),
            model = prefs.model(),
            keyConfigured = prefs[API_KEY] != null,
            customHeadersConfigured = prefs[HEADERS] != null,
            providerName = prefs[PROVIDER_NAME].orEmpty(),
            timeoutSeconds = prefs.timeoutSeconds(),
        )
    }.distinctUntilChanged()

    suspend fun setTheme(darkOverride: Boolean?) {
        store.edit { prefs ->
            if (darkOverride == null) prefs.remove(THEME) else prefs[THEME] = darkOverride
        }
    }

    suspend fun setDynamicColor(enabled: Boolean) {
        store.edit { it[DYNAMIC] = enabled }
    }

    /** Null keeps credentials on the same endpoint. Changing endpoint discards old credentials. */
    suspend fun saveApi(
        endpoint: String,
        model: String,
        newKey: String? = null,
        customHeaders: Map<String, String>? = null,
        providerName: String? = null,
        timeoutSeconds: Int? = null,
    ) = withContext(Dispatchers.IO) {
        val url = ProviderValidation.endpoint(endpoint).toString()
        val modelId = ProviderValidation.model(model)
        val key = newKey?.let(ProviderValidation::key)
        val headers = customHeaders?.let(ProviderValidation::headers)
        val name = providerName?.let(ProviderValidation::providerName)
        val timeout = timeoutSeconds?.let(ProviderValidation::timeout)
        store.edit { prefs ->
            if (prefs.endpoint() != url) {
                prefs.remove(API_KEY)
                prefs.remove(HEADERS)
            }
            prefs[ENDPOINT] = url
            prefs[MODEL] = modelId
            if (name != null) prefs[PROVIDER_NAME] = name
            if (timeout != null) {
                prefs[TIMEOUT] = timeout
                prefs.remove(LEGACY_TIMEOUT)
            }
            if (key != null) prefs[API_KEY] = ProviderSecretCipher.encrypt(url, API_KEY.name, key)
            if (headers != null) {
                if (headers.isEmpty()) prefs.remove(HEADERS)
                else prefs[HEADERS] = ProviderSecretCipher.encrypt(url, HEADERS.name, Json.encodeToString(headers))
            }
        }
        Unit
    }

    suspend fun clearApiKey() {
        store.edit { it.remove(API_KEY) }
    }

    suspend fun clearCustomHeaders() {
        store.edit { it.remove(HEADERS) }
    }

    /** One question to the saved provider, for widgets that use ai(). */
    suspend fun ask(system: String, prompt: String): String = withProvider { WidgetGeneration.complete(it, listOf("system" to system, "user" to prompt)).first }

    /** Sends the guide, this request and an optional existing widget to the saved provider. [check] tries each draft. */
    suspend fun generateWidget(guide: String, prompt: String, existing: String?, check: suspend (String) -> CheckReport, onProgress: (String) -> Unit): GeneratedWidget =
        withProvider { WidgetGeneration.generate(it, guide, prompt, existing, check, onProgress) }

    private suspend fun <T> withProvider(block: suspend (WidgetGeneration.Provider) -> T): T = withContext(Dispatchers.IO) {
        try {
            // One immutable snapshot: never combine a changed destination with old credentials.
            val prefs = store.data.first()
            val saved = prefs.endpoint()
            val url = ProviderValidation.endpoint(saved)
            val model = ProviderValidation.model(prefs.model())
            val timeout = ProviderValidation.timeout(prefs.timeoutSeconds())
            val key = prefs[API_KEY]?.let { ProviderValidation.key(ProviderSecretCipher.decrypt(saved, API_KEY.name, it)) }
            val headers = prefs[HEADERS]?.let {
                ProviderValidation.headers(Json.decodeFromString<Map<String, String>>(ProviderSecretCipher.decrypt(saved, HEADERS.name, it)))
            }.orEmpty()
            block(WidgetGeneration.Provider(url, model, key, headers, timeout))
        } catch (e: CancellationException) {
            throw e
        } catch (e: WidgetGenerationException) {
            throw e
        } catch (_: ProviderValidationException) {
            throw WidgetGenerationException("Check the saved HTTPS base URL, model ID and credentials in API settings.")
        } catch (_: Exception) {
            // Never attach a provider response, URL, request headers, or platform exception as a cause.
            throw WidgetGenerationException("Could not read saved provider settings. Check or replace them and retry.")
        }
    }

    /** Tests draft overrides without saving them. Endpoint changes never reuse saved credentials. */
    suspend fun testConnection(
        endpoint: String? = null,
        model: String? = null,
        newKey: String? = null,
        customHeaders: Map<String, String>? = null,
        providerName: String? = null,
        timeoutSeconds: Int? = null,
    ): ConnectionTestResult = withContext(Dispatchers.IO) {
        try {
            val prefs = store.data.first()
            val savedEndpoint = prefs.endpoint()
            val url = ProviderValidation.endpoint(endpoint ?: savedEndpoint)
            val modelId = ProviderValidation.model(model ?: prefs.model())
            providerName?.let(ProviderValidation::providerName)
            val timeout = ProviderValidation.timeout(timeoutSeconds ?: prefs.timeoutSeconds())
            val sameEndpoint = url.toString() == savedEndpoint
            val key = newKey?.let(ProviderValidation::key)
                ?: if (sameEndpoint) prefs[API_KEY]?.let {
                    ProviderValidation.key(ProviderSecretCipher.decrypt(savedEndpoint, API_KEY.name, it))
                } else null
            val headers = customHeaders?.let(ProviderValidation::headers)
                ?: if (sameEndpoint) prefs[HEADERS]?.let {
                    val json = ProviderSecretCipher.decrypt(savedEndpoint, HEADERS.name, it)
                    ProviderValidation.headers(Json.decodeFromString<Map<String, String>>(json))
                }.orEmpty() else emptyMap()
            ProviderConnection.test(url, modelId, key, headers, timeout)
        } catch (e: SecretStorageException) {
            ConnectionTestResult(false, e.message ?: "Saved provider credentials are unavailable.")
        } catch (_: SerializationException) {
            ConnectionTestResult(false, "Saved custom headers are unavailable. Replace or remove them and try again.")
        } catch (e: ProviderValidationException) {
            ConnectionTestResult(false, e.message ?: "Check provider settings.")
        } catch (_: IOException) {
            ConnectionTestResult(false, "Could not read provider settings on this device.")
        }
    }

    private fun Preferences.endpoint() = this[ENDPOINT] ?: DEFAULT_API_ENDPOINT
    private fun Preferences.model() = this[MODEL] ?: DEFAULT_API_MODEL
    private fun Preferences.timeoutSeconds() = savedTimeout(this[TIMEOUT], this[LEGACY_TIMEOUT])

    companion object {
        private val THEME = booleanPreferencesKey("dark_override")
        private val DYNAMIC = booleanPreferencesKey("dynamic_color")
        private val ENDPOINT = stringPreferencesKey("provider_endpoint")
        private val MODEL = stringPreferencesKey("provider_model")
        private val PROVIDER_NAME = stringPreferencesKey("provider_name")
        private val LEGACY_TIMEOUT = intPreferencesKey("provider_timeout_seconds")
        private val TIMEOUT = intPreferencesKey("provider_timeout_seconds_v2")
        private val API_KEY = stringPreferencesKey("provider_api_key_enc_v1")
        private val HEADERS = stringPreferencesKey("provider_headers_enc_v1")

        fun get(context: Context): AppPreferences = AppPreferences(context)
    }
}
