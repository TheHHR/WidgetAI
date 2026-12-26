package com.widgetai.app.runtime

import android.annotation.SuppressLint
import android.app.ActivityManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.database.Cursor
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.location.Location
import android.location.LocationManager
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.StatFs
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.provider.CalendarContract
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.telephony.SmsManager
import android.view.KeyEvent
import android.widget.Toast
import com.widgetai.app.R
import com.widgetai.app.WidgetApplication
import com.widgetai.app.data.WidgetGenerationException
import com.widgetai.app.media.NowPlaying
import java.util.Calendar
import kotlin.coroutines.resume
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.*

/** The real phone. [declared] is the widget's own `access` list; anything else is refused even when the app holds the permission. */
class DeviceHost(private val context: Context, private val declared: () -> List<String>) : WidgetHost {
    private val resolver = context.contentResolver

    override suspend fun call(name: String, args: JsonObject): JsonElement = try {
        run(name, args)
    } catch (_: SecurityException) {
        throw HostException("Android refused $name. Access may be missing")
    }

    private suspend fun run(name: String, args: JsonObject): JsonElement {
        fun text(key: String) = args[key]?.jsonPrimitive?.contentOrNull ?: throw HostException("$name needs $key")
        when (name) {
            "location" -> need(Access.LOCATION)
            "calendar" -> need(Access.CALENDAR)
            "contacts" -> need(Access.CONTACTS)
            "media" -> need(Access.MEDIA)
            "notifications" -> need(Access.NOTIFICATIONS)
            "screenTime" -> need(Access.USAGE)
            "sms" -> need(Access.SMS_SEND)
            "call" -> need(Access.PHONE)
            "notify" -> need(Access.NOTIFY)
            "ai" -> need(Access.AI)
            "query", "insert" -> forUri(text("uri"))?.let(::need)
        }
        return when (name) {
            "fetch" -> WidgetHttp.fetch(args)
            "ai" -> ai(text("prompt"), args["system"]?.jsonPrimitive?.contentOrNull)
            "status" -> status()
            "location" -> location()
            "calendar" -> calendar(args["days"]?.jsonPrimitive?.intOrNull ?: 7)
            "contacts" -> contacts(args["query"]?.jsonPrimitive?.contentOrNull, args["starred"]?.jsonPrimitive?.booleanOrNull == true)
            "media" -> media()
            "notifications" -> NowPlaying.notifications(context)
            "apps" -> apps()
            "screenTime" -> screenTime()
            "sensor" -> sensor(text("type"))
            "query" -> query(args)
            "insert" -> {
                val values = ContentValues()
                (args["values"] as? JsonObject)?.forEach { (key, value) -> value.jsonPrimitive.let { v -> v.longOrNull?.takeUnless { _ -> v.isString }?.let { values.put(key, it) } ?: values.put(key, v.contentOrNull) } }
                JsonPrimitive(resolver.insert(Uri.parse(text("uri")), values)?.toString())
            }
            "mediaKey" -> { mediaKey(text("key")); JsonNull }
            "torch" -> { torch(args["on"]?.jsonPrimitive?.booleanOrNull == true); JsonNull }
            "volume" -> {
                val audio = context.getSystemService(AudioManager::class.java)
                val top = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                audio.setStreamVolume(AudioManager.STREAM_MUSIC, ((args["percent"]?.jsonPrimitive?.floatOrNull ?: 0f).coerceIn(0f, 100f) * top / 100).roundToInt(), AudioManager.FLAG_SHOW_UI)
                JsonNull
            }
            "vibrate" -> { context.getSystemService(Vibrator::class.java).vibrate(VibrationEffect.createOneShot((args["ms"]?.jsonPrimitive?.longOrNull ?: 40).coerceIn(1, 3_000), VibrationEffect.DEFAULT_AMPLITUDE)); JsonNull }
            "copy" -> { context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Widget", text("text"))); JsonNull }
            "toast" -> withContext(Dispatchers.Main) { Toast.makeText(context, text("text").take(200), Toast.LENGTH_SHORT).show(); JsonNull }
            "notify" -> { notify(text("title"), text("text")); JsonNull }
            "sms" -> {
                @Suppress("DEPRECATION")
                val sms = if (Build.VERSION.SDK_INT >= 31) context.getSystemService(SmsManager::class.java) else SmsManager.getDefault()
                sms.sendMultipartTextMessage(text("number"), null, sms.divideMessage(text("text")), null, null)
                JsonNull
            }
            "call" -> { context.startActivity(Intent(Intent.ACTION_CALL, Uri.fromParts("tel", text("number"), null)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); JsonNull }
            else -> throw HostException("device.$name does not exist")
        }
    }

    private fun need(access: Access) {
        if (access.key !in declared()) throw HostException("Add \"${access.key}\" to the widget's access list")
        if (!access.granted(context)) throw HostException("${access.title} access is not allowed yet. Open WidgetAI to allow it")
    }

    private fun forUri(uri: String): Access? = when (Uri.parse(uri).authority) {
        "com.android.calendar" -> Access.CALENDAR
        "com.android.contacts", "contacts" -> Access.CONTACTS
        "call_log" -> Access.CALL_LOG
        "sms", "mms", "mms-sms" -> Access.SMS
        "media" -> Access.PHOTOS
        else -> null
    }

    private suspend fun ai(prompt: String, system: String?): JsonElement {
        // Widgets run unattended and every call may cost money.
        val prefs = context.getSharedPreferences("widget_ai_calls", Context.MODE_PRIVATE)
        val day = System.currentTimeMillis() / 86_400_000
        val used = if (prefs.getLong("day", 0) == day) prefs.getInt("count", 0) else 0
        if (used >= MAX_AI_CALLS) throw HostException("The limit of $MAX_AI_CALLS AI calls a day for all widgets is reached")
        prefs.edit().putLong("day", day).putInt("count", used + 1).apply()
        return try {
            JsonPrimitive((context.applicationContext as WidgetApplication).settings.ask(system ?: "Answer for a small phone widget: short plain text, no Markdown.", prompt))
        } catch (e: WidgetGenerationException) {
            throw HostException(e.message ?: "The AI provider did not answer")
        }
    }

    private fun status() = buildJsonObject {
        val battery = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = battery?.getIntExtra(BatteryManager.EXTRA_LEVEL, 0) ?: 0
        put("battery", level * 100 / maxOf(1, battery?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100))
        put("charging", (battery?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0)
        val net = context.getSystemService(ConnectivityManager::class.java).let { it.getNetworkCapabilities(it.activeNetwork) }
        put("network", when {
            net == null -> "none"
            net.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "wifi"
            net.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "mobile"
            else -> "other"
        })
        val audio = context.getSystemService(AudioManager::class.java)
        put("volume", audio.getStreamVolume(AudioManager.STREAM_MUSIC) * 100 / maxOf(1, audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)))
        put("ringer", when (audio.ringerMode) { AudioManager.RINGER_MODE_SILENT -> "silent"; AudioManager.RINGER_MODE_VIBRATE -> "vibrate"; else -> "normal" })
        put("torch", torchOn)
        val disk = StatFs(Environment.getDataDirectory().path)
        put("storageFree", disk.availableBytes); put("storageTotal", disk.totalBytes)
        val memory = ActivityManager.MemoryInfo().also { context.getSystemService(ActivityManager::class.java).getMemoryInfo(it) }
        put("memoryFree", memory.availMem); put("memoryTotal", memory.totalMem)
        put("model", Build.MODEL); put("uptime", SystemClock.elapsedRealtime())
    }

    @SuppressLint("MissingPermission")
    private suspend fun location(): JsonElement {
        val manager = context.getSystemService(LocationManager::class.java)
        val saved = context.getSharedPreferences("widget_location", Context.MODE_PRIVATE)
        val last = manager.getProviders(true).mapNotNull { manager.getLastKnownLocation(it) }.maxByOrNull { it.time }
        val stale = last == null || System.currentTimeMillis() - last.time > 30 * 60_000
        val fresh = if (stale && Build.VERSION.SDK_INT >= 30) {
            val provider = listOf("fused", LocationManager.NETWORK_PROVIDER, LocationManager.GPS_PROVIDER).firstOrNull { manager.isProviderEnabled(it) }
            provider?.let {
                withTimeoutOrNull(12_000) {
                    suspendCancellableCoroutine<Location?> { cont -> manager.getCurrentLocation(it, null, context.mainExecutor) { found -> if (cont.isActive) cont.resume(found) } }
                }
            }
        } else null
        val found = fresh ?: last
        if (found != null) saved.edit().putString("last", "${found.latitude},${found.longitude},${found.accuracy}").apply()
        // Android can withhold location while the app is closed. The last place it did give is better than nothing.
        val (lat, lon, accuracy) = found?.let { listOf(it.latitude, it.longitude, it.accuracy.toDouble()) }
            ?: saved.getString("last", null)?.split(',')?.mapNotNull { it.toDoubleOrNull() }?.takeIf { it.size == 3 }
            ?: throw HostException("The phone has no location yet. Turn on Location and try again")
        return buildJsonObject { put("latitude", lat); put("longitude", lon); put("accuracy", accuracy) }
    }

    private fun calendar(days: Int): JsonElement {
        val now = System.currentTimeMillis()
        val uri = CalendarContract.Instances.CONTENT_URI.buildUpon().let { ContentUris.appendId(it, now); ContentUris.appendId(it, now + days.coerceIn(1, 366) * 86_400_000L); it.build() }
        val columns = arrayOf("event_id", "title", "begin", "end", "allDay", "eventLocation", "displayColor", "visible")
        return resolver.query(uri, columns, "visible = 1", null, "begin ASC").rows(200) { c ->
            val allDay = c.getInt(4) == 1
            // All-day events are stored as UTC midnights. Shift them to the same calendar day here.
            val shift = if (allDay) java.util.TimeZone.getDefault().getOffset(c.getLong(2)).toLong() else 0L
            buildJsonObject {
                put("id", c.getLong(0)); put("title", c.getString(1) ?: "Untitled"); put("start", c.getLong(2) - shift); put("end", c.getLong(3) - shift)
                put("allDay", allDay); put("location", c.getString(5).orEmpty()); put("color", "#%06X".format(c.getInt(6) and 0xFFFFFF))
            }
        }
    }

    private fun contacts(query: String?, starred: Boolean): JsonElement {
        val columns = arrayOf(Phone.CONTACT_ID, Phone.DISPLAY_NAME, Phone.NUMBER, Phone.PHOTO_THUMBNAIL_URI, Phone.STARRED)
        val where = listOfNotNull(if (query.isNullOrBlank()) null else "${Phone.DISPLAY_NAME} LIKE ?", if (starred) "${Phone.STARRED} = 1" else null).joinToString(" AND ").ifEmpty { null }
        val rows = resolver.query(Phone.CONTENT_URI, columns, where, if (query.isNullOrBlank()) null else arrayOf("%$query%"), "${Phone.STARRED} DESC, ${Phone.DISPLAY_NAME} ASC").rows(300) { c ->
            buildJsonObject { put("id", c.getLong(0)); put("name", c.getString(1).orEmpty()); put("phone", c.getString(2).orEmpty()); put("photo", c.getString(3)); put("starred", c.getInt(4) == 1) }
        }
        return JsonArray(rows.distinctBy { (it as JsonObject)["id"] })
    }

    private fun media(): JsonElement {
        val track = NowPlaying.current(context) ?: return JsonNull
        // The number changes with the cover, so a cached picture is never shown for the wrong track.
        return buildJsonObject { put("title", track.title); put("artist", track.artist); put("playing", track.playing); put("art", track.art?.let { "media:${it.generationId}" }); put("app", track.app) }
    }

    private fun apps(): JsonElement {
        val packages = context.packageManager
        return packages.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
            .map { it.loadLabel(packages).toString() to it.activityInfo.packageName }.distinctBy { it.second }.sortedBy { it.first.lowercase() }
            .let { list -> buildJsonArray { list.forEach { (name, id) -> addJsonObject { put("name", name); put("package", id) } } } }
    }

    private fun screenTime(): JsonElement {
        val midnight = Calendar.getInstance().apply { set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }.timeInMillis
        val now = System.currentTimeMillis()
        // Daily totals cover odd ranges on some phones, so add up foreground sessions since midnight.
        val events = context.getSystemService(UsageStatsManager::class.java).queryEvents(midnight, now)
        val totals = HashMap<String, Long>()
        var current: String? = null
        var since = midnight
        val event = UsageEvents.Event()
        while (events.hasNextEvent()) {
            events.getNextEvent(event)
            @Suppress("DEPRECATION")
            when (event.eventType) {
                UsageEvents.Event.MOVE_TO_FOREGROUND -> {
                    current?.let { totals.merge(it, event.timeStamp - since, Long::plus) }
                    current = event.packageName; since = event.timeStamp
                }
                UsageEvents.Event.MOVE_TO_BACKGROUND -> if (event.packageName == current) { totals.merge(event.packageName, event.timeStamp - since, Long::plus); current = null }
                UsageEvents.Event.SCREEN_NON_INTERACTIVE -> { current?.let { totals.merge(it, event.timeStamp - since, Long::plus) }; current = null }
            }
        }
        current?.let { totals.merge(it, now - since, Long::plus) }
        val packages = context.packageManager
        // Launchers and system screens are not what people mean by screen time.
        val used = totals.filterKeys { packages.getLaunchIntentForPackage(it) != null }.toList().sortedByDescending { it.second }
        return buildJsonObject {
            put("total", used.sumOf { it.second })
            putJsonArray("apps") {
                used.take(20).forEach { (id, ms) -> addJsonObject { put("name", packages.getApplicationLabel(packages.getApplicationInfo(id, 0)).toString()); put("package", id); put("ms", ms) } }
            }
        }
    }

    private suspend fun sensor(type: String): JsonElement {
        if (type.startsWith("step")) need(Access.ACTIVITY)
        val manager = context.getSystemService(SensorManager::class.java)
        val sensor = manager.getSensorList(Sensor.TYPE_ALL).firstOrNull { it.stringType == "android.sensor.$type" } ?: throw HostException("This phone has no $type sensor")
        val values = withTimeoutOrNull(4_000) {
            suspendCancellableCoroutine<FloatArray> { cont ->
                val listener = object : SensorEventListener {
                    override fun onSensorChanged(event: SensorEvent) { manager.unregisterListener(this); if (cont.isActive) cont.resume(event.values.clone()) }
                    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
                }
                cont.invokeOnCancellation { manager.unregisterListener(listener) }
                manager.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_NORMAL, Handler(Looper.getMainLooper()))
            }
        } ?: throw HostException("The $type sensor gave no reading")
        return buildJsonArray { values.forEach { value -> add(value) } }
    }

    private fun query(args: JsonObject): JsonElement {
        fun list(key: String) = (args[key] as? JsonArray)?.map { it.jsonPrimitive.content }?.toTypedArray()
        val cursor = try {
            resolver.query(Uri.parse(args.getValue("uri").jsonPrimitive.content), list("columns"), args["where"]?.jsonPrimitive?.contentOrNull, list("args"), args["sort"]?.jsonPrimitive?.contentOrNull)
        } catch (e: RuntimeException) {
            if (e is SecurityException) throw e
            throw HostException("query failed: ${e.message?.take(160)}")
        }
        return cursor.rows((args["limit"]?.jsonPrimitive?.intOrNull ?: 100).coerceIn(1, 500)) { c ->
            buildJsonObject {
                for (i in 0 until c.columnCount) when (c.getType(i)) {
                    Cursor.FIELD_TYPE_INTEGER -> put(c.getColumnName(i), c.getLong(i))
                    Cursor.FIELD_TYPE_FLOAT -> put(c.getColumnName(i), c.getDouble(i))
                    Cursor.FIELD_TYPE_STRING -> put(c.getColumnName(i), c.getString(i))
                    else -> put(c.getColumnName(i), JsonNull)
                }
            }
        }
    }

    private fun Cursor?.rows(limit: Int, read: (Cursor) -> JsonObject): JsonArray = buildJsonArray {
        this@rows?.use { var left = limit; while (left-- > 0 && it.moveToNext()) add(read(it)) }
    }

    private fun mediaKey(key: String) {
        val code = when (key) {
            "toggle", "play", "pause" -> KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
            "next" -> KeyEvent.KEYCODE_MEDIA_NEXT
            "previous" -> KeyEvent.KEYCODE_MEDIA_PREVIOUS
            "stop" -> KeyEvent.KEYCODE_MEDIA_STOP
            else -> throw HostException("mediaKey takes toggle, next, previous or stop")
        }
        val audio = context.getSystemService(AudioManager::class.java)
        val at = SystemClock.uptimeMillis()
        audio.dispatchMediaKeyEvent(KeyEvent(at, at, KeyEvent.ACTION_DOWN, code, 0))
        audio.dispatchMediaKeyEvent(KeyEvent(at, SystemClock.uptimeMillis(), KeyEvent.ACTION_UP, code, 0))
    }

    private fun torch(on: Boolean) {
        val cameras = context.getSystemService(CameraManager::class.java)
        val id = cameras.cameraIdList.firstOrNull { cameras.getCameraCharacteristics(it)[CameraCharacteristics.FLASH_INFO_AVAILABLE] == true } ?: throw HostException("This phone has no flashlight")
        try { cameras.setTorchMode(id, on) } catch (e: Exception) { throw HostException("The flashlight is not available: ${e.message?.take(80)}") }
        torchOn = on
    }

    private fun notify(title: String, text: String) {
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel("widgets", "Widgets", NotificationManager.IMPORTANCE_DEFAULT))
        val open = context.packageManager.getLaunchIntentForPackage(context.packageName)?.let { PendingIntent.getActivity(context, 0, it, PendingIntent.FLAG_IMMUTABLE) }
        manager.notify(title.hashCode(), android.app.Notification.Builder(context, "widgets").setSmallIcon(R.drawable.ic_widgetai).setContentTitle(title).setContentText(text).setContentIntent(open).setAutoCancel(true).build())
    }

    companion object {
        private const val MAX_AI_CALLS = 50
        // Android reports torch changes only to registered callbacks; WidgetApplication keeps this current.
        @Volatile var torchOn = false
    }
}
