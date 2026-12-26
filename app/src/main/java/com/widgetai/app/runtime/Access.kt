package com.widgetai.app.runtime

import android.Manifest.permission.*
import android.app.AppOpsManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Process
import android.provider.Settings
import com.widgetai.app.media.NowPlaying

/** Everything a widget can ask for. A widget must name it in `access`, and Android must have granted it to the app. */
enum class Access(val key: String, val title: String, val reason: String, private vararg val permissions: String) {
    LOCATION("location", "Location", "Weather, places and distances where you are.", ACCESS_FINE_LOCATION, ACCESS_COARSE_LOCATION),
    CALENDAR("calendar", "Calendar", "Read your events, and add one when you tap.", READ_CALENDAR, WRITE_CALENDAR),
    CONTACTS("contacts", "Contacts", "Names, numbers and photos.", READ_CONTACTS),
    MEDIA("media", "Now playing", "Track, artist and cover. Android files this under notification access."),
    NOTIFICATIONS("notifications", "Notifications", "Title and text of the notifications you have now."),
    USAGE("usage", "Screen time", "How long you used each app today."),
    ACTIVITY("activity", "Steps", "The phone's step counter.", *since(29, "android.permission.ACTIVITY_RECOGNITION")),
    PHOTOS("photos", "Photos", "Pictures on this device.", if (Build.VERSION.SDK_INT >= 33) "android.permission.READ_MEDIA_IMAGES" else READ_EXTERNAL_STORAGE),
    CALL_LOG("call_log", "Call history", "Recent and missed calls.", READ_CALL_LOG),
    SMS("sms", "Text messages", "Read messages on this device.", READ_SMS),
    SMS_SEND("sms_send", "Send text messages", "Only when you tap. Your carrier may charge.", SEND_SMS),
    PHONE("phone", "Phone calls", "Start a call when you tap.", CALL_PHONE),
    NOTIFY("notify", "Post notifications", "Show a notification when you tap.", *since(33, "android.permission.POST_NOTIFICATIONS")),
    AI("ai", "Your AI provider", "The widget can ask your model questions. Your provider may charge.");

    fun granted(context: Context): Boolean = when (this) {
        MEDIA, NOTIFICATIONS -> NowPlaying.hasAccess(context)
        USAGE -> context.getSystemService(AppOpsManager::class.java).let {
            @Suppress("DEPRECATION")
            it.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName) == AppOpsManager.MODE_ALLOWED
        }
        // Approximate location is enough.
        LOCATION -> permissions.any { context.has(it) }
        else -> permissions.all { context.has(it) }
    }

    /** Widgets refresh while the app is closed, which Android treats as a separate, second location grant. */
    fun needsBackground(context: Context) = this == LOCATION && granted(context) && Build.VERSION.SDK_INT >= 29 && !context.has(BACKGROUND_LOCATION)

    /** Runtime permissions to request next. Empty when a settings screen grants this instead. */
    fun request(context: Context): Array<String> = if (needsBackground(context)) arrayOf(BACKGROUND_LOCATION) else Array(permissions.size) { permissions[it] }

    fun settings(context: Context): Intent = when (this) {
        MEDIA, NOTIFICATIONS -> NowPlaying.settingsIntent(context)
        USAGE -> Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)
        else -> Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
    }

    companion object {
        private const val BACKGROUND_LOCATION = "android.permission.ACCESS_BACKGROUND_LOCATION"
        fun of(key: String) = entries.firstOrNull { it.key == key }
        private fun Context.has(permission: String) = checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
    }
}

private fun since(sdk: Int, permission: String): Array<String> = if (Build.VERSION.SDK_INT >= sdk) arrayOf(permission) else emptyArray()
