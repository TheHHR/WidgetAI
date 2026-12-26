package com.widgetai.app.renderer

import kotlin.math.pow
import kotlin.math.roundToInt
import kotlinx.serialization.json.*

/** The colors behind the names widgets use. Everything is derived from three, so any theme stays readable. */
class Palette(val bg: Int, val text: Int, val accent: Int) {
    val box = mix(bg, text, 0.09f)
    val track = mix(bg, text, 0.18f)
    val muted = mix(text, bg, 0.32f)
    val dark = luminance(bg) < 0.3

    /** Turns a color name or hex value into ARGB. Null when it is neither. */
    fun find(name: String): Int? = when (name.trim().lowercase()) {
        "bg", "background" -> bg
        "text", "white".takeIf { dark }, "black".takeIf { !dark } -> text
        "accent", "primary" -> accent
        "onaccent" -> inkOn(accent)
        "box", "surface", "card" -> box
        "track" -> track
        "muted", "secondary", "gray", "grey" -> muted
        "good", "green" -> if (dark) 0xFF6FD39A.toInt() else 0xFF177A46.toInt()
        "bad", "red" -> if (dark) 0xFFFF9C92.toInt() else 0xFFB3261E.toInt()
        "warn", "orange", "yellow" -> if (dark) 0xFFF2C063.toInt() else 0xFF8A5A00.toInt()
        "blue" -> if (dark) 0xFF9CC2FF.toInt() else 0xFF1F5FBF.toInt()
        "white" -> 0xFFFFFFFF.toInt()
        "black" -> 0xFF000000.toInt()
        "transparent", "none" -> 0
        else -> hex(name.trim())
    }

    companion object {
        private class Pair4(val day: Palette, val night: Palette)

        private fun p(bg: Long, text: Long, accent: Long) = Palette(bg.toInt(), text.toInt(), accent.toInt())

        private val themes = mapOf(
            "paper" to Pair4(p(0xFFFAF7F1, 0xFF24211C, 0xFFB4472A), p(0xFF24211D, 0xFFF4EEE4, 0xFFF0997B)),
            "ink" to Pair4(p(0xFF14161A, 0xFFF3F4F6, 0xFF8FB8FF), p(0xFF14161A, 0xFFF3F4F6, 0xFF8FB8FF)),
            "ocean" to Pair4(p(0xFFE6F1FB, 0xFF0F2A43, 0xFF1565B8), p(0xFF10283F, 0xFFE9F3FC, 0xFF7CC0FF)),
            "forest" to Pair4(p(0xFFEAF2E6, 0xFF1B2E1C, 0xFF2F6E35), p(0xFF18291B, 0xFFEAF3E8, 0xFF93D48F)),
            "mint" to Pair4(p(0xFFDFF5EC, 0xFF0F3329, 0xFF0B7A5C), p(0xFF0F2E27, 0xFFE2F7EF, 0xFF6FE0BC)),
            "sunset" to Pair4(p(0xFFFFEBDD, 0xFF43200F, 0xFFB03A08), p(0xFF3A1D14, 0xFFFFEEE4, 0xFFFFA36B)),
            "berry" to Pair4(p(0xFFFBE8F0, 0xFF3F1429, 0xFFB0245F), p(0xFF33142A, 0xFFFCEAF3, 0xFFFF9AC4)),
            "sand" to Pair4(p(0xFFF4E9D3, 0xFF352814, 0xFF8A5A12), p(0xFF2E2414, 0xFFF7ECD8, 0xFFE9BC6A)),
        )

        fun named(name: String, dark: Boolean): Palette? = themes[name.trim().lowercase()]?.let { if (dark) it.night else it.day }

        /** [auto] supplies the wallpaper palette. An unknown theme falls back to it instead of failing. */
        fun of(theme: JsonElement, dark: Boolean, auto: () -> Palette): Palette {
            if (theme is JsonPrimitive) return named(theme.content, dark) ?: auto()
            val custom = theme as? JsonObject ?: return auto()
            fun color(vararg keys: String) = keys.firstNotNullOfOrNull { key -> (custom[key] as? JsonPrimitive)?.contentOrNull?.let(::hex) }?.let { it or (0xFF shl 24) }
            val bg = color("bg", "background") ?: return auto()
            val text = readable(color("text", "fg", "foreground") ?: inkOn(bg), bg, 7.0)
            return Palette(bg, text, readable(color("accent", "primary") ?: text, bg, 3.0))
        }

        fun hex(value: String): Int? {
            val digits = value.removePrefix("#")
            if (!value.startsWith("#") || digits.any { it.digitToIntOrNull(16) == null }) return null
            return when (digits.length) {
                3 -> (0xFF shl 24) or digits.map { "$it$it" }.joinToString("").toInt(16)
                6 -> (0xFF shl 24) or digits.toInt(16)
                8 -> (digits.takeLast(2).toInt(16) shl 24) or digits.take(6).toInt(16) // CSS order: RRGGBBAA
                else -> null
            }
        }

        fun mix(from: Int, to: Int, amount: Float): Int {
            fun channel(shift: Int): Int {
                val a = (from ushr shift) and 0xFF
                return (a + (((to ushr shift) and 0xFF) - a) * amount).roundToInt() shl shift
            }
            return (0xFF shl 24) or channel(16) or channel(8) or channel(0)
        }

        /** Draws [color] over [under] when it is see-through. */
        fun over(color: Int, under: Int): Int = mix(under, color, ((color ushr 24) and 0xFF) / 255f)

        fun luminance(color: Int): Double {
            fun part(shift: Int): Double {
                val c = ((color ushr shift) and 0xFF) / 255.0
                return if (c <= 0.03928) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
            }
            return 0.2126 * part(16) + 0.7152 * part(8) + 0.0722 * part(0)
        }

        fun contrast(a: Int, b: Int): Double {
            val (low, high) = listOf(luminance(a), luminance(b)).sorted()
            return (high + 0.05) / (low + 0.05)
        }

        private const val WHITE = 0xFFFFFFFF.toInt()
        private const val DARK = 0xFF15161A.toInt()
        fun inkOn(bg: Int): Int = if (contrast(WHITE, bg) >= contrast(DARK, bg)) WHITE else DARK

        /** Moves [color] toward black or white until it can be read on [bg]. Its hue survives when it nearly passes. */
        fun readable(color: Int, bg: Int, ratio: Double): Int {
            var result = color or (0xFF shl 24)
            val ink = if (contrast(WHITE, bg) >= contrast(0xFF000000.toInt(), bg)) WHITE else 0xFF000000.toInt()
            repeat(20) {
                if (contrast(result, bg) >= ratio) return result
                result = mix(result, ink, 0.12f)
            }
            return ink
        }
    }
}
