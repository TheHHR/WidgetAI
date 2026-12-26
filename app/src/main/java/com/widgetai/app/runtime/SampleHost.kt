package com.widgetai.app.runtime

import kotlinx.serialization.json.*

/**
 * Stands in for the device while a new widget is checked and before access is granted: made-up data, no side effects.
 * Only GET requests are real, so a wrong address or reply shape is found before the widget is saved.
 */
class SampleHost(private val fetch: suspend (JsonObject) -> JsonObject) : WidgetHost {
    /** Requests that failed or answered with an error status, and the start of the last good reply. */
    val problems = mutableListOf<String>()
    var lastReply: String? = null
        private set

    /** A service was down or rate-limited. That says nothing about the code. */
    var busy = false
        private set

    /** Counts calls that would have changed something, and reloads. */
    var effects = 0
        private set

    override suspend fun call(name: String, args: JsonObject): JsonElement {
        if (name == "fetch" || name == "ai" || WidgetEngine.isEffect(name, args)) effects++
        if (name == "fetch") {
            if (WidgetEngine.isEffect(name, args)) return buildJsonObject { put("status", 200); putJsonObject("headers") {}; put("body", "{}") }
            val url = args["url"]?.jsonPrimitive?.content.orEmpty()
            val reply = try { fetch(args) } catch (e: HostException) {
                problems += e.message.orEmpty()
                throw e
            }
            val status = reply["status"]?.jsonPrimitive?.intOrNull ?: 0
            if (status == 429 || status >= 500) busy = true
            else if (status !in 200..299) problems += "GET $url answered HTTP $status"
            else lastReply = "$url -> ${reply["body"]?.jsonPrimitive?.content.orEmpty().take(500)}"
            return reply
        }
        return sample(name)
    }

    private fun sample(name: String): JsonElement {
        val now = System.currentTimeMillis()
        val hour = 3_600_000L
        return when (name) {
            "ai" -> JsonPrimitive("A short sample answer.")
            "location" -> buildJsonObject { put("latitude", 40.7128); put("longitude", -74.006); put("accuracy", 20) }
            "status" -> buildJsonObject {
                put("battery", 72); put("charging", false); put("network", "wifi"); put("volume", 40); put("ringer", "normal"); put("torch", false)
                put("storageFree", 48_000_000_000); put("storageTotal", 128_000_000_000); put("memoryFree", 3_100_000_000); put("memoryTotal", 8_000_000_000)
                put("model", "Pixel"); put("uptime", 30 * hour)
            }
            "media" -> buildJsonObject { put("title", "Night Train"); put("artist", "The Samples"); put("playing", true); put("art", JsonNull); put("app", "com.example.music") }
            "calendar" -> buildJsonArray {
                listOf("Design review" to 1, "Lunch with Sam" to 3, "Dentist appointment" to 26, "Flight to Lisbon" to 50).forEachIndexed { i, (title, hours) ->
                    addJsonObject { put("id", i + 1); put("title", title); put("start", now + hours * hour); put("end", now + (hours + 1) * hour); put("allDay", false); put("location", if (i == 1) "Corner Café" else ""); put("color", "#3F7DE0") }
                }
            }
            "contacts" -> buildJsonArray { listOf("Alex Morgan", "Sam Rivera", "Priya Shah").forEachIndexed { i, person -> addJsonObject { put("id", i + 1); put("name", person); put("phone", "555-010$i"); put("photo", JsonNull); put("starred", i == 0) } } }
            "notifications" -> buildJsonArray { listOf("Messages" to "Sam: On my way", "Mail" to "Your order has shipped").forEachIndexed { i, (app, text) -> addJsonObject { put("id", "$i"); put("app", app); put("package", "com.example.app$i"); put("title", app); put("text", text); put("time", now - i * hour) } } }
            "apps" -> buildJsonArray { listOf("Camera", "Clock", "Maps", "Messages", "Music", "Photos").forEach { app -> addJsonObject { put("name", app); put("package", "com.example.${app.lowercase()}") } } }
            "screenTime" -> buildJsonObject { put("total", 3 * hour); putJsonArray("apps") { listOf("Browser", "Messages", "Music").forEachIndexed { i, app -> addJsonObject { put("name", app); put("package", "com.example.app$i"); put("ms", (3 - i) * hour / 2) } } } }
            "sensor" -> buildJsonArray { add(4_200); add(0); add(0) }
            "query" -> buildJsonArray { }
            else -> JsonNull
        }
    }
}
