package com.widgetai.app.launcher

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Bundle
import android.view.View
import android.widget.RemoteViews
import com.widgetai.app.media.NowPlaying
import com.widgetai.app.media.Track
import com.widgetai.app.R
import com.widgetai.app.renderer.WidgetRenderer
import com.widgetai.app.spec.LIVE_CLOCK_JSON
import com.widgetai.app.spec.MEDIA_CONTROLS_JSON
import com.widgetai.app.spec.SAMPLE_WIDGET_JSON
import com.widgetai.app.spec.WidgetFeature
import com.widgetai.app.spec.WidgetLayer
import com.widgetai.app.spec.WidgetSpec
import com.widgetai.app.spec.WidgetSpecException
import com.widgetai.app.spec.WidgetSpecParser
import kotlin.math.roundToInt

class LiveClockWidgetProvider : CanvasWidgetProvider(LIVE_CLOCK_JSON)
class MediaControlsWidgetProvider : CanvasWidgetProvider(MEDIA_CONTROLS_JSON)

open class CanvasWidgetProvider(private val defaultJson: String = SAMPLE_WIDGET_JSON) : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, appWidgetIds: IntArray) {
        appWidgetIds.forEach { updateCanvasWidget(context, manager, it, defaultJson = defaultJson) }
    }

    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle) {
        updateCanvasWidget(context, manager, id, options, defaultJson)
    }

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        context.canvasWidgetPrefs().edit().apply {
            appWidgetIds.forEach { remove(it.toString()) }
        }.apply()
    }

    override fun onReceive(context: Context, intent: Intent) {
        CanvasMediaControl.entries.firstOrNull { it.action == intent.action }?.let {
            it.dispatch(context)
            return
        }
        if (intent.action != ACTION_CANVAS_PINNED) {
            super.onReceive(context, intent)
            return
        }
        val manager = AppWidgetManager.getInstance(context) ?: return
        val id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        if (!ownsCanvasWidget(context, manager, id)) return
        val json = intent.getStringExtra(EXTRA_CANVAS_SPEC) ?: return
        if (parseCanvasSpec(json) != null && saveCanvasWidget(context, id, json)) {
            updateCanvasWidget(context, manager, id)
        }
    }
}

internal fun canvasWidgetComponent(context: Context) = ComponentName(context, CanvasWidgetProvider::class.java)

private fun ownsCanvasWidget(context: Context, manager: AppWidgetManager, id: Int): Boolean =
    id > AppWidgetManager.INVALID_APPWIDGET_ID && manager.getAppWidgetInfo(id)?.provider == canvasWidgetComponent(context)

private fun Context.canvasWidgetPrefs() = getSharedPreferences("canvas_widget_instances", Context.MODE_PRIVATE)

// Store snapshots, not draft IDs: editing or deleting a draft must not alter placed widgets.
private fun saveCanvasWidget(context: Context, id: Int, json: String): Boolean =
    context.canvasWidgetPrefs().edit().apply {
        if (json == SAMPLE_WIDGET_JSON) remove(id.toString()) else putString(id.toString(), json)
    }.commit()

internal fun parseCanvasSpec(json: String): WidgetSpec? = try {
    WidgetSpecParser.parse(json)
} catch (_: WidgetSpecException) {
    null
}

internal fun updateCanvasWidget(
    context: Context,
    manager: AppWidgetManager,
    id: Int,
    options: Bundle = manager.getAppWidgetOptions(id),
    defaultJson: String = SAMPLE_WIDGET_JSON,
) {
    val draft = if (defaultJson == SAMPLE_WIDGET_JSON) {
        context.canvasWidgetPrefs().getString(id.toString(), null)?.let(::parseCanvasSpec)
    } else null
    val spec = draft ?: WidgetSpecParser.parse(defaultJson)
    val width = options.renderDp(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 180)
    val height = options.renderDp(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 90)
    val views = canvasWidgetViews(context, spec, width, height, sample = draft == null && defaultJson == SAMPLE_WIDGET_JSON)
    if (spec.feature == WidgetFeature.MEDIA) {
        val narrowest = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, width)
        val shortest = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, height)
        // On a one-cell pin, leave room for the three controls rather than clipping track text.
        views.setViewVisibility(R.id.canvas_media_text, if (narrowest < 144 || shortest < 64) View.GONE else View.VISIBLE)
    }
    manager.updateAppWidget(id, views)
}

/** Only update hosts that actually have a media design. Static canvas pixels and clicks stay in place. */
fun refreshMediaWidgets(context: Context) {
    val manager = AppWidgetManager.getInstance(context) ?: return
    val prefs = context.canvasWidgetPrefs()
    val ids = activeMediaIds(
        manager.getAppWidgetIds(ComponentName(context, MediaControlsWidgetProvider::class.java)),
        manager.getAppWidgetIds(canvasWidgetComponent(context)),
    ) { prefs.getString(it.toString(), null) }
    if (ids.isEmpty()) return
    val changes = RemoteViews(context.packageName, R.layout.canvas_widget_media).apply {
        bindTrack(context, NowPlaying.current(context))
    }
    manager.partiallyUpdateAppWidget(ids.toIntArray(), changes)
}

internal fun activeMediaIds(dedicated: IntArray, canvas: IntArray, snapshot: (Int) -> String?): List<Int> =
    canvas.filterTo(dedicated.toMutableList()) { snapshot(it)?.let(::parseCanvasSpec)?.feature == WidgetFeature.MEDIA }

private fun RemoteViews.bindTrack(context: Context, track: Track?) {
    val art = track?.art
    if (art == null) setImageViewResource(R.id.canvas_media_artwork, R.drawable.canvas_media_placeholder)
    else setImageViewBitmap(R.id.canvas_media_artwork, art)
    setContentDescription(R.id.canvas_media_artwork, context.getString(
        if (art == null) R.string.canvas_media_no_cover else R.string.canvas_media_cover,
    ))
    val title = track?.title
    val artist = track?.artist
    setTextViewText(R.id.canvas_media_title, title ?: artist ?: context.getString(
        if (track == null) R.string.canvas_media_no_track else R.string.canvas_media_no_title,
    ))
    // When the player supplies only an artist, promote it rather than showing two incomplete lines.
    setTextViewText(R.id.canvas_media_artist, artist.orEmpty())
    setViewVisibility(R.id.canvas_media_artist, if (title != null && artist != null) View.VISIBLE else View.GONE)
}

private fun Bundle.renderDp(maxKey: String, minKey: String, fallback: Int): Int =
    getInt(maxKey).takeIf { it > 0 } ?: getInt(minKey).takeIf { it > 0 } ?: fallback

internal fun canvasWidgetViews(context: Context, spec: WidgetSpec, widthDp: Int, heightDp: Int, sample: Boolean): RemoteViews {
    val density = context.resources.displayMetrics.density
    // ponytail: one bounded bitmap with fitCenter; use size-keyed RemoteViews if layouts become responsive.
    val scale = canvasBitmapScale(spec.width, spec.height, widthDp * density, heightDp * density)
    val bitmap = Bitmap.createBitmap(
        (spec.width * scale).roundToInt().coerceAtLeast(1),
        (spec.height * scale).roundToInt().coerceAtLeast(1),
        Bitmap.Config.ARGB_8888,
    )
    WidgetRenderer(spec).draw(Canvas(bitmap), bitmap.width.toFloat(), bitmap.height.toFloat())
    // Match the preview: fit-center artwork behind a full-width overlay in the lower half.
    val layout = when (spec.feature) {
        WidgetFeature.CLOCK -> R.layout.canvas_widget_clock
        WidgetFeature.MEDIA -> R.layout.canvas_widget_media
        null -> R.layout.canvas_widget
    }
    return RemoteViews(context.packageName, layout).apply {
        if (layout == R.layout.canvas_widget_media) {
            bindTrack(context, NowPlaying.current(context))
            CanvasMediaControl.entries.forEach { setOnClickPendingIntent(it.viewId, it.click(context)) }
        }
        setImageViewBitmap(R.id.canvas_widget_image, bitmap)
        val description = if (sample) context.getString(R.string.canvas_widget_sample_description)
        else spec.layers.filterIsInstance<WidgetLayer.Text>().joinToString(". ") { it.text }
            .ifEmpty { context.getString(R.string.canvas_widget_name) }
        setContentDescription(R.id.canvas_widget_image, description)
    }
}

internal fun canvasBitmapScale(specWidth: Int, specHeight: Int, maxWidthPx: Float, maxHeightPx: Float): Float =
    minOf(maxWidthPx.coerceIn(1f, 512f) / specWidth, maxHeightPx.coerceIn(1f, 512f) / specHeight)
