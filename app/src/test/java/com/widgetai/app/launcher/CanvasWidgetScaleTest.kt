package com.widgetai.app.launcher

import org.junit.Assert.assertEquals
import org.junit.Test

class CanvasWidgetScaleTest {
    @Test
    fun bitmapFitsHostAndStaysBounded() {
        assertEquals(0.5f, canvasBitmapScale(320, 160, 160f, 160f), 0f)
        assertEquals(0.5f, canvasBitmapScale(320, 160, 320f, 80f), 0f)
        assertEquals(1.6f, canvasBitmapScale(320, 160, 4_000f, 4_000f), 0f)
    }
}
