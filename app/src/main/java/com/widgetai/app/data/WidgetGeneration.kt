package com.widgetai.app.data

import com.widgetai.app.runtime.CheckReport
import com.widgetai.app.runtime.WidgetEngine
import java.io.IOException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.*
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.Response
import okio.BufferedSink

/** Optional provider-reported counters for this completion, not a billing record. */
data class GenerationUsage(val promptTokens: Long?, val completionTokens: Long?, val totalTokens: Long?)

/** [notes] lists what the checker still found after the last correction. Empty when everything passed. */
class GeneratedWidget internal constructor(val code: String, val usage: GenerationUsage?, val notes: String = "") {
    val usageDescription: String? get() = usage?.let {
        listOfNotNull(it.promptTokens?.let { n -> "$n input" }, it.completionTokens?.let { n -> "$n output" },
            it.totalTokens?.let { n -> "$n total" }).joinToString(", ", prefix = "Final completion: ", postfix = " tokens")
    }
}

/** Only app-authored messages, no raw provider payload, exception cause, or request details. */
class WidgetGenerationException internal constructor(message: String) : IllegalArgumentException(message)

/**
 * Asks the provider for widget code, tries it with [CheckReport] and sends what went wrong back. Small models rarely get
 * everything right at once, but they repair a named problem well.
 */
internal object WidgetGeneration {
    private const val MAX_PROMPT = 16_384
    private const val MAX_REQUEST = 512 * 1024
    private const val MAX_RESPONSE = 1024 * 1024L
    const val MAX_CORRECTIONS = 3
    private val mediaType = "application/json; charset=utf-8".toMediaType()
    private const val OPERATION = "Widget generation (POST /chat/completions)"

    suspend fun generate(provider: Provider, guide: String, prompt: String, existing: String?, check: suspend (String) -> CheckReport,
                         onProgress: (String) -> Unit = {}): GeneratedWidget {
        if (prompt.length > MAX_PROMPT || prompt.isBlank()) fail("Enter a design request of 1–$MAX_PROMPT characters.")
        val opening = listOf(
            "system" to guide,
            "user" to if (existing == null) "Build this widget: $prompt"
            else "Here is the current widget:\n\n$existing\n\nChange this and keep everything else as it is, including the names in state: $prompt\n\nReply with the complete new program.",
        )
        var messages = opening
        var best: Pair<GeneratedWidget, CheckReport>? = null
        for (attempt in 0..MAX_CORRECTIONS) {
            onProgress(if (attempt == 0) "Writing the widget…" else "Fixing what the check found, try $attempt of $MAX_CORRECTIONS…")
            val (reply, usage) = try {
                complete(provider, messages)
            } catch (e: WidgetGenerationException) {
                // A later request failing must not lose a widget that already works.
                best?.takeIf { it.second.blocking.isEmpty() }?.let { return it.first }
                throw e
            }
            val code = extract(reply)
            onProgress("Trying it out at every size…")
            val report = if (code.length > WidgetEngine.MAX_CODE_CHARS) CheckReport(listOf("The program is too long. Keep it under 300 lines"), emptyList()) else check(code)
            val candidate = GeneratedWidget(code, usage, report.text()) to report
            if (report.clean) return candidate.first
            val old = best
            if (old == null || rank(report) <= rank(old.second)) best = candidate
            // Only the latest try goes back, so the conversation does not outgrow a small model.
            messages = opening + listOf(
                "assistant" to code.take(WidgetEngine.MAX_CODE_CHARS),
                "user" to "The app tried your widget and found:\n${report.text()}\n\nFix every point, keep the rest, and reply with the complete corrected program only.",
            )
        }
        val (widget, report) = best!!
        if (report.blocking.isNotEmpty()) fail("The model could not make this work after $MAX_CORRECTIONS corrections. Last problem: ${report.blocking.first().take(300)}")
        return widget
    }

    private fun rank(report: CheckReport) = report.blocking.size * 100 + report.visual.size

    /** Models often wrap code in a fence or add a sentence, and reasoning models may think aloud first. */
    internal fun extract(reply: String): String {
        val text = reply.substringAfterLast("</think>")
        val fenced = Regex("```[a-zA-Z]*[ \t]*\n([\\s\\S]*?)(?:```|$)").findAll(text).map { it.groupValues[1] }
        return (fenced.filter { "widget(" in it }.maxByOrNull { it.length } ?: fenced.maxByOrNull { it.length } ?: text).trim()
    }

    class Provider(val endpoint: HttpUrl, val model: String, val key: String?, val headers: Map<String, String>, val timeout: Int, val calls: Call.Factory = providerClient(timeout))

    /** One Chat Completions request with (role, content) messages. */
    suspend fun complete(provider: Provider, messages: List<Pair<String, String>>): Pair<String, GenerationUsage?> {
        val timeout = provider.timeout
        if (!provider.endpoint.isHttps) fail("Configure an HTTPS provider first.")
        val url = provider.endpoint.newBuilder().addPathSegments("chat/completions").build()
        currentCoroutineContext().ensureActive()
        val payload = buildJsonObject {
            put("model", provider.model)
            putJsonArray("messages") { messages.forEach { (role, content) -> addJsonObject { put("role", role); put("content", content) } } }
        }.toString().encodeToByteArray()
        if (payload.size > MAX_REQUEST) fail("Request is too large. Shorten the prompt or design.")
        val request = Request.Builder().url(url).apply {
            provider.headers.forEach { (name, value) -> header(name, value) }
            header("Accept", "application/json")
            // Checking a draft takes long enough for a server to drop an idle connection, and this POST is never replayed.
            header("Connection", "close")
            provider.key?.let { header("Authorization", "Bearer $it") }
        }.post(object : RequestBody() {
            // Never replay a potentially billable POST automatically (including Retry-After: 0).
            override fun isOneShot() = true
            override fun contentType() = mediaType
            override fun contentLength() = payload.size.toLong()
            override fun writeTo(sink: BufferedSink) { sink.write(payload) }
        }).build()
        // Coroutine deadline also bounds time queued on OkHttp's dispatcher.
        val (status, body) = withTimeoutOrNull(timeout * 1000L) { exchange(provider.calls.newCall(request), timeout) }
            ?: fail(deadlineMessage(OPERATION, timeout))
        if (status !in 200..299) fail(when (status) {
            in 300..399 -> "Provider returned a redirect. Enter its final HTTPS base URL."
            401, 403 -> "Provider rejected access. Check saved credentials."
            404, 405 -> "Check the base URL, model ID and Chat Completions support."
            408, 504 -> "$OPERATION timed out at the provider or gateway (HTTP $status)."
            429 -> "Provider rate limit or quota reached. Try again later."
            in 500..599 -> "Provider returned a server error. Try again later."
            else -> "Provider rejected generation (HTTP $status). Check provider settings."
        })
        val envelope = objectOrNull(body) ?: fail("Provider did not return a valid Chat Completions response.")
        val reply = ((envelope["choices"] as? JsonArray)?.firstOrNull() as? JsonObject)?.get("message") as? JsonObject
        val content = reply?.string("content")?.takeIf { it.isNotBlank() } ?: fail("Provider did not return a widget completion.")
        return content to usage(envelope["usage"] as? JsonObject)
    }

    private fun JsonObject.string(key: String) = (get(key) as? JsonPrimitive)?.takeIf { it.isString }?.content

    private fun usage(obj: JsonObject?): GenerationUsage? {
        fun count(key: String) = (obj?.get(key) as? JsonPrimitive)?.takeUnless { it.isString }?.longOrNull?.takeIf { it >= 0 }
        val result = GenerationUsage(count("prompt_tokens"), count("completion_tokens"), count("total_tokens"))
        return result.takeUnless { it.promptTokens == null && it.completionTokens == null && it.totalTokens == null }
    }

    // Cap nesting before parsing the untrusted reply.
    private fun objectOrNull(body: String): JsonObject? {
        var depth = 0
        var quoted = false
        var escaped = false
        for (ch in body) {
            if (quoted) when {
                escaped -> escaped = false
                ch == '\\' -> escaped = true
                ch == '"' -> quoted = false
            } else when (ch) {
                '"' -> quoted = true
                '{', '[' -> if (++depth > 32) return null
                '}', ']' -> if (--depth < 0) return null
            }
        }
        return try { Json.parseToJsonElement(body) as? JsonObject } catch (_: SerializationException) { null }
    }

    private suspend fun exchange(call: Call, timeout: Int): Pair<Int, String> = suspendCancellableCoroutine { cont ->
        cont.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) = cont.resumeWithException(networkError(e, timeout))
            override fun onResponse(call: Call, response: Response) {
                try {
                    val result = response.use {
                        val source = it.body!!.source()
                        val body = when {
                            !it.isSuccessful -> ""
                            source.request(MAX_RESPONSE + 1) -> fail("Provider response exceeded the size limit.")
                            else -> source.readUtf8()
                        }
                        it.code to body
                    }
                    cont.resume(result)
                } catch (e: WidgetGenerationException) { cont.resumeWithException(e) }
                catch (e: IOException) { cont.resumeWithException(networkError(e, timeout)) }
            }
        })
    }

    private fun networkError(e: IOException, timeout: Int) = WidgetGenerationException(networkMessage(OPERATION, timeout, e))
    private fun fail(message: String): Nothing = throw WidgetGenerationException(message)
}
