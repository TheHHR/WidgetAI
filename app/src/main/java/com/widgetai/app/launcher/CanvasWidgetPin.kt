package com.widgetai.app.launcher

import android.app.Activity
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import com.widgetai.app.spec.SAMPLE_WIDGET_JSON
import java.util.UUID

internal const val ACTION_CANVAS_PINNED = "com.widgetai.app.launcher.CANVAS_PINNED"
internal const val EXTRA_CANVAS_SPEC = "com.widgetai.app.launcher.CANVAS_SPEC"

/**
 * Call from a foreground Activity. True means Android accepted the request, not that placement
 * succeeded. False means the request could not be made (invalid design, unsupported launcher,
 * or Android rejected it). User cancellation has no callback. The native picker adds only the sample.
 * The supplied design is saved as a snapshot only when the launcher confirms placement.
 */
fun requestPinCanvasWidget(activity: Activity, specJson: String = SAMPLE_WIDGET_JSON): Boolean {
    val spec = parseCanvasSpec(specJson) ?: return false
    val manager = AppWidgetManager.getInstance(activity) ?: return false
    if (!manager.isRequestPinAppWidgetSupported) return false
    val intent = Intent(activity, CanvasWidgetProvider::class.java)
        .setAction(ACTION_CANVAS_PINNED)
        .setData(Uri.parse("widgetai://canvas-pin/${UUID.randomUUID()}"))
        .putExtra(EXTRA_CANVAS_SPEC, specJson)
    // Android must fill in EXTRA_APPWIDGET_ID. Explicit, non-exported receiver; unique one-shot token.
    val callback = PendingIntent.getBroadcast(activity, 0, intent, PendingIntent.FLAG_ONE_SHOT or PendingIntent.FLAG_MUTABLE)
    val extras = Bundle().apply {
        putParcelable(AppWidgetManager.EXTRA_APPWIDGET_PREVIEW, canvasWidgetViews(activity, spec, 180, 90, specJson == SAMPLE_WIDGET_JSON))
    }
    val requested = try {
        manager.requestPinAppWidget(canvasWidgetComponent(activity), extras, callback)
    } catch (_: IllegalStateException) {
        false
    } catch (_: SecurityException) {
        false
    }
    if (!requested) callback.cancel()
    return requested
}
