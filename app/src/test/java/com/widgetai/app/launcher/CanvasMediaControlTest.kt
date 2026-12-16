package com.widgetai.app.launcher

import com.widgetai.app.spec.LIVE_CLOCK_JSON
import com.widgetai.app.spec.MEDIA_CONTROLS_JSON
import com.widgetai.app.spec.SAMPLE_WIDGET_JSON
import org.junit.Assert.assertEquals
import org.junit.Test

class CanvasMediaControlTest {
    @Test
    fun refreshSelectsOnlyPlacedMediaDesigns() {
        val snapshots = mapOf(2 to MEDIA_CONTROLS_JSON, 3 to LIVE_CLOCK_JSON, 4 to SAMPLE_WIDGET_JSON,
            5 to "broken", 99 to MEDIA_CONTROLS_JSON)
        assertEquals(listOf(1, 2), activeMediaIds(intArrayOf(1), intArrayOf(2, 3, 4, 5, 6), snapshots::get))
    }

    @Test
    fun onlyTheThreeNamedMediaBroadcastsAreRecognized() {
        assertEquals(
            setOf("PREVIOUS", "TOGGLE", "NEXT").map { "com.widgetai.app.launcher.MEDIA_$it" }.toSet(),
            CanvasMediaControl.entries.map { it.action }.toSet(),
        )
    }
}
