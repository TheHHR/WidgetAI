package com.widgetai.app.data

import com.widgetai.app.runtime.CheckReport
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
    private val good = "widget({ render: () => Text('a') })"
    private fun reply(content: String) = buildJsonObject {
        putJsonArray("choices") { addJsonObject { putJsonObject("message") { put("content", content) } } }
        putJsonObject("usage") { put("prompt_tokens", 4); put("completion_tokens", 7); put("total_tokens", 11) }
    }.toString()

    // Application interceptor answers every call before DNS/TLS. No mock server, network or Android dependencies.
    private class Script(vararg script: Pair<Int, String>) {
        val requests = mutableListOf<Request>()
        val client = providerClient(5).newBuilder().addInterceptor { chain ->
            val request = chain.request()
            requests.add(request)
            val next = script.getOrNull(requests.lastIndex) ?: throw IOException("unexpected extra request")
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(next.first).message("fixture")
                .body(next.second.toResponseBody()).build()
        }.build()
        fun messages(index: Int) = Json.parseToJsonElement(Buffer().also { requests[index].body!!.writeTo(it) }.readUtf8()).jsonObject
            .getValue("messages").jsonArray.map { it.jsonObject.getValue("content").jsonPrimitive.content }
    }

    private val clean = CheckReport(emptyList(), emptyList())
    private fun generate(script: Script, existing: String? = null, prompt: String = "make it blue", check: suspend (String) -> CheckReport = { clean }) = runBlocking {
        WidgetGeneration.generate(WidgetGeneration.Provider(url, "widget-model", secret, mapOf("X-Private" to secret), 5, script.client), "THE GUIDE", prompt, existing, check)
    }

    @Test fun sendsGuideRequestAndCurrentCodeWithCredentialsOnlyInHeaders() {
        val script = Script(200 to reply("Sure!\n```js\n$good\n```\nEnjoy"))
        val result = generate(script, existing = "widget(old)")
        assertEquals(good, result.code)
        assertEquals(GenerationUsage(4, 7, 11), result.usage)
        assertEquals("", result.notes)
        val request = script.requests.single()
        assertEquals("https://private.invalid/gateway/v1/chat/completions", request.url.toString())
        assertTrue(request.body!!.isOneShot())
        assertEquals("Bearer $secret", request.header("Authorization"))
        assertEquals(secret, request.header("X-Private"))
        val (system, user) = script.messages(0)
        assertEquals("THE GUIDE", system)
        assertTrue(user.contains("widget(old)") && user.contains("make it blue"))
        assertFalse(script.messages(0).toString().contains(secret))
    }

    @Test fun problemsGoBackUntilTheWidgetPasses() {
        val script = Script(200 to reply("bad"), 200 to reply(good))
        val result = generate(script) { if (it == good) clean else CheckReport(listOf("it is broken at line 3"), emptyList()) }
        assertEquals(good, result.code)
        val retry = script.messages(1)
        assertEquals(4, retry.size)
        assertEquals("bad", retry[2])
        assertTrue(retry[3].contains("it is broken at line 3"))
    }

    @Test fun keepsTheBestWorkingTryAndReportsWhatIsLeft() {
        val replies = Array(4) { 200 to reply("try$it") }
        val result = generate(Script(*replies)) { code ->
            when (code) { "try1" -> CheckReport(emptyList(), listOf("one")); "try3" -> CheckReport(listOf("dead"), emptyList()); else -> CheckReport(emptyList(), listOf("one", "two")) }
        }
        assertEquals("try1", result.code)
        assertTrue(result.notes.contains("one"))
        val e = assertThrows(WidgetGenerationException::class.java) { generate(Script(*replies)) { CheckReport(listOf("dead"), emptyList()) } }
        assertTrue(e.message!!.contains("dead"))
    }

    @Test fun laterFailureKeepsAWorkingWidget() {
        val result = generate(Script(200 to reply(good), 503 to "")) { CheckReport(emptyList(), listOf("a bit cramped")) }
        assertEquals(good, result.code)
        assertThrows(WidgetGenerationException::class.java) { generate(Script(200 to reply(good), 503 to "")) { CheckReport(listOf("dead"), emptyList()) } }
    }

    @Test fun findsTheProgramInWhateverTheModelWrote() {
        assertEquals(good, WidgetGeneration.extract(good))
        assertEquals(good, WidgetGeneration.extract("<think>```js\nwidget(no)\n```</think>\n$good"))
        assertEquals(good, WidgetGeneration.extract("```\nnpm install a-very-long-package-name-that-is-longer-than-it\n```\n```javascript\n$good\n```"))
        assertEquals(good, WidgetGeneration.extract("```js\n$good"))
    }

    @Test fun safeErrorsDoNotRetryRedirectsAuthOrBadRequests() {
        for (status in listOf(302, 401, 408, 429, 503, 504, 400)) {
            val script = Script(status to """{"error":{"message":"$secret"}}""")
            val e = assertThrows(WidgetGenerationException::class.java) { generate(script) }
            assertFalse(e.message!!.contains(secret))
            assertNull(e.cause)
            assertEquals(1, script.requests.size)
        }
    }

    @Test fun malformedOrOversizedResponsesFailWithoutLeakingContent() {
        for (body in listOf(secret, "[".repeat(1000), " ".repeat(1024 * 1024 + 1))) {
            val script = Script(200 to body)
            val e = assertThrows(WidgetGenerationException::class.java) { generate(script) }
            assertFalse(e.message!!.contains(secret))
            assertEquals(1, script.requests.size)
        }
    }

    @Test fun invalidInputsMakeNoCall() {
        val script = Script()
        assertThrows(WidgetGenerationException::class.java) { generate(script, prompt = " ") }
        assertThrows(WidgetGenerationException::class.java) { generate(script, prompt = "a".repeat(16_385)) }
        assertTrue(script.requests.isEmpty())
    }

    @Test fun cancellationCancelsOutstandingCall() = runBlocking {
        lateinit var pending: Call
        val calls = Call.Factory { request ->
            object : Call by providerClient(5).newCall(request) {
                override fun clone(): Call = providerClient(5).newCall(request)
                override fun enqueue(responseCallback: Callback) { pending = this }
            }
        }
        val job = launch(start = CoroutineStart.UNDISPATCHED) {
            WidgetGeneration.complete(WidgetGeneration.Provider(url, "m", null, emptyMap(), 5, calls), listOf("user" to "test"))
        }
        job.cancelAndJoin()
        assertTrue(pending.isCanceled())
    }
}
