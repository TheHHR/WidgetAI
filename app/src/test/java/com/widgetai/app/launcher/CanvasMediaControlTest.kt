package com.widgetai.app.launcher

import org.junit.Assert.assertEquals
import org.junit.Test

class CanvasMediaControlTest {
    @Test
    fun onlyTheThreeNamedMediaBroadcastsAreRecognized() {
        assertEquals(
            setOf("PREVIOUS", "TOGGLE", "NEXT").map { "com.widgetai.app.launcher.MEDIA_$it" }.toSet(),
            CanvasMediaControl.entries.map { it.action }.toSet(),
        )
    }
}
