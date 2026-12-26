package com.widgetai.app.runtime

import com.dokar.quickjs.QuickJs
import com.dokar.quickjs.QuickJsException
import com.dokar.quickjs.binding.asyncFunction
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.text.DateFormatSymbols
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.*

/** The widget's own code is at fault. The message is safe to show and to send back to the model that wrote it. */
class WidgetScriptException(message: String) : IllegalArgumentException(message)

/** A device capability failed. The message reaches the widget as a normal JavaScript error. */
class HostException(message: String) : Exception(message)

/** What a widget can reach outside its sandbox. Runs off the main thread. */
fun interface WidgetHost {
    suspend fun call(name: String, args: JsonObject): JsonElement
}

data class WidgetSize(val width: Int, val height: Int)

data class WidgetEnv(val dark: Boolean, val hour12: Boolean, val locale: Locale = Locale.getDefault())

/** Work to do before drawing. Null [action] runs load(). */
data class WidgetStep(val action: String? = null, val args: JsonObject = JsonObject(emptyMap()))

class WidgetRun(
    val name: String, val theme: JsonElement, val access: List<String>, val refreshMinutes: Int, val hasLoad: Boolean,
    val actions: List<String>, val state: JsonObject, val trees: List<JsonObject>, val error: String?,
)

/**
 * Runs widget code in a fresh QuickJS sandbox. It has no file, network or Java access except through [WidgetHost].
 * [runtime] is assets/widget-runtime.js.
 */
class WidgetEngine(private val runtime: String) {
    suspend fun run(
        code: String, host: WidgetHost, env: WidgetEnv, sizes: List<WidgetSize>,
        state: JsonObject? = null, step: WidgetStep? = null, timeoutMillis: Long = 45_000,
    ): WidgetRun = withContext(Dispatchers.IO) {
        if (code.length > MAX_CODE_CHARS) throw WidgetScriptException("The code is longer than $MAX_CODE_CHARS characters")
        val request = buildJsonObject {
            putJsonObject("env") {
                val names = DateFormatSymbols.getInstance(env.locale)
                putJsonArray("months") { names.months.take(12).forEach { add(it) } }
                putJsonArray("days") { (Calendar.SUNDAY..Calendar.SATURDAY).forEach { add(names.weekdays[it]) } }
                put("hour12", env.hour12); put("dark", env.dark)
                put("locale", env.locale.toLanguageTag()); put("timeZone", TimeZone.getDefault().id)
            }
            putJsonArray("sizes") { sizes.forEach { addJsonArray { add(it.width); add(it.height) } } }
            state?.let { put("state", it) }
            step?.let { putJsonObject("step") { it.action?.let { name -> put("action", name) }; put("args", it.args) } }
        }.toString()
        // Only a tap may change something outside the widget. load() also runs unattended.
        var phase = if (step?.action != null) "action" else "load"
        val quickJs = QuickJs.create(Dispatchers.IO)
        try {
            quickJs.memoryLimit = 48L * 1024 * 1024
            quickJs.asyncFunction("__host") { args ->
                val name = args[0] as String
                val input = Json.parseToJsonElement(args[1] as String).jsonObject
                if (name == "phase") phase = "render"
                val reply = try {
                    when {
                        name == "phase" -> JsonNull
                        phase == "render" -> throw HostException("render() cannot use the device")
                        name == "sleep" -> { delay((input["ms"]?.jsonPrimitive?.longOrNull ?: 0L).coerceIn(0, 10_000)); JsonNull }
                        phase != "action" && isEffect(name, input) -> throw HostException("$name changes something, so it only works in an action that a tap starts, not in load()")
                        else -> host.call(name, input)
                    }.let { buildJsonObject { put("value", it) } }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: HostException) {
                    buildJsonObject { put("error", e.message ?: "$name failed") }
                } catch (_: Exception) {
                    buildJsonObject { put("error", "$name failed. Check its arguments") }
                }
                reply.toString()
            }
            val reply = withTimeout(timeoutMillis) {
                quickJs.evaluate<Any?>(runtime, "runtime.js")
                // Definition is synchronous, so a syntax error or a loop here is reported against widget.js.
                withTimeout(5_000) { quickJs.evaluate<Any?>(unwrap(code), "widget.js") }
                quickJs.evaluate<String>("await __run(${JsonPrimitive(request)})", "main.js")
            }
            read(Json.parseToJsonElement(reply).jsonObject)
        } catch (_: TimeoutCancellationException) {
            throw WidgetScriptException("The widget took too long. Look for an endless loop or a very slow request")
        } catch (e: QuickJsException) {
            throw WidgetScriptException(brief(e.message.orEmpty()))
        } catch (_: SerializationException) {
            throw WidgetScriptException("The widget returned data that is not valid JSON")
        } finally {
            quickJs.close()
        }
    }

    /** Drops the stack but keeps the line in the widget's own code. */
    private fun brief(message: String): String {
        val line = Regex("widget\\.js:(\\d+)").find(message)?.groupValues?.get(1)
        return message.lineSequence().first().take(500).ifBlank { "The code could not run" } + if (line == null) "" else " (line $line)"
    }

    private fun read(reply: JsonObject): WidgetRun {
        reply["fatal"]?.let { throw WidgetScriptException(it.jsonPrimitive.content.take(600)) }
        val state = reply.getValue("state").jsonObject
        if (state.toString().length > MAX_STATE_CHARS) throw WidgetScriptException("ctx.state is too large. Keep only what render() shows")
        val trees = reply.getValue("trees").jsonArray.map { it.jsonObject }
        trees.forEach { tree -> if (count(tree, 0) > MAX_NODES) throw WidgetScriptException("render() returned more than $MAX_NODES components. Show fewer items") }
        return WidgetRun(
            reply.getValue("name").jsonPrimitive.content.take(80), reply.getValue("theme"),
            reply.getValue("access").jsonArray.map { it.jsonPrimitive.content }, reply.getValue("refreshMinutes").jsonPrimitive.doubleOrNull?.toInt() ?: 0,
            reply.getValue("hasLoad").jsonPrimitive.boolean, reply.getValue("actions").jsonArray.map { it.jsonPrimitive.content },
            state, trees, reply["error"]?.jsonPrimitive?.contentOrNull,
        )
    }

    private fun count(node: JsonObject, depth: Int): Int {
        if (depth > 24) throw WidgetScriptException("Components are nested more than 24 deep")
        return 1 + node.children().sumOf { count(it, depth + 1) }
    }

    companion object {
        const val MAX_CODE_CHARS = 64_000
        private const val MAX_STATE_CHARS = 256_000
        private const val MAX_NODES = 1_500
        private val EFFECTS = setOf("insert", "mediaKey", "torch", "volume", "vibrate", "copy", "toast", "notify", "sms", "call")

        internal fun isEffect(name: String, args: JsonObject) =
            name in EFFECTS || (name == "fetch" && args["method"]?.jsonPrimitive?.content !in setOf(null, "GET", "HEAD"))

        /** Designs saved by versions before 0.5 are V1 JSON, not code. */
        internal fun unwrap(code: String) = if (code.trimStart().startsWith("{")) "legacy($code)" else code
    }
}

internal fun JsonObject.children(): List<JsonObject> = (get("c") as? JsonArray)?.filterIsInstance<JsonObject>().orEmpty()

/** This node and everything below it, in drawing order. */
internal fun JsonObject.walk(): Sequence<JsonObject> = sequenceOf(this) + children().asSequence().flatMap { it.walk() }
