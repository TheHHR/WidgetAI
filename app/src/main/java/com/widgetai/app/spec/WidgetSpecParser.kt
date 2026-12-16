package com.widgetai.app.spec

import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** Input error suitable for display; [path] locates the invalid value (or `$` for JSON errors). */
class WidgetSpecException internal constructor(val path: String, reason: String) :
    IllegalArgumentException("$path: $reason")

object WidgetSpecParser {
    const val CURRENT_VERSION = 1
    const val MAX_INPUT_CHARS = 16_384
    const val MAX_LAYERS = 32

    private const val MAX_JSON_DEPTH = 8
    private const val MAX_DIMENSION = 512
    private const val MAX_TEXT_CODE_POINTS = 120
    private val integer = Regex("-?(0|[1-9][0-9]*)")
    private val rgb = Regex("#[0-9A-Fa-f]{6}")
    private val layerFields = setOf("type", "x", "y", "width", "height", "color")
    private val ovalFields = layerFields + "gradient"
    private val rectFields = ovalFields + "radius"
    private val gradientFields = setOf("startColor", "endColor", "direction")
    private val textFields = layerFields + setOf("text", "fontSize")
    private val rootFields = setOf("version", "width", "height", "background", "layers", "feature")

    /** Parses and validates V1 JSON, or throws [WidgetSpecException]. No Android runtime needed. */
    fun parse(json: String): WidgetSpec {
        checkJsonEnvelope(json)
        val element = try {
            Json.parseToJsonElement(json)
        } catch (_: SerializationException) {
            invalid("$", "invalid JSON")
        }
        val root = element.objectAt("$")
        val version = root["version"].intAt("$.version", 1..Int.MAX_VALUE)
        if (version != CURRENT_VERSION) invalid("$.version", "unsupported version")
        root.checkFields("$", rootFields)
        val width = root["width"].intAt("$.width", 1..MAX_DIMENSION)
        val height = root["height"].intAt("$.height", 1..MAX_DIMENSION)
        val background = root["background"].colorAt("$.background")
        val layers = root["layers"] as? JsonArray ?: invalid("$.layers", "expected an array")
        if (layers.size > MAX_LAYERS) invalid("$.layers", "at most $MAX_LAYERS layers allowed")
        val feature = root["feature"]?.let {
            when (it.stringAt("$.feature")) {
                "clock" -> WidgetFeature.CLOCK
                "media" -> WidgetFeature.MEDIA
                else -> invalid("$.feature", "expected clock or media")
            }
        }
        val parsedLayers = layers.mapIndexed { index, layer ->
            parseLayer(layer, "$.layers[$index]", width, height)
        }
        return WidgetSpec(version, width, height, background, parsedLayers, feature)
    }

    private fun parseLayer(element: JsonElement, path: String, canvasWidth: Int, canvasHeight: Int): WidgetLayer {
        val layer = element.objectAt(path)
        val type = layer["type"].stringAt("$path.type")
        layer.checkFields(path, when (type) {
            "rect" -> rectFields
            "oval" -> ovalFields
            "text" -> textFields
            else -> invalid("$path.type", "expected rect, oval or text")
        })
        val x = layer["x"].intAt("$path.x", 0 until canvasWidth)
        val y = layer["y"].intAt("$path.y", 0 until canvasHeight)
        val width = layer["width"].intAt("$path.width", 1..(canvasWidth - x))
        val height = layer["height"].intAt("$path.height", 1..(canvasHeight - y))
        val color = layer["color"].colorAt("$path.color")
        if (type != "text") {
            val gradient = layer["gradient"]?.let { parseGradient(it, "$path.gradient") }
            return if (type == "oval") WidgetLayer.Oval(x, y, width, height, color, gradient) else {
                val radius = layer["radius"]?.intAt("$path.radius", 0..256) ?: 0
                WidgetLayer.Rectangle(x, y, width, height, color, radius, gradient)
            }
        }
        val text = layer["text"].stringAt("$path.text")
        if (text.isBlank() || text.codePointCount(0, text.length) > MAX_TEXT_CODE_POINTS) {
            invalid("$path.text", "expected 1–$MAX_TEXT_CODE_POINTS characters of non-blank text")
        }
        var offset = 0
        while (offset < text.length) {
            val codePoint = text.codePointAt(offset)
            if (Character.isISOControl(codePoint) || codePoint in 0xD800..0xDFFF ||
                codePoint == 0x2028 || codePoint == 0x2029
            ) {
                invalid("$path.text", "expected single-line Unicode text without control characters")
            }
            offset += Character.charCount(codePoint)
        }
        val fontSize = layer["fontSize"].intAt("$path.fontSize", 8..96)
        return WidgetLayer.Text(x, y, width, height, color, text, fontSize)
    }

    private fun parseGradient(element: JsonElement, path: String): GradientFill {
        val gradient = element.objectAt(path)
        gradient.checkFields(path, gradientFields)
        val start = gradient["startColor"].colorAt("$path.startColor")
        val end = gradient["endColor"].colorAt("$path.endColor")
        val direction = when (gradient["direction"].stringAt("$path.direction")) {
            "horizontal" -> GradientDirection.HORIZONTAL
            "vertical" -> GradientDirection.VERTICAL
            else -> invalid("$path.direction", "expected horizontal or vertical")
        }
        return GradientFill(start, end, direction)
    }

    // Bound container depth before kotlinx.serialization traverses untrusted input.
    private fun checkJsonEnvelope(json: String) {
        if (json.length > MAX_INPUT_CHARS) invalid("$", "input exceeds $MAX_INPUT_CHARS UTF-16 code units")
        var depth = 0
        var inString = false
        var escaped = false
        for (char in json) {
            if (inString) {
                if (char < ' ') invalid("$", "unescaped control character")
                when {
                    escaped -> escaped = false
                    char == '\\' -> escaped = true
                    char == '"' -> inString = false
                }
            } else when (char) {
                '"' -> inString = true
                '[', '{' -> if (++depth > MAX_JSON_DEPTH) invalid("$", "JSON nesting exceeds $MAX_JSON_DEPTH")
                ']', '}' -> if (--depth < 0) invalid("$", "invalid JSON")
            }
        }
        if (inString || depth != 0) invalid("$", "invalid JSON")
    }

    private fun JsonElement.objectAt(path: String): JsonObject =
        this as? JsonObject ?: invalid(path, "expected an object")

    private fun JsonObject.checkFields(path: String, allowed: Set<String>) {
        if (keys.any { it !in allowed }) invalid(path, "unexpected field")
    }

    private fun JsonElement?.stringAt(path: String): String {
        val value = this as? JsonPrimitive
        if (value == null || !value.isString) invalid(path, "expected a string")
        return value.content
    }

    private fun JsonElement?.intAt(path: String, range: IntRange): Int {
        val value = this as? JsonPrimitive
        if (value == null || value.isString || value.content.length > 11 || !integer.matches(value.content)) {
            invalid(path, "expected a JSON integer")
        }
        val number = value.content.toIntOrNull()
        if (number == null || number !in range) invalid(path, "expected ${range.first}–${range.last}")
        return number
    }

    private fun JsonElement?.colorAt(path: String): Int {
        val value = stringAt(path)
        if (!rgb.matches(value)) invalid(path, "expected #RRGGBB")
        return (0xFF shl 24) or value.substring(1).toInt(16)
    }

    private fun invalid(path: String, reason: String): Nothing = throw WidgetSpecException(path, reason)
}
