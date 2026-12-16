package com.widgetai.app.data

import java.io.IOException
import java.io.InterruptedIOException
import java.net.SocketTimeoutException
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLException
import okhttp3.OkHttpClient

const val DEFAULT_API_TIMEOUT_SECONDS = 120
const val MIN_API_TIMEOUT_SECONDS = 5
const val MAX_API_TIMEOUT_SECONDS = 600

// Older builds wrote 15 even when the user only saved unrelated provider fields.
internal fun savedTimeout(current: Int?, legacy: Int?): Int =
    current?.takeIf { it in MIN_API_TIMEOUT_SECONDS..MAX_API_TIMEOUT_SECONDS }
        ?: legacy?.takeIf { current == null && it in 5..60 && it != 15 }
        ?: DEFAULT_API_TIMEOUT_SECONDS

private val baseClient = OkHttpClient.Builder()
    .followRedirects(false).followSslRedirects(false).retryOnConnectionFailure(false).build()

internal fun providerClient(seconds: Int): OkHttpClient = baseClient.newBuilder()
    .connectTimeout(minOf(30, seconds).toLong(), TimeUnit.SECONDS)
    .writeTimeout(minOf(30, seconds).toLong(), TimeUnit.SECONDS)
    .readTimeout(seconds.toLong(), TimeUnit.SECONDS)
    .callTimeout(seconds.toLong(), TimeUnit.SECONDS)
    .build()

internal fun deadlineMessage(operation: String, seconds: Int) =
    "$operation timed out after $seconds seconds. Increase the request timeout for a slow provider."

internal fun networkMessage(operation: String, seconds: Int, e: IOException): String = when {
    e is SocketTimeoutException -> "$operation timed out during network I/O. Check your network and provider."
    e is InterruptedIOException && e.message == "timeout" -> deadlineMessage(operation, seconds)
    e is InterruptedIOException -> "$operation was interrupted."
    e is SSLException -> "$operation could not establish a trusted HTTPS connection."
    else -> "$operation could not reach the provider. Check the base URL and your network."
}
