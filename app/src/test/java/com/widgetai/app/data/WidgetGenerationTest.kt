package com.widgetai.app.data

import com.widgetai.app.spec.SAMPLE_WIDGET_JSON
import java.io.IOException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.*
import org.junit.Test

class WidgetGenerationTest {
    private val url = ProviderValidation.endpoint("https://private.invalid/gateway/v1/")
    private val secret = "do-not-display"
    private val unsupported = """{"error":{"message":"response_format is not supported"}}"""
    private fun reply(content: String) = buildJsonObject {
        putJsonArray("choices") { addJsonObject { putJsonObject("message") { put("content", content) } } }
        putJsonObject("usage") { put("prompt_tokens", 4); put("completion_tokens", 7); put("total_tokens", 11) }
    }.toString()

    // Application interceptor answers every call before DNS/TLS. No mock server, network or Android dependencies.
    private class Script(vararg script: Pair<Int, String>) {
        val requests = mutableListOf<Request>()
        val client = WidgetGeneration.client.newBuilder().addInterceptor { chain ->
            val request = chain.request()
            requests.add(request)
            val next = script.getOrNull(requests.lastIndex) ?: throw IOException("unexpected extra request")
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(next.first).message("fixture")
                .body(next.second.toResponseBody()).build()
        }.build()
        fun json(index: Int) = Json.parseToJsonElement(Buffer().also { requests[index].body!!.writeTo(it) }.readUtf8()).jsonObject
    }

    private fun generate(script: Script, existing: String? = null, prompt: String = "make it blue") = runBlocking {
        WidgetGeneration.generate(url, "widget-model", secret, mapOf("X-Private" to secret), 5, prompt, existing, script.client)
    }

    @Test fun modifyUsesSavedPathAndValidJsonAcrossFallbackAndCorrection() {
        val script = Script(400 to unsupported, 200 to reply("{\"code\":\"never-run\"}"), 200 to reply(SAMPLE_WIDGET_JSON))
        val result = generate(script, SAMPLE_WIDGET_JSON, "quote: \"hello\"\nblue")
        assertEquals(SAMPLE_WIDGET_JSON, result.specJson)
        assertEquals(GenerationUsage(4, 7, 11), result.usage)
        assertEquals(3, script.requests.size)
        assertFalse(script.client.followRedirects)
        assertFalse(script.client.followSslRedirects)
        for (request in script.requests) {
            assertEquals("https://private.invalid/gateway/v1/chat/completions", request.url.toString())
            assertEquals("POST", request.method)
            assertTrue(request.body!!.isOneShot())
            assertEquals("Bearer $secret", request.header("Authorization"))
            assertEquals(secret, request.header("X-Private"))
        }
        val first = script.json(0)
        assertEquals("json_object", first.getValue("response_format").jsonObject.getValue("type").jsonPrimitive.content)
        val user = first.getValue("messages").jsonArray[1].jsonObject.getValue("content").jsonPrimitive.content
        assertEquals(Json.parseToJsonElement(SAMPLE_WIDGET_JSON), Json.parseToJsonElement(user).jsonObject["currentWidget"])
        assertFalse(first.toString().contains(secret))
        assertFalse(script.json(1).containsKey("response_format"))
        assertFalse(script.json(2).containsKey("response_format"))
        assertEquals(3, script.json(2).getValue("messages").jsonArray.size)
        assertFalse(script.json(2).toString().contains("never-run"))
    }

    @Test fun generationWithoutExistingDesignOrTokenUsageIsSupported() {
        val envelope = Json.parseToJsonElement(reply(SAMPLE_WIDGET_JSON)).jsonObject
        val script = Script(200 to JsonObject(envelope - "usage").toString())
        val result = generate(script)
        assertEquals(SAMPLE_WIDGET_JSON, result.specJson)
        assertNull(result.usage)
        assertNull(result.usageDescription)
        assertFalse(script.json(0).toString().contains("currentWidget"))
        assertEquals(1, script.requests.size)
    }

    @Test fun invalidDesignGetsOnlyOneCorrection() {
        val script = Script(200 to reply(secret), 200 to reply(secret))
        val e = assertThrows(WidgetGenerationException::class.java) { generate(script) }
        assertTrue(e.message!!.contains("one correction"))
        assertFalse(e.message!!.contains(secret))
        assertNull(e.cause)
        assertEquals(2, script.requests.size)
    }

    @Test fun safeErrorsDoNotRetryRedirectsAuthOrUnrelatedBadRequests() {
        for (status in listOf(302, 401, 429, 503, 400)) {
            val script = Script(status to """{"error":{"message":"$secret"}}""")
            val e = assertThrows(WidgetGenerationException::class.java) { generate(script) }
            assertFalse(e.message!!.contains(secret))
            assertNull(e.cause)
            assertEquals(1, script.requests.size)
        }
    }

    @Test fun malformedOrOversizedResponsesFailWithoutLeakingContent() {
        for (body in listOf(secret, "[".repeat(1000), " ".repeat(128 * 1024 + 1))) {
            val script = Script(200 to body)
            val e = assertThrows(WidgetGenerationException::class.java) { generate(script) }
            assertFalse(e.message!!.contains(secret))
            assertEquals(1, script.requests.size)
        }
    }

    @Test fun invalidInputsMakeNoCall() {
        val script = Script()
        assertThrows(WidgetGenerationException::class.java) { generate(script, existing = secret) }
        assertThrows(WidgetGenerationException::class.java) { generate(script, prompt = " ") }
        assertThrows(WidgetGenerationException::class.java) { generate(script, prompt = "a".repeat(16_385)) }
        assertTrue(script.requests.isEmpty())
    }

    @Test fun cancellationCancelsOutstandingCall() = runBlocking {
        lateinit var pending: Call
        val calls = Call.Factory { request ->
            object : Call by WidgetGeneration.client.newCall(request) {
                override fun clone(): Call = WidgetGeneration.client.newCall(request)
                override fun enqueue(responseCallback: Callback) { pending = this }
            }
        }
        val job = launch(start = CoroutineStart.UNDISPATCHED) {
            WidgetGeneration.generate(url, "m", null, emptyMap(), 5, "test", null, calls)
        }
        job.cancelAndJoin()
        assertTrue(pending.isCanceled())
    }
}
