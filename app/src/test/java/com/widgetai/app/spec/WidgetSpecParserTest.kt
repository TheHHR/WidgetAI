package com.widgetai.app.spec

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class WidgetSpecParserTest {
    @Test
    fun samplePreservesCanvasAndBackToFrontLayerOrder() {
        val spec = WidgetSpecParser.parse(SAMPLE_WIDGET_JSON)
        assertEquals(1, spec.version)
        assertEquals(320, spec.width)
        assertEquals(160, spec.height)
        assertEquals(0xFF17162A.toInt(), spec.backgroundArgb)
        assertEquals(3, spec.layers.size)
        val rectangle = spec.layers[0] as WidgetLayer.Rectangle
        assertEquals(12, rectangle.x)
        assertEquals(296, rectangle.width)
        assertEquals(16, rectangle.radius)
        assertEquals("Hello, widgets", (spec.layers[1] as WidgetLayer.Text).text)
        assertEquals(16, (spec.layers[2] as WidgetLayer.Text).fontSize)
    }

    @Test
    fun backgroundOnlyAndRectangleAtFarEdgeAreValid() {
        assertTrue(WidgetSpecParser.parse(widget()).layers.isEmpty())
        val layer = WidgetSpecParser.parse(widget(RECT)).layers.single() as WidgetLayer.Rectangle
        assertEquals(0, layer.radius)
        assertEquals(32, layer.x + layer.width)
        assertEquals(16, layer.y + layer.height)
    }

    @Test
    fun rejectsInvalidDrawingInputsWithFieldPaths() {
        assertInvalid("$.version", widget().replace("\"version\":1", "\"version\":2"))
        assertInvalid("$.background", widget().replace("#123abc", "#ff123abc"))
        assertInvalid("$.layers[0].width", widget(RECT.replace("\"width\":1", "\"width\":2")))
        assertInvalid("$.layers[0].x", widget(RECT.replace("\"x\":31", "\"x\":31.0")))
        assertInvalid("$.layers[0].text", widget(textLayer("A\\nB")))
        assertInvalid("$.layers[0].text", widget(textLayer("\\ud800")))
    }

    @Test
    fun textLimitCountsUnicodeCodePointsInsteadOfUtf16Units() {
        val glyph = "\uD83C\uDF1F"
        val atLimit = glyph.repeat(120)
        val spec = WidgetSpecParser.parse(widget(textLayer(atLimit)))
        assertEquals(atLimit, (spec.layers.single() as WidgetLayer.Text).text)
        assertInvalid("$.layers[0].text", widget(textLayer(atLimit + glyph)))
    }

    @Test
    fun boundsInputBeforeRendering() {
        val layers = List(WidgetSpecParser.MAX_LAYERS + 1) { RECT }.joinToString(",")
        assertInvalid("$.layers", widget(layers))
        assertInvalid("$", " ".repeat(WidgetSpecParser.MAX_INPUT_CHARS) + widget())
        assertInvalid("$", "[".repeat(32) + "]".repeat(32))
        assertInvalid("$", "{\"version\":")
    }

    private fun assertInvalid(path: String, json: String) {
        try {
            WidgetSpecParser.parse(json)
            fail("Expected WidgetSpecException at $path")
        } catch (ex: WidgetSpecException) {
            assertEquals(path, ex.path)
        }
    }

    private fun widget(layers: String = "") =
        """{"version":1,"width":32,"height":16,"background":"#123abc","layers":[$layers]}"""

    private fun textLayer(text: String) =
        """{"type":"text","x":0,"y":0,"width":32,"height":16,"color":"#ffffff","text":"$text","fontSize":8}"""

    private companion object {
        const val RECT = """{"type":"rect","x":31,"y":15,"width":1,"height":1,"color":"#010203"}"""
    }
}
