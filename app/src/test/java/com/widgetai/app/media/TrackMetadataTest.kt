package com.widgetai.app.media

import org.junit.Assert.assertEquals
import org.junit.Test

class TrackMetadataTest {
    @Test fun boundedArtPreservesAspectWithoutUpscalingOrReturningZero() {
        assertEquals(32 to 48, artDimensions(32, 48))
        assertEquals(192 to 108, artDimensions(1920, 1080))
        assertEquals(108 to 192, artDimensions(1080, 1920))
        assertEquals(1 to 192, artDimensions(1, Int.MAX_VALUE))
    }
}
