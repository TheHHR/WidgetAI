package com.widgetai.app.launcher

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Bundle
import android.widget.RemoteViews
import com.widgetai.app.R
import com.widgetai.app.renderer.WidgetRenderer
import com.widgetai.app.spec.SAMPLE_WIDGET_JSON
import com.widgetai.app.spec.WidgetLayer
import com.widgetai.app.spec.WidgetSpec
import com.widgetai.app.spec.WidgetSpecException
import com.widgetai.app.spec.WidgetSpecParser
import kotlin.math.roundToInt

class CanvasWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, appWidgetIds: IntArray) {
        appWidgetIds.forEach { updateCanvasWidget(context, manager, it) }
    }

    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle) {
        updateCanvasWidget(context, manager, id, options)
    }

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        context.canvasWidgetPrefs().edit().apply {
            appWidgetIds.forEach { remove(it.toString()) }
        }.apply()
    }

    override fun onReceive(context: Context, intent: Intent) {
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
) {
    val json = context.canvasWidgetPrefs().getString(id.toString(), null)
    val draft = json?.let(::parseCanvasSpec)
    val spec = draft ?: WidgetSpecParser.parse(SAMPLE_WIDGET_JSON)
    val width = options.renderDp(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 180)
    val height = options.renderDp(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 90)
    manager.updateAppWidget(id, canvasWidgetViews(context, spec, width, height, sample = draft == null))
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
    return RemoteViews(context.packageName, R.layout.canvas_widget).apply {
        setImageViewBitmap(R.id.canvas_widget_image, bitmap)
        val description = if (sample) context.getString(R.string.canvas_widget_sample_description)
        else spec.layers.filterIsInstance<WidgetLayer.Text>().joinToString(". ") { it.text }
            .ifEmpty { context.getString(R.string.canvas_widget_name) }
        setContentDescription(R.id.canvas_widget_image, description)
    }
}

internal fun canvasBitmapScale(specWidth: Int, specHeight: Int, maxWidthPx: Float, maxHeightPx: Float): Float =
    minOf(maxWidthPx.coerceIn(1f, 512f) / specWidth, maxHeightPx.coerceIn(1f, 512f) / specHeight)
