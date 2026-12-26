package com.widgetai.app.launcher

import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.RemoteViews
import android.widget.RemoteViewsService
import com.widgetai.app.R
import com.widgetai.app.renderer.WidgetImages
import com.widgetai.app.renderer.WidgetViews
import com.widgetai.app.renderer.num
import com.widgetai.app.runtime.WidgetRuntime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*

/** Feeds the launcher's scrolling list one drawn row at a time. */
class WidgetListService : RemoteViewsService() {
    override fun onGetViewFactory(intent: Intent): RemoteViewsFactory {
        val (id, index) = intent.data!!.pathSegments.map { it.toInt() }
        return Rows(applicationContext, id, index)
    }

    private class Rows(private val context: Context, private val id: Int, private val index: Int) : RemoteViewsFactory {
        private var list: JsonObject? = null
        private var rows: List<JsonObject> = emptyList()
        private var views: WidgetViews? = null

        // The launcher calls these on binder threads, never on this app's main thread.
        override fun onDataSetChanged() {
            val saved = WidgetStore(context).list(id, index)
            list = saved
            rows = (saved?.get("rows") as? JsonArray)?.filterIsInstance<JsonObject>().orEmpty()
            views = saved?.let { WidgetViews(context, WidgetRuntime.palette(context, it.getValue("theme")), runBlocking { WidgetImages.load(context, rows) }) }
        }

        override fun getViewAt(position: Int): RemoteViews? {
            val row = rows.getOrNull(position) ?: return null
            val width = list?.num("width")?.toInt()?.takeIf { it > 0 } ?: return null
            val gap = ((list?.num("gap") ?: 0f) * context.resources.displayMetrics.density).toInt()
            val shot = runBlocking { withContext(Dispatchers.Main) { views?.row(row, width, if (position == rows.lastIndex) 0 else gap) } } ?: return null
            return RemoteViews(context.packageName, R.layout.widget_row).apply {
                setImageViewBitmap(R.id.widget_image, shot.bitmap)
                setContentDescription(R.id.widget_image, shot.description)
                SLOTS.forEachIndexed { i, (slot, hit) ->
                    val zone = shot.zones.getOrNull(i)
                    setViewVisibility(slot, if (zone == null) View.GONE else View.VISIBLE)
                    if (zone != null) {
                        setViewPadding(slot, zone.rect.left, zone.rect.top, maxOf(0, shot.width - zone.rect.right), maxOf(0, shot.height - zone.rect.bottom))
                        setContentDescription(hit, zone.label)
                        setOnClickFillInIntent(hit, Intent().putExtra(EXTRA_TAP, zone.onTap.toString()))
                    }
                }
            }
        }

        override fun getCount() = rows.size
        override fun getLoadingView(): RemoteViews? = null
        override fun getViewTypeCount() = 1
        override fun getItemId(position: Int) = position.toLong()
        override fun hasStableIds() = false
        override fun onCreate() = Unit
        override fun onDestroy() = Unit
    }

    private companion object {
        val SLOTS = listOf(
            R.id.widget_slot_0 to R.id.widget_slot_hit_0, R.id.widget_slot_1 to R.id.widget_slot_hit_1, R.id.widget_slot_2 to R.id.widget_slot_hit_2,
            R.id.widget_slot_3 to R.id.widget_slot_hit_3, R.id.widget_slot_4 to R.id.widget_slot_hit_4, R.id.widget_slot_5 to R.id.widget_slot_hit_5,
        )
    }
}
