package com.widgetai.app.renderer

import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class PaletteTest {
    private val names = listOf("paper", "ink", "ocean", "forest", "mint", "sunset", "berry", "sand")

    @Test fun everyThemeIsReadableInLightAndDark() {
        for (name in names) for (dark in listOf(false, true)) {
            val p = Palette.named(name, dark)!!
            assertTrue("$name text", Palette.contrast(p.text, p.bg) >= 7)
            assertTrue("$name muted", Palette.contrast(p.muted, p.bg) >= 4.5)
            assertTrue("$name accent", Palette.contrast(p.accent, p.bg) >= 4.5)
            assertTrue("$name text on box", Palette.contrast(p.text, p.box) >= 7)
            assertTrue("$name button", Palette.contrast(p.find("onAccent")!!, p.accent) >= 4.5)
        }
    }

    @Test fun badColorsAreMadeReadable() {
        val auto = { Palette.named("paper", false)!! }
        val p = Palette.of(Json.parseToJsonElement("""{"bg":"#ffffff","text":"#eeeeee","accent":"#ffff00"}"""), false, auto)
        assertTrue(Palette.contrast(p.text, p.bg) >= 7)
        assertTrue(Palette.contrast(p.accent, p.bg) >= 3)
        for (bg in listOf(0xFF777777.toInt(), 0xFFFFFFFF.toInt(), 0xFF000000.toInt())) for (color in listOf(0xFF777777.toInt(), 0xFFFF0000.toInt()))
            assertTrue(Palette.contrast(Palette.readable(color, bg, 4.5), bg) >= 4.4)
        assertSame(auto().javaClass, Palette.of(JsonPrimitive("nonsense"), false, auto).javaClass)
    }

    @Test fun hexUsesCssOrder() {
        assertEquals(0xFF112233.toInt(), Palette.hex("#123"))
        assertEquals(0x80112233.toInt(), Palette.hex("#11223380"))
        assertNull(Palette.hex("112233"))
        assertNull(Palette.hex("#11223g"))
    }
}
