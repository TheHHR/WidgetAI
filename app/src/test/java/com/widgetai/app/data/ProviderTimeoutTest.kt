package com.widgetai.app.data

import com.widgetai.app.runtime.CheckReport
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.*
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Test

class ProviderTimeoutTest {
    private val endpoint = ProviderValidation.endpoint("https://fixture.invalid/v1")

    // Local in-process mock terminates every request before DNS/TLS. No credentials or sockets.
    private fun fixture(seconds: Int, respond: (Call) -> Pair<Int, String>): OkHttpClient =
        providerClient(seconds).newBuilder().addInterceptor { chain ->
            val (code, body) = respond(chain.call())
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(code).message("fixture").body(body.toResponseBody()).build()
        }.build()

    private suspend fun models(seconds: Int, client: OkHttpClient) =
        ProviderConnection.test(endpoint, "m", null, emptyMap(), seconds, client)

    private suspend fun generate(seconds: Int, client: OkHttpClient) =
        WidgetGeneration.generate(WidgetGeneration.Provider(endpoint, "m", null, emptyMap(), seconds, client), "guide", "test", null, { CheckReport(emptyList(), emptyList()) })

    @Test fun settingsPreserveCustomChoicesButRetireOldDefault() {
        assertEquals(120, savedTimeout(null, null))
        assertEquals(120, savedTimeout(null, 15))
        assertEquals(120, savedTimeout(null, -1))
        assertEquals(120, savedTimeout(null, 601))
        assertEquals(120, savedTimeout(0, 30))
        for (n in listOf(5, 14, 16, 60)) assertEquals(n, savedTimeout(null, n))
        assertEquals(15, savedTimeout(15, 60))
        assertEquals(600, savedTimeout(600, null))
        val client = providerClient(120)
        assertEquals(30_000, client.connectTimeoutMillis)
        assertEquals(30_000, client.writeTimeoutMillis)
        assertEquals(120_000, client.readTimeoutMillis)
        assertEquals(120_000, client.callTimeoutMillis)
        assertFalse(client.retryOnConnectionFailure)
    }

    @Test(timeout = 45_000) fun bothOperationsReceiveResponsesLaterThanLegacyDeadline() = runBlocking {
        val timeout = DEFAULT_API_TIMEOUT_SECONDS
        val client = fixture(timeout) { call ->
            Thread.sleep(16_000)
            if (call.request().method == "GET") 401 to "" // Avoid Android JsonReader in plain JVM test.
            else 200 to """{"choices":[{"message":{"content":${JsonPrimitive("widget({})")}}}]}"""
        }
        val listing = async { models(timeout, client) }
        val widget = async { generate(timeout, client) }
        assertEquals(401, listing.await().httpStatus)
        assertEquals("widget({})", widget.await().code)
    }

    @Test(timeout = 15_000) fun stalledOperationsTimeOutWithoutReplay() = runBlocking {
        val count = AtomicInteger()
        val client = fixture(1) { call ->
            count.incrementAndGet()
            while (!call.isCanceled()) Thread.sleep(10)
            throw IOException("cancelled fixture")
        }
        val listing = async { models(1, client) }
        val completion = async {
            try { generate(1, client); error("unexpected completion") }
            catch (e: WidgetGenerationException) { e.message.orEmpty() }
        }
        val result = listing.await()
        assertFalse(result.success)
        assertNull(result.httpStatus)
        assertTrue(result.message.contains("GET /models") && result.message.contains("timed out"))
        val message = completion.await()
        assertTrue(message.contains("POST /chat/completions") && message.contains("timed out"))
        assertEquals(2, count.get())
    }

    @Test fun ambiguousTransportFailureDoesNotReplayGeneration() = runBlocking {
        val count = AtomicInteger()
        val client = fixture(5) {
            count.incrementAndGet()
            throw IOException("private transport details")
        }
        val message = try { generate(5, client); error("unexpected completion") }
            catch (e: WidgetGenerationException) { e.message.orEmpty() }
        assertFalse(message.contains("private"))
        assertEquals(1, count.get())
    }

    @Test fun gatewayDeadlineIsNotReportedAsDeviceTimeout() = runBlocking {
        val client = fixture(5) { 504 to "private provider diagnostics" }
        val result = models(5, client)
        assertEquals(504, result.httpStatus)
        assertTrue(result.message.contains("gateway"))
        val message = try { generate(5, client); error("unexpected completion") }
            catch (e: WidgetGenerationException) { e.message.orEmpty() }
        assertTrue(message.contains("HTTP 504") && message.contains("gateway"))
        assertFalse(message.contains("private"))
    }

    @Test(timeout = 15_000) fun cancellingModelProbeCancelsCallWithoutReportingNetworkError() = runBlocking {
        val started = CompletableDeferred<Call>()
        val release = CountDownLatch(1)
        val client = fixture(60) { call ->
            started.complete(call)
            release.await(10, TimeUnit.SECONDS)
            401 to ""
        }
        val result = async { models(60, client) }
        try {
            val call = started.await()
            result.cancelAndJoin()
            assertTrue(result.isCancelled)
            assertTrue(call.isCanceled())
        } finally { release.countDown() }
    }
}
