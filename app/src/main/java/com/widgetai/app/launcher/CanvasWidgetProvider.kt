package com.widgetai.app.launcher

import android.app.Activity
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import com.widgetai.app.runtime.WidgetStep
import java.util.UUID
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.serialization.json.*

// Placed widgets are tied to these class names. Renaming one removes it from people's home screens.
class LiveClockWidgetProvider : CanvasWidgetProvider()
class MediaControlsWidgetProvider : CanvasWidgetProvider()

private const val ACTION_PINNED = "com.widgetai.app.launcher.CANVAS_PINNED"
private const val EXTRA_CODE = "com.widgetai.app.launcher.CANVAS_SPEC"

open class CanvasWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, appWidgetIds: IntArray) = work(context, appWidgetIds.toList(), WidgetStep())
    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle) = work(context, listOf(id), null)
    override fun onDeleted(context: Context, appWidgetIds: IntArray) = appWidgetIds.forEach { WidgetUpdater.forget(context, it) }

    override fun onReceive(context: Context, intent: Intent) {
        // widgetai://tap/<id>/..., widgetai://row/<id>/... and widgetai://refresh/<id>
        val id = intent.data?.pathSegments?.firstOrNull()?.toIntOrNull()
        when (intent.action) {
            ACTION_REFRESH -> if (id != null) work(context, listOf(id), WidgetStep())
            ACTION_TAP -> if (id != null) tap(context, id, intent.getStringExtra(EXTRA_TAP) ?: return)
            ACTION_PINNED -> {
                val placed = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
                val code = intent.getStringExtra(EXTRA_CODE) ?: return
                if (placed in WidgetUpdater.ids(context) && WidgetStore(context).setCode(placed, code)) work(context, listOf(placed), WidgetStep())
            }
            else -> super.onReceive(context, intent)
        }
    }

    private fun tap(context: Context, id: Int, json: String) {
        val tap = Json.parseToJsonElement(json).jsonObject
        try {
            when {
                tap["open"] != null -> context.startActivity(openIntent(context, tap.getValue("open")))
                tap["input"] != null -> context.startActivity(InputActivity.intent(context, id, tap).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                else -> work(context, listOf(id), WidgetStep(tap.getValue("action").jsonPrimitive.content, tap["args"] as? JsonObject ?: JsonObject(emptyMap())))
            }
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(context, "No app can open this", Toast.LENGTH_SHORT).show()
        }
    }

    /** Keeps the process alive until the widgets are drawn. Android allows a background broadcast about a minute. */
    private fun work(context: Context, ids: List<Int>, step: WidgetStep?) {
        val pending = goAsync()
        WidgetUpdater.scope.launch {
            try {
                ids.map { id -> launch { WidgetUpdater.update(context.applicationContext, id, step) } }.joinAll()
            } finally {
                pending?.finish()
            }
        }
    }
}

/**
 * Asks the launcher to place this widget. True means Android took the request, not that the person confirmed it.
 * The code is copied to the new widget once the launcher reports where it landed.
 */
suspend fun requestPinWidget(activity: Activity, code: String): Boolean {
    val manager = AppWidgetManager.getInstance(activity) ?: return false
    if (!manager.isRequestPinAppWidgetSupported) return false
    val extras = WidgetUpdater.preview(activity, code)?.let { Bundle().apply { putParcelable(AppWidgetManager.EXTRA_APPWIDGET_PREVIEW, it) } }
    val intent = Intent(activity, CanvasWidgetProvider::class.java).setAction(ACTION_PINNED).setData(Uri.parse("widgetai://canvas-pin/${UUID.randomUUID()}")).putExtra(EXTRA_CODE, code)
    // Android must fill in the widget id. Explicit, non-exported receiver; unique one-shot token.
    val callback = PendingIntent.getBroadcast(activity, 0, intent, PendingIntent.FLAG_ONE_SHOT or if (android.os.Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
    val requested = try {
        manager.requestPinAppWidget(ComponentName(activity, CanvasWidgetProvider::class.java), extras, callback)
    } catch (_: IllegalStateException) { false } catch (_: SecurityException) { false }
    if (!requested) callback.cancel()
    return requested
}
