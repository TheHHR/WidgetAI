package com.widgetai.app.launcher

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.SizeF
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import android.widget.Toast
import com.widgetai.app.MainActivity
import com.widgetai.app.R
import com.widgetai.app.renderer.TapZone
import com.widgetai.app.renderer.WidgetImages
import com.widgetai.app.renderer.WidgetSnapshot
import com.widgetai.app.renderer.WidgetViews
import com.widgetai.app.renderer.flag
import com.widgetai.app.renderer.num
import com.widgetai.app.renderer.props
import com.widgetai.app.renderer.str
import com.widgetai.app.renderer.type
import com.widgetai.app.runtime.Access
import com.widgetai.app.runtime.DeviceHost
import com.widgetai.app.runtime.HostException
import com.widgetai.app.runtime.SampleHost
import com.widgetai.app.runtime.WidgetRuntime
import com.widgetai.app.runtime.WidgetScriptException
import com.widgetai.app.runtime.WidgetSize
import com.widgetai.app.runtime.WidgetStep
import com.widgetai.app.runtime.children
import com.widgetai.app.runtime.walk
import java.util.Calendar
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*

internal const val ACTION_TAP = "com.widgetai.app.launcher.TAP"
internal const val ACTION_REFRESH = "com.widgetai.app.launcher.REFRESH"
internal const val EXTRA_TAP = "tap"

/** What each placed widget remembers. A placed widget keeps its own copy of the code, so editing the library never changes it. */
internal class WidgetStore(context: Context) {
    private val prefs = context.getSharedPreferences("canvas_widget_instances", Context.MODE_PRIVATE)
    fun code(id: Int): String? = prefs.getString("$id", null)
    fun state(id: Int): JsonObject? = prefs.getString("$id.state", null)?.let { Json.parseToJsonElement(it) as? JsonObject }
    fun access(id: Int): List<String> = prefs.getString("$id.access", null)?.split(',').orEmpty()
    fun list(id: Int, index: Int): JsonObject? = prefs.getString("$id.list.$index", null)?.let { Json.parseToJsonElement(it) as? JsonObject }
    fun setCode(id: Int, code: String) = prefs.edit().putString("$id", code).remove("$id.state").commit()
    fun save(id: Int, state: JsonObject, access: List<String>, lists: List<JsonObject?>) = prefs.edit().apply {
        putString("$id.state", state.toString())
        putString("$id.access", access.joinToString(","))
        lists.forEachIndexed { i, list -> if (list == null) remove("$id.list.$i") else putString("$id.list.$i", list.toString()) }
    }.commit()
    fun delete(id: Int) = prefs.edit().apply { prefs.all.keys.filter { it == "$id" || it.startsWith("$id.") }.forEach(::remove) }.apply()
}

/** Runs a placed widget and puts the result on the home screen. */
object WidgetUpdater {
    internal val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val locks = ConcurrentHashMap<Int, Mutex>()
    private val providers = mapOf(CanvasWidgetProvider::class.java to "tasks", LiveClockWidgetProvider::class.java to "clock", MediaControlsWidgetProvider::class.java to "media")

    internal fun ids(context: Context): List<Int> {
        val manager = AppWidgetManager.getInstance(context) ?: return emptyList()
        return providers.keys.flatMap { manager.getAppWidgetIds(ComponentName(context, it)).toList() }
    }

    /** Reloads widgets that show this kind of device data. */
    fun refreshWith(context: Context, access: Access) {
        val store = WidgetStore(context)
        ids(context).filter { access.key in store.access(it) }.forEach { id -> scope.launch { update(context, id, WidgetStep()) } }
    }

    fun refreshAll(context: Context) = ids(context).forEach { id -> scope.launch { update(context, id, WidgetStep()) } }

    fun redrawAll(context: Context) = ids(context).forEach { id -> scope.launch { update(context, id, null) } }

    /** Null [step] only draws again. */
    internal suspend fun update(context: Context, id: Int, step: WidgetStep?) = locks.getOrPut(id) { Mutex() }.withLock {
        val manager = AppWidgetManager.getInstance(context) ?: return@withLock
        val info = manager.getAppWidgetInfo(id) ?: return@withLock
        val store = WidgetStore(context)
        val code = store.code(id) ?: WidgetRuntime.starter(context, providers.entries.firstOrNull { it.key.name == info.provider.className }?.value ?: "tasks")
        val sizes = sizes(manager.getAppWidgetOptions(id))
        try {
            var access = emptyList<String>()
            val engine = WidgetRuntime.engine(context)
            val env = WidgetRuntime.env(context)
            // The access list is code, so it is read before anything runs that could use it.
            if (step != null) access = engine.run(code, { _, _ -> JsonNull }, env, emptyList()).access
            val run = engine.run(code, DeviceHost(context) { access }, env, sizes, store.state(id), step)
            if (step?.action != null && run.error != null) withContext(Dispatchers.Main) { Toast.makeText(context, run.error.take(160), Toast.LENGTH_LONG).show() }
            val images = WidgetImages.load(context, run.trees)
            val screen = context.resources.displayMetrics.let { it.widthPixels * it.heightPixels }
            val lists = MutableList<JsonObject?>(sizes.size) { null }
            val views = withContext(Dispatchers.Main) {
                val builder = WidgetViews(context, WidgetRuntime.palette(context, run.theme), images)
                run.trees.mapIndexed { i, tree ->
                    // Launchers refuse updates whose pictures add up to more than 1.5 screens.
                    val shot = builder.snapshot(tree, sizes[i], (screen * 1.1f / sizes.size).toInt())
                    val list = shot.list?.let { tree.walk().first { node -> node.type() == "list" } }
                    if (list != null) lists[i] = buildJsonObject { put("theme", run.theme); put("width", shot.list!!.width()); put("gap", list.props().num("gap") ?: 0f); put("rows", JsonArray(list.children().take(WidgetViews.MAX_ROWS))) }
                    remote(context, id, i, shot)
                }
            }
            store.save(id, run.state, run.access, lists)
            manager.updateAppWidget(id, combine(sizes, views))
            if (lists.any { it != null }) @Suppress("DEPRECATION") manager.notifyAppWidgetViewDataChanged(id, R.id.widget_list)
            schedule(context, id, run.refreshMinutes, run.trees)
        } catch (e: WidgetScriptException) {
            manager.updateAppWidget(id, RemoteViews(context.packageName, R.layout.widget_error).apply {
                setTextViewText(R.id.widget_error_text, "This widget stopped working. ${e.message.orEmpty().take(140)}")
                setOnClickPendingIntent(R.id.widget_error_text, PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE))
            })
        }
    }

    /** A picture of the widget with sample data for the launcher's "add" sheet. */
    internal suspend fun preview(context: Context, code: String): RemoteViews? = try {
        val size = WidgetSize(330, 215)
        val engine = WidgetRuntime.engine(context)
        val env = WidgetRuntime.env(context)
        val host = SampleHost { throw HostException("offline") }
        val run = engine.run(code, host, env, listOf(size), step = WidgetStep()).let { if (it.error == null) it else engine.run(code, host, env, listOf(size)) }
        val images = WidgetImages.load(context, run.trees)
        val bitmap = withContext(Dispatchers.Main) {
            val d = context.resources.displayMetrics.density
            Bitmap.createBitmap((size.width * d).toInt(), (size.height * d).toInt(), Bitmap.Config.ARGB_8888).also {
                WidgetViews(context, WidgetRuntime.palette(context, run.theme), images) { }.layout(run.trees.single(), size).view.draw(Canvas(it))
            }
        }
        RemoteViews(context.packageName, R.layout.widget).apply { setImageViewBitmap(R.id.widget_image, bitmap) }
    } catch (_: WidgetScriptException) { null }

    internal fun sizes(options: Bundle): List<WidgetSize> {
        fun option(key: String) = options.getInt(key).takeIf { it > 0 }
        val exact = if (Build.VERSION.SDK_INT >= 31) @Suppress("DEPRECATION") options.getParcelableArrayList<SizeF>(AppWidgetManager.OPTION_APPWIDGET_SIZES)?.map { WidgetSize(it.width.toInt(), it.height.toInt()) }.orEmpty() else emptyList()
        // Portrait is the narrow and high pair, landscape the wide and low one.
        val portrait = WidgetSize(option(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH) ?: 180, option(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT) ?: 180)
        val landscape = WidgetSize(option(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH) ?: 180, option(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT) ?: 180)
        return exact.ifEmpty { if (Build.VERSION.SDK_INT >= 31) listOf(portrait) else listOf(landscape, portrait) }.distinct().filter { it.width >= 40 && it.height >= 40 }.take(4).ifEmpty { listOf(WidgetSize(180, 180)) }
    }

    private fun combine(sizes: List<WidgetSize>, views: List<RemoteViews>): RemoteViews = when {
        views.size == 1 -> views[0]
        Build.VERSION.SDK_INT >= 31 -> RemoteViews(sizes.zip(views).associate { (size, view) -> SizeF(size.width.toFloat(), size.height.toFloat()) to view })
        else -> RemoteViews(views[0], views[1])
    }

    private fun remote(context: Context, id: Int, index: Int, shot: WidgetSnapshot) = RemoteViews(context.packageName, R.layout.widget).apply {
        setImageViewBitmap(R.id.widget_image, shot.bitmap)
        setContentDescription(R.id.widget_image, shot.description)
        removeAllViews(R.id.widget_overlay)
        // Taps on the whole widget go below the list, or it could not scroll.
        val (under, over) = shot.zones.partition { shot.list != null && Rect.intersects(it.rect, shot.list) }
        removeAllViews(R.id.widget_underlay)
        under.forEachIndexed { i, zone -> addView(R.id.widget_underlay, zone(context, shot, zone, tapIntent(context, id, "$index/u$i", zone.onTap))) }
        for (text in shot.native) addView(R.id.widget_overlay, native(context, shot, text.rect, text.view, text.node))
        over.forEachIndexed { i, zone -> addView(R.id.widget_overlay, zone(context, shot, zone, tapIntent(context, id, "$index/$i", zone.onTap))) }
        setViewVisibility(R.id.widget_list_place, if (shot.list == null) View.GONE else View.VISIBLE)
        shot.list?.let { rect ->
            place(R.id.widget_list_place, rect, shot)
            @Suppress("DEPRECATION")
            setRemoteAdapter(R.id.widget_list, Intent(context, WidgetListService::class.java).setData(Uri.parse("widgetai://list/$id/$index")))
            val template = Intent(context, CanvasWidgetProvider::class.java).setAction(ACTION_TAP).setData(Uri.parse("widgetai://row/$id/$index"))
            // The launcher fills in which row was tapped, so this one has to be mutable. The receiver is explicit and not exported.
            setPendingIntentTemplate(R.id.widget_list, PendingIntent.getBroadcast(context, 0, template, PendingIntent.FLAG_UPDATE_CURRENT or if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0))
        }
    }

    // Padding is the one way to position a view that works on every Android version.
    private fun RemoteViews.place(view: Int, rect: Rect, shot: WidgetSnapshot) = setViewPadding(view, rect.left, rect.top, maxOf(0, shot.width - rect.right), maxOf(0, shot.height - rect.bottom))

    private fun zone(context: Context, shot: WidgetSnapshot, zone: TapZone, click: PendingIntent) = RemoteViews(context.packageName, R.layout.widget_zone).apply {
        place(R.id.widget_zone, zone.rect, shot)
        setContentDescription(R.id.widget_zone_hit, zone.label)
        setOnClickPendingIntent(R.id.widget_zone_hit, click)
    }

    private fun native(context: Context, shot: WidgetSnapshot, rect: Rect, view: android.widget.TextView, node: JsonObject): RemoteViews {
        val p = node.props()
        val clock = node.type() == "clock"
        return RemoteViews(context.packageName, if (clock) R.layout.widget_clock else R.layout.widget_timer).apply {
            place(R.id.widget_zone, rect, shot)
            val text = R.id.widget_native_text
            setTextViewTextSize(text, TypedValue.COMPLEX_UNIT_PX, view.textSize)
            setTextColor(text, view.currentTextColor)
            setInt(text, "setGravity", view.gravity)
            if (clock) {
                setCharSequence(text, "setFormat12Hour", p.str("format") ?: "h:mm")
                setCharSequence(text, "setFormat24Hour", p.str("format") ?: "HH:mm")
                p.str("timeZone")?.let { setString(text, "setTimeZone", it) }
            } else {
                setChronometerCountDown(text, p.flag("up") != true)
                setChronometer(text, WidgetViews.timerBase(p["at"]?.jsonPrimitive?.doubleOrNull?.toLong() ?: 0L), null, true)
            }
        }
    }

    private fun tapIntent(context: Context, id: Int, place: String, tap: JsonObject): PendingIntent {
        val data = Uri.parse("widgetai://tap/$id/$place")
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        // Links and typing start a screen directly: a receiver may not always do that from the background.
        val screen = when {
            tap["open"] != null -> openIntent(context, tap.getValue("open"))
            tap["input"] != null -> InputActivity.intent(context, id, tap).setData(data)
            else -> null
        }
        return if (screen != null) PendingIntent.getActivity(context, data.hashCode(), screen, flags)
        else PendingIntent.getBroadcast(context, 0, Intent(context, CanvasWidgetProvider::class.java).setAction(ACTION_TAP).setData(data).putExtra(EXTRA_TAP, tap.toString()), flags)
    }

    /** Inexact and without waking the phone: a widget nobody is looking at can wait. Midnight keeps "today" right. */
    private fun schedule(context: Context, id: Int, minutes: Int, trees: List<JsonObject>) {
        val midnight = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, 1); set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 2) }.timeInMillis
        val now = System.currentTimeMillis()
        // A countdown on screen needs a new picture when it ends.
        val timer = trees.asSequence().flatMap { it.walk() }.filter { it.type() == "timer" }.mapNotNull { it.props()["at"]?.jsonPrimitive?.doubleOrNull?.toLong() }.filter { it > now }.minOrNull()
        val next = listOfNotNull(midnight, timer?.plus(500), if (minutes > 0) now + maxOf(minutes, 5) * 60_000L else null).min()
        context.getSystemService(AlarmManager::class.java).set(AlarmManager.RTC, next, alarm(context, id))
    }

    internal fun forget(context: Context, id: Int) {
        context.getSystemService(AlarmManager::class.java).cancel(alarm(context, id))
        WidgetStore(context).delete(id)
        locks.remove(id)
    }

    private fun alarm(context: Context, id: Int) = PendingIntent.getBroadcast(
        context, 0, Intent(context, CanvasWidgetProvider::class.java).setAction(ACTION_REFRESH).setData(Uri.parse("widgetai://refresh/$id")), PendingIntent.FLAG_IMMUTABLE,
    )
}

/** open("https://..."), open({app}), open({action, url, type, package, extras}). */
internal fun openIntent(context: Context, target: JsonElement): Intent {
    val t = target as? JsonObject ?: JsonObject(emptyMap())
    val app = t.str("app") ?: t.str("url")?.takeIf { it.startsWith("app:") }?.removePrefix("app:")
    val intent = if (app != null) context.packageManager.getLaunchIntentForPackage(app) ?: Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$app"))
    else Intent(t.str("action") ?: Intent.ACTION_VIEW).apply {
        val data = t.str("url") ?: t.str("data")
        val type = t.str("type")
        if (data != null) if (type != null) setDataAndType(Uri.parse(data), type) else setData(Uri.parse(data)) else if (type != null) setType(type)
        t.str("package")?.let(::setPackage)
        (t["extras"] as? JsonObject)?.forEach { (key, value) ->
            val v = value as? JsonPrimitive ?: return@forEach
            when {
                v.isString -> putExtra(key, v.content)
                v.booleanOrNull != null -> putExtra(key, v.boolean)
                v.intOrNull != null -> putExtra(key, v.int)
                v.longOrNull != null -> putExtra(key, v.long)
                else -> putExtra(key, v.content)
            }
        }
    }
    return intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
}
