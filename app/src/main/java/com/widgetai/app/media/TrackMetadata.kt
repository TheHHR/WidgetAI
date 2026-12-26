package com.widgetai.app.media

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.media.MediaMetadata
import kotlin.math.roundToInt

internal fun MediaMetadata.toTrack(playing: Boolean, app: String): Track? {
    fun text(key: String) = getText(key)?.take(256)?.toString()?.trim()?.takeIf { it.isNotEmpty() }
    val title = text(MediaMetadata.METADATA_KEY_TITLE) ?: text(MediaMetadata.METADATA_KEY_DISPLAY_TITLE)
    val artist = text(MediaMetadata.METADATA_KEY_ARTIST) ?: text(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)
        ?: text(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE)
    val bitmap = getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART) ?: getBitmap(MediaMetadata.METADATA_KEY_ART)
        ?: getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)
    val art = bitmap?.let { source ->
        if (source.isRecycled) return@let null
        val (w, h) = artDimensions(source.width, source.height)
        // Software widget canvases cannot draw hardware bitmaps. Never copy a large GPU buffer.
        if (source.config == Bitmap.Config.HARDWARE) {
            if (source.width <= ART_LIMIT && source.height <= ART_LIMIT) source.copy(Bitmap.Config.ARGB_8888, false) else null
        } else Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also {
            Canvas(it).drawBitmap(source, null, Rect(0, 0, w, h), Paint(Paint.FILTER_BITMAP_FLAG))
        }
    }
    return if (title == null && artist == null && art == null) null else Track(title, artist, art, playing, app)
}

private const val ART_LIMIT = 480

internal fun artDimensions(width: Int, height: Int): Pair<Int, Int> {
    require(width > 0 && height > 0)
    val ratio = minOf(1.0, ART_LIMIT.toDouble() / maxOf(width, height))
    return maxOf(1, (width * ratio).roundToInt()) to maxOf(1, (height * ratio).roundToInt())
}
