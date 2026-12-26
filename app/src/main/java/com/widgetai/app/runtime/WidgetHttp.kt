package com.widgetai.app.runtime

import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.json.*
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response

/** fetch() for widgets and image downloads. Shares nothing with the AI provider client or its credentials. */
object WidgetHttp {
    private const val MAX_BODY = 4L * 1024 * 1024
    private val client = OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).callTimeout(30, TimeUnit.SECONDS).build()

    suspend fun fetch(args: JsonObject): JsonObject {
        val method = args["method"]?.jsonPrimitive?.contentOrNull ?: "GET"
        val (status, headers, body) = exchange(args["url"]?.jsonPrimitive?.contentOrNull.orEmpty(), method, args["headers"] as? JsonObject, args["body"]?.jsonPrimitive?.contentOrNull)
        return buildJsonObject {
            put("status", status)
            putJsonObject("headers") { headers.forEach { (name, value) -> put(name.lowercase(), value) } }
            put("body", body.decodeToString())
        }
    }

    suspend fun bytes(url: String): ByteArray? = try {
        exchange(url, "GET", null, null).takeIf { it.first in 200..299 }?.third
    } catch (_: HostException) { null }

    private suspend fun exchange(url: String, method: String, headers: JsonObject?, body: String?): Triple<Int, Map<String, String>, ByteArray> {
        val request = try {
            Request.Builder().url(url).header("User-Agent", "Mozilla/5.0 (Linux; Android) WidgetAI").apply {
                headers?.forEach { (name, value) -> header(name, value.jsonPrimitive.content) }
                method(method, if (method == "GET" || method == "HEAD") null else body.orEmpty().toRequestBody(null))
            }.build()
        } catch (_: IllegalArgumentException) {
            throw HostException("fetch needs a full http(s) address and valid headers. Got: ${url.take(120)}")
        }
        val result = suspendCancellableCoroutine<Result<Triple<Int, Map<String, String>, ByteArray>>> { cont ->
            val call = client.newCall(request)
            cont.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) = cont.resume(Result.failure(e))
                override fun onResponse(call: Call, response: Response) = cont.resume(runCatching {
                    response.use {
                        val source = it.body!!.source()
                        if (source.request(MAX_BODY + 1)) throw IOException("the reply is larger than 4 MB")
                        Triple(it.code, it.headers.toMap(), source.readByteArray())
                    }
                })
            })
        }
        return result.getOrElse { throw HostException("Could not reach ${request.url.host}: ${it.message?.take(120)}") }
    }
}
