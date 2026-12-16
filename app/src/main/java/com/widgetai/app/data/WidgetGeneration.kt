package com.widgetai.app.data

import com.widgetai.app.spec.WidgetSpecException
import com.widgetai.app.spec.WidgetSpecParser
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

class GeneratedWidget internal constructor(val specJson: String, val usage: GenerationUsage?) {
    val usageDescription: String? get() = usage?.let {
        listOfNotNull(it.promptTokens?.let { n -> "$n input" }, it.completionTokens?.let { n -> "$n output" },
            it.totalTokens?.let { n -> "$n total" }).joinToString(", ", prefix = "Final completion: ", postfix = " tokens")
    }
}

/** Only app-authored messages, no raw provider payload, exception cause, or request details. */
class WidgetGenerationException internal constructor(message: String) : IllegalArgumentException(message)

/** Declarative V1 data only. No arbitrary executable code, tools, remote assets, or actions. */
internal object WidgetGeneration {
    private const val MAX_PROMPT = 16_384
    private const val MAX_REQUEST = 256 * 1024
    private const val MAX_RESPONSE = 128 * 1024L
    private const val MAX_ERROR = 8 * 1024L
    private val mediaType = "application/json; charset=utf-8".toMediaType()
    private const val OPERATION = "Widget generation (POST /chat/completions)"
    private const val SYSTEM = """Return one complete V1 Canvas widget JSON object. No Markdown or executable code. For edits preserve everything not requested.
Design for one glance: make the requested content the focal point. Align related layers to one inset; leave generous margins and room around text. Use a contrasting ink against a quiet ground, at most one accent by default. Choose geometry that explains the subject or groups content; omit it if it merely fills space. No placeholder artwork, invented metadata, status, time or fake controls. The canvas scales uniformly, not responsively reflowed: use short lines, ample text boxes and shapes legible at half size.
For a working clock set feature to clock; for previous/play-pause/next controls use media. Put all layers in the upper half (y + height <= canvas height / 2); leave only the root background below for native UI. Omit feature for static designs.
Root fields: version (1), width and height (integers 1..512), background (#RRGGBB), layers (0..32 objects, back to front), optional feature. Each layer requires type (rect, oval or text), integer x,y >=0, positive integer width,height fully inside canvas, and color (#RRGGBB). Rect may add integer radius 0..256. Rect and oval may add gradient with startColor, endColor (both #RRGGBB) and direction (horizontal or vertical). For a static gradient background use a full-canvas rect first. Text requires nonblank single-line text (max 120 characters, no controls) and integer fontSize 8..96. No other fields, links, tools, scripts or live bindings."""

    suspend fun generate(endpoint: HttpUrl, model: String, key: String?, headers: Map<String, String>, timeout: Int,
                         prompt: String, existingJson: String?, calls: Call.Factory = providerClient(timeout)): GeneratedWidget {
        if (!endpoint.isHttps) fail("Configure an HTTPS provider first.")
        if (prompt.length > MAX_PROMPT || prompt.isBlank()) fail("Enter a design request of 1–$MAX_PROMPT characters.")
        if (existingJson != null) try {
            WidgetSpecParser.parse(existingJson)
        } catch (_: WidgetSpecException) {
            fail("The current design is not a valid V1 widget.")
        }
        val url = endpoint.newBuilder().addPathSegments("chat/completions").build()
        val user = buildJsonObject {
            put("request", prompt)
            existingJson?.let { put("currentWidget", Json.parseToJsonElement(it)) }
        }.toString()
        var jsonMode = true
        var correction: String? = null
        while (true) {
            currentCoroutineContext().ensureActive()
            val payload = buildJsonObject {
                put("model", model)
                if (jsonMode) putJsonObject("response_format") { put("type", "json_object") }
                putJsonArray("messages") {
                    add(message("system", SYSTEM))
                    add(message("user", user))
                    correction?.let { add(message("user", it)) }
                }
            }.toString().encodeToByteArray()
            if (payload.size > MAX_REQUEST) fail("Request is too large. Shorten the prompt or design.")
            val request = Request.Builder().url(url).apply {
                headers.forEach { (name, value) -> header(name, value) }
                header("Accept", "application/json")
                key?.let { header("Authorization", "Bearer $it") }
            }.post(object : RequestBody() {
                // Never replay a potentially billable POST automatically (including Retry-After: 0).
                override fun isOneShot() = true
                override fun contentType() = mediaType
                override fun contentLength() = payload.size.toLong()
                override fun writeTo(sink: BufferedSink) { sink.write(payload) }
            }).build()
            // Coroutine deadline also bounds time queued on OkHttp's dispatcher.
            val (status, body) = withTimeoutOrNull(timeout * 1000L) { exchange(calls.newCall(request), timeout) }
                ?: fail(deadlineMessage(OPERATION, timeout))
            if (status !in 200..299) {
                if (jsonMode && status in listOf(400, 422) && unsupportedMode(body)) {
                    jsonMode = false
                    continue
                }
                fail(when (status) {
                    in 300..399 -> "Provider returned a redirect. Enter its final HTTPS base URL."
                    401, 403 -> "Provider rejected access. Check saved credentials."
                    404, 405 -> "Check the base URL, model ID and Chat Completions support."
                    408, 504 -> "$OPERATION timed out at the provider or gateway (HTTP $status)."
                    429 -> "Provider rate limit or quota reached. Try again later."
                    in 500..599 -> "Provider returned a server error. Try again later."
                    else -> "Provider rejected generation (HTTP $status). Check provider settings."
                })
            }
            val envelope = objectOrNull(body) ?: fail("Provider did not return a valid Chat Completions response.")
            val choice = (envelope["choices"] as? JsonArray)?.firstOrNull() as? JsonObject
            val reply = choice?.get("message") as? JsonObject
            val content = reply?.string("content") ?: fail("Provider did not return a widget completion.")
            try {
                WidgetSpecParser.parse(content)
                return GeneratedWidget(content, usage(envelope["usage"] as? JsonObject))
            } catch (e: WidgetSpecException) {
                if (correction != null) fail("Provider returned an invalid V1 widget after one correction.")
                // Parser paths come only from the local schema; never echo provider output in a retry.
                correction = "The previous widget was invalid at ${e.path}. Regenerate the complete JSON object following the schema and original request."
            }
        }
    }

    private fun message(role: String, content: String) = buildJsonObject { put("role", role); put("content", content) }
    private fun JsonObject.string(key: String) = (get(key) as? JsonPrimitive)?.takeIf { it.isString }?.content

    private fun usage(obj: JsonObject?): GenerationUsage? {
        fun count(key: String) = (obj?.get(key) as? JsonPrimitive)?.takeUnless { it.isString }?.longOrNull?.takeIf { it >= 0 }
        val result = GenerationUsage(count("prompt_tokens"), count("completion_tokens"), count("total_tokens"))
        return result.takeUnless { it.promptTokens == null && it.completionTokens == null && it.totalTokens == null }
    }

    private fun unsupportedMode(body: String): Boolean {
        val error = objectOrNull(body)?.get("error") as? JsonObject ?: return false
        val reason = (error.string("message").orEmpty() + " " + error.string("code").orEmpty()).lowercase()
        return (error.string("param") == "response_format" || "response_format" in reason || "json_object" in reason) &&
            listOf("unsupported", "not support", "unknown", "unrecognized", "not permitted", "not allowed").any { it in reason }
    }

    // Cap nesting before parsing the untrusted outer envelope (widget parser separately caps its input).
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
                        val limit = when {
                            it.isSuccessful -> MAX_RESPONSE
                            it.code == 400 || it.code == 422 -> MAX_ERROR
                            else -> 0L
                        }
                        val source = it.body?.source()
                        val body = when {
                            limit == 0L || source == null -> ""
                            !source.request(limit + 1) -> source.readUtf8()
                            it.isSuccessful -> fail("Provider response exceeded the size limit.")
                            else -> ""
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
