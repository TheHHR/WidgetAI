package com.widgetai.app.renderer

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.net.Uri
import android.util.Base64
import android.util.LruCache
import com.widgetai.app.media.NowPlaying
import com.widgetai.app.runtime.WidgetHttp
import com.widgetai.app.runtime.walk
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject

/** Loads what Image() names: web pictures, app icons, contact photos, covers and data URIs. */
object WidgetImages {
    private const val SIDE = 640
    private val memory = object : LruCache<String, Bitmap>(24 * 1024 * 1024) { override fun sizeOf(key: String, value: Bitmap) = value.byteCount }

    suspend fun load(context: Context, trees: List<JsonObject>): Map<String, Bitmap> = withContext(Dispatchers.IO) {
        trees.asSequence().flatMap { it.walk() }.filter { it.type() == "image" }.mapNotNull { it.props().str("src") }.filter { it.isNotBlank() }.distinct().take(60).toList()
            .map { src -> async { src to (memory[src] ?: read(context, src)?.also { memory.put(src, it) }) } }.awaitAll()
            .mapNotNull { (src, bitmap) -> bitmap?.let { src to it } }.toMap()
    }

    private suspend fun read(context: Context, src: String): Bitmap? = try {
        when {
            src.startsWith("http") -> web(context, src)
            src.startsWith("app:") -> context.packageManager.getApplicationIcon(src.removePrefix("app:")).let { icon ->
                Bitmap.createBitmap(192, 192, Bitmap.Config.ARGB_8888).also { icon.setBounds(0, 0, 192, 192); icon.draw(Canvas(it)) }
            }
            src.startsWith("media:") -> NowPlaying.current(context)?.art
            src.startsWith("content://") -> context.contentResolver.openInputStream(Uri.parse(src))?.use { decode(it.readBytes()) }
            src.startsWith("data:") -> decode(Base64.decode(src.substringAfter(','), Base64.DEFAULT))
            else -> null
        }
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    /** Keeps a copy on disk so a widget redrawn offline keeps its pictures. Android clears it when space is short. */
    private suspend fun web(context: Context, src: String): Bitmap? {
        val file = File(context.cacheDir, "img-" + java.util.UUID.nameUUIDFromBytes(src.toByteArray()))
        if (file.exists() && System.currentTimeMillis() - file.lastModified() < 6 * 3_600_000) decode(file.readBytes())?.let { return it }
        val bytes = WidgetHttp.bytes(src) ?: return if (file.exists()) decode(file.readBytes()) else null
        file.writeBytes(bytes)
        return decode(bytes)
    }

    private fun decode(bytes: ByteArray): Bitmap? {
        val size = BitmapFactory.Options().apply { inJustDecodeBounds = true; BitmapFactory.decodeByteArray(bytes, 0, bytes.size, this) }
        var sample = 1
        while (maxOf(size.outWidth, size.outHeight) / (sample * 2) >= SIDE) sample *= 2
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
    }
}
