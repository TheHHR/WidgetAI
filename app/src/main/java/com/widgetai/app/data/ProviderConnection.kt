package com.widgetai.app.data

import android.util.JsonReader
import android.util.JsonToken
import android.util.MalformedJsonException
import java.io.EOFException
import java.io.IOException
import java.io.StringReader
import java.net.SocketTimeoutException
import java.net.URI
import java.util.Locale
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLException
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.ResponseBody
import okhttp3.ResponseBody.Companion.toResponseBody
import retrofit2.Response
import retrofit2.Retrofit
import retrofit2.http.GET
import retrofit2.http.HeaderMap
import retrofit2.http.Streaming
import retrofit2.http.Url

const val DEFAULT_API_ENDPOINT = ""
const val DEFAULT_API_MODEL = ""
const val DEFAULT_API_TIMEOUT_SECONDS = 15
const val MIN_API_TIMEOUT_SECONDS = 5
const val MAX_API_TIMEOUT_SECONDS = 60

data class ConnectionTestResult(val success: Boolean, val message: String, val httpStatus: Int? = null)

internal class ProviderValidationException(message: String) : IllegalArgumentException(message)

internal object ProviderValidation {
    private inline fun requireValid(condition: Boolean, message: () -> String) {
        if (!condition) throw ProviderValidationException(message())
    }

    private val headerName = Regex("[A-Za-z0-9!#$%&'*+.^_`|~-]{1,64}")
    private val reserved = setOf(
        "accept", "accept-encoding", "authorization", "connection", "content-encoding", "content-length",
        "content-type", "cookie", "expect", "host", "http2-settings", "keep-alive", "te", "trailer",
        "transfer-encoding", "upgrade", "user-agent",
    )

    fun endpoint(value: String): HttpUrl {
        val text = value.trim()
        val uri = if (text.length <= 2048) runCatching { URI(text) }.getOrNull() else null
        val url = if (uri != null && uri.scheme.equals("https", ignoreCase = true) &&
            !uri.rawAuthority.isNullOrEmpty() && '@' !in uri.rawAuthority &&
            uri.rawQuery == null && uri.rawFragment == null
        ) text.toHttpUrlOrNull() else null
        if (url == null || !url.isHttps) {
            throw ProviderValidationException("Enter an HTTPS base URL without credentials, query, or fragment.")
        }
        val path = url.encodedPath.trimEnd('/')
        return if (path.isEmpty()) url.newBuilder().encodedPath("/").build()
        else url.newBuilder().encodedPath(path).build()
    }

    fun model(value: String): String {
        val model = value.trim()
        requireValid(model.length in 1..200 && model.none { it.isWhitespace() || Character.isISOControl(it) }) {
            "Enter a model ID of 1–200 characters without spaces or control characters."
        }
        return model
    }

    fun providerName(value: String): String {
        val name = value.trim()
        requireValid(name.length <= 80 && name.none { Character.isISOControl(it) || it == '\u2028' || it == '\u2029' }) {
            "Enter a single-line provider name of at most 80 characters."
        }
        return name
    }

    fun timeout(seconds: Int): Int {
        requireValid(seconds in MIN_API_TIMEOUT_SECONDS..MAX_API_TIMEOUT_SECONDS) {
            "Enter a timeout between $MIN_API_TIMEOUT_SECONDS and $MAX_API_TIMEOUT_SECONDS seconds."
        }
        return seconds
    }

    fun key(value: String): String {
        val key = value.trim()
        requireValid(key.length in 1..4096 && key.all { it in '!'..'~' }) { "Enter a valid API key without spaces or control characters." }
        return key
    }

    fun headers(values: Map<String, String>): Map<String, String> {
        requireValid(values.size <= 8) { "Use at most 8 custom headers." }
        val seen = mutableSetOf<String>()
        return buildMap {
            for ((name, value) in values) {
                val lower = name.lowercase(Locale.ROOT)
                requireValid(headerName.matches(name) && lower !in reserved && !lower.startsWith("proxy-") &&
                    !lower.startsWith("sec-") && seen.add(lower)
                ) { "Custom header names must be valid, unique, and not reserved." }
                requireValid(value.length in 1..2048 && value.all { it in ' '..'~' } && value == value.trim()) {
                    "Custom header values must be 1–2048 printable ASCII characters without surrounding spaces."
                }
                put(name, value)
            }
        }
    }
}

internal object ProviderConnection {
    private const val MAX_RESPONSE_BYTES = 1024L * 1024L
    private class ModelListTooLarge(val status: Int) : IOException()

    private interface Api {
        @Streaming
        @GET
        suspend fun models(@Url url: HttpUrl, @HeaderMap headers: Map<String, String>): Response<ResponseBody>
    }

    private val client = OkHttpClient.Builder()
        .followRedirects(false)
        .followSslRedirects(false)
        .retryOnConnectionFailure(false)
        .connectTimeout(0, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.SECONDS)
        .addInterceptor { chain ->
            val request = chain.request()
            check(request.url.isHttps)
            val response = chain.proceed(request)
            // Read on OkHttp's dispatcher while cancellation still cancels the call.
            val bytes = response.body?.use { body ->
                // Retrofit buffers error bodies itself, even with @Streaming. Give it none.
                if (!response.isSuccessful) return@use ByteArray(0)
                val source = body.source()
                if (source.request(MAX_RESPONSE_BYTES + 1)) throw ModelListTooLarge(response.code)
                source.readByteArray()
            } ?: ByteArray(0)
            response.newBuilder().body(bytes.toResponseBody()).build()
        }
        .build()

    private fun api(timeoutSeconds: Int): Api = Retrofit.Builder()
        .baseUrl("https://example.invalid/")
        .callFactory { request ->
            client.newCall(request).apply { timeout().timeout(timeoutSeconds.toLong(), TimeUnit.SECONDS) }
        }
        .build().create(Api::class.java)

    // ponytail: read-only /models probe; providers without model listing need a separately opted-in test.
    suspend fun test(
        endpoint: HttpUrl,
        model: String,
        key: String?,
        customHeaders: Map<String, String>,
        timeoutSeconds: Int,
    ): ConnectionTestResult {
        return try {
            val url = endpoint.newBuilder().addPathSegment("models").build()
            val headers = buildMap {
                putAll(customHeaders)
                put("Accept", "application/json")
                if (key != null) put("Authorization", "Bearer $key")
            }
            val response = api(timeoutSeconds).models(url, headers)
            val status = response.code()
            if (!response.isSuccessful) {
                response.errorBody()?.close()
                failure(
                    when (status) {
                        in 300..399 -> "Provider returned a redirect. Enter its final HTTPS base URL."
                        401, 403 -> "Provider rejected access. Check the API key and custom headers."
                        404, 405, 501 -> "Provider does not expose GET /models at this base URL."
                        429 -> "Provider rate limit or quota reached. Try again later."
                        in 500..599 -> "Provider returned a server error. Try again later."
                        else -> "Provider rejected the connection test (HTTP $status)."
                    },
                    status,
                )
            } else {
                when (response.body()?.use { listsModel(it.source().readUtf8(), model) }) {
                    true -> ConnectionTestResult(true, "Connected. Provider lists the configured model.", status)
                    false -> failure("Connected, but the provider did not list the configured model.", status)
                    null -> failure("Provider did not return a valid model list.", status)
                }
            }
        } catch (e: ModelListTooLarge) {
            failure("Provider model list is too large to test.", e.status)
        } catch (_: SSLException) {
            failure("Could not establish a trusted HTTPS connection to the provider.")
        } catch (_: SocketTimeoutException) {
            failure("Provider connection timed out.")
        } catch (_: java.io.InterruptedIOException) {
            failure("Provider connection timed out or was interrupted.")
        } catch (_: IOException) {
            failure("Could not reach the provider. Check the base URL and your network.")
        } catch (_: SecurityException) {
            failure("Network access is unavailable to this app.")
        }
    }

    private fun listsModel(json: String, model: String): Boolean? {
        return try {
            readModelList(json, model)
        } catch (_: MalformedJsonException) {
            null
        } catch (_: EOFException) {
            null
        } catch (_: IllegalStateException) {
            null
        }
    }

    private fun readModelList(json: String, model: String): Boolean? {
        return JsonReader(StringReader(json)).use { reader ->
            var seenData = false
            var found = false
            reader.beginObject()
            while (reader.hasNext()) {
                if (reader.nextName() != "data") {
                    reader.skipValue()
                    continue
                }
                if (seenData) return null
                seenData = true
                reader.beginArray()
                while (reader.hasNext()) {
                    var id: String? = null
                    reader.beginObject()
                    while (reader.hasNext()) {
                        if (reader.nextName() == "id") {
                            if (id != null || reader.peek() != JsonToken.STRING) return null
                            id = reader.nextString()
                        } else reader.skipValue()
                    }
                    reader.endObject()
                    if (id.isNullOrEmpty()) return null
                    if (id == model) found = true
                }
                reader.endArray()
            }
            reader.endObject()
            if (seenData && reader.peek() == JsonToken.END_DOCUMENT) found else null
        }
    }

    private fun failure(message: String, status: Int? = null) = ConnectionTestResult(false, message, status)
}
