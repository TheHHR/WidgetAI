package com.widgetai.app.media

import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.Build
import android.provider.Settings
import kotlinx.serialization.json.JsonArray

/** Process-local display data. Treat art as read-only; never persist the snapshot. */
data class Track(val title: String?, val artist: String?, val art: Bitmap?, val playing: Boolean, val app: String)

object NowPlaying {
    @Volatile private var track: Track? = null

    /** Null while the listener is not connected. */
    @Volatile internal var readNotifications: (() -> JsonArray)? = null

    fun notifications(context: Context): JsonArray = readNotifications?.takeIf { hasAccess(context) }?.invoke() ?: JsonArray(emptyList())

    internal fun component(context: Context) = ComponentName(context, MediaAccessService::class.java)

    fun hasAccess(context: Context): Boolean = try {
        val listener = component(context)
        if (Build.VERSION.SDK_INT >= 27) {
            context.getSystemService(NotificationManager::class.java)?.isNotificationListenerAccessGranted(listener) == true
        } else {
            Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners")
                ?.split(':')?.any { ComponentName.unflattenFromString(it) == listener } == true
        }
    } catch (_: SecurityException) {
        false
    }

    fun settingsIntent(context: Context): Intent = if (Build.VERSION.SDK_INT >= 30) {
        Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS).putExtra(
            Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, component(context).flattenToString(),
        )
    } else Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)

    /** Null while disconnected, ungranted, or when the priority session has no displayable track. */
    fun current(context: Context): Track? = track?.takeIf { hasAccess(context) }

    // Only the service (main thread) publishes. Equal pixels need no RemoteViews update.
    internal fun replace(next: Track?): Boolean {
        val old = track
        if (old == next || (old != null && next != null && old.title == next.title && old.artist == next.artist && old.playing == next.playing && old.app == next.app &&
                old.art != null && next.art != null && old.art.sameAs(next.art))) return false
        track = next
        return true
    }
}
