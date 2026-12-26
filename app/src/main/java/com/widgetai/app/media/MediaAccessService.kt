package com.widgetai.app.media

import android.content.pm.PackageManager
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.service.notification.NotificationListenerService
import android.app.Notification
import android.service.notification.StatusBarNotification
import com.widgetai.app.launcher.WidgetUpdater
import com.widgetai.app.runtime.Access
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.put

/**
 * Media sessions and current notifications, for widgets that name them in `access`. Android binds this after the user
 * grants notification access. Nothing is stored: widgets read what is there when they load.
 */
class MediaAccessService : NotificationListenerService() {
    private val main = Handler(Looper.getMainLooper())
    private var manager: MediaSessionManager? = null
    private var controller: MediaController? = null
    private var callback: MediaController.Callback? = null
    private var displayable = false
    private var playing = false
    private var pending = false
    private var forceRefresh = false

    // The platform orders controllers by priority (the default target for media keys).
    private val sessions = MediaSessionManager.OnActiveSessionsChangedListener { list ->
        if (manager != null) select(list?.firstOrNull())
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        NowPlaying.readNotifications = ::read
        notificationsChanged()
        if (manager != null) return
        forceRefresh = true // The launcher can still hold RemoteViews from a dead process.
        val service = getSystemService(MediaSessionManager::class.java)
        if (service == null || !NowPlaying.hasAccess(this)) {
            disconnect()
            return
        }
        manager = service
        try {
            val listener = NowPlaying.component(this)
            service.addOnActiveSessionsChangedListener(sessions, listener, main)
            select(service.getActiveSessions(listener).firstOrNull())
        } catch (_: SecurityException) {
            disconnect()
        }
    }

    private fun select(next: MediaController?) {
        if (next != null && next.sessionToken == controller?.sessionToken) return
        releaseController()
        controller = next
        if (next != null) {
            val listener = object : MediaController.Callback() {
                override fun onMetadataChanged(metadata: MediaMetadata?) {
                    if (controller === next && displayable) scheduleRead()
                }

                override fun onPlaybackStateChanged(state: PlaybackState?) {
                    if (controller === next && (displayable != state.canDisplay() || playing != state.isPlaying())) {
                        displayable = state.canDisplay()
                        playing = state.isPlaying()
                        scheduleRead()
                    }
                }

                override fun onSessionDestroyed() {
                    if (controller === next) select(null)
                }
            }
            callback = listener
            next.registerCallback(listener, main)
            displayable = next.playbackState.canDisplay()
            playing = next.playbackState.isPlaying()
        }
        scheduleRead()
    }

    private fun releaseController() {
        callback?.let { controller?.unregisterCallback(it) }
        callback = null
        controller = null
        displayable = false
        playing = false
    }

    private fun scheduleRead() {
        if (!pending) {
            pending = true
            main.post(readLatest)
        }
    }

    private val readLatest = Runnable {
        pending = false
        if (!NowPlaying.hasAccess(this)) disconnect()
        else {
            // Read only after a session/metadata change, never on playback position ticks.
            val track = if (displayable) try {
                controller?.let { it.metadata?.toTrack(playing, it.packageName) }
            } catch (_: RuntimeException) {
                null // Malformed or inaccessible foreign metadata. Never keep the previous track.
            } else null
            publish(track)
        }
    }

    private fun publish(track: Track?) {
        val changed = NowPlaying.replace(track)
        if (changed || forceRefresh) {
            forceRefresh = false
            WidgetUpdater.refreshWith(applicationContext, Access.MEDIA)
        }
    }

    private fun disconnect() {
        main.removeCallbacks(readLatest)
        pending = false
        try {
            manager?.removeOnActiveSessionsChangedListener(sessions)
        } catch (_: SecurityException) {
            // Access may already be revoked. Always clear the local state below.
        }
        manager = null
        releaseController()
        publish(null)
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) = notificationsChanged()
    override fun onNotificationRemoved(sbn: StatusBarNotification) = notificationsChanged()

    // Progress notifications can change many times a second.
    private val refreshNotifications = Runnable { WidgetUpdater.refreshWith(applicationContext, Access.NOTIFICATIONS) }
    private fun notificationsChanged() {
        main.removeCallbacks(refreshNotifications)
        main.postDelayed(refreshNotifications, 2_000)
    }

    private fun read() = buildJsonArray {
        val shown = try { activeNotifications.orEmpty() } catch (_: SecurityException) { emptyArray() }
        for (item in shown.sortedByDescending { it.postTime }) {
            val extras = item.notification.extras
            val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
            val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
            if (item.isOngoing || item.notification.flags and Notification.FLAG_GROUP_SUMMARY != 0 || (title.isEmpty() && text.isEmpty())) continue
            val app = try { packageManager.getApplicationLabel(packageManager.getApplicationInfo(item.packageName, 0)).toString() } catch (_: PackageManager.NameNotFoundException) { item.packageName }
            addJsonObject { put("id", item.key); put("app", app); put("package", item.packageName); put("title", title.take(200)); put("text", text.take(500)); put("time", item.postTime) }
        }
    }

    override fun onListenerDisconnected() {
        NowPlaying.readNotifications = null
        main.removeCallbacks(refreshNotifications)
        disconnect()
        super.onListenerDisconnected()
    }
}

// An active controller need not publish playback state. A paused track remains resumable.
private fun PlaybackState?.canDisplay() = when (this?.state) {
    PlaybackState.STATE_NONE, PlaybackState.STATE_STOPPED, PlaybackState.STATE_ERROR -> false
    else -> true
}

private fun PlaybackState?.isPlaying() = this?.state == PlaybackState.STATE_PLAYING || this?.state == PlaybackState.STATE_BUFFERING
