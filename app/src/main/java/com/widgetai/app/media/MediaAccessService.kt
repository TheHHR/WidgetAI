package com.widgetai.app.media

import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.service.notification.NotificationListenerService
import com.widgetai.app.launcher.refreshMediaWidgets

/** Notification contents are not used. Android binds this service after the user grants access. */
class MediaAccessService : NotificationListenerService() {
    private val main = Handler(Looper.getMainLooper())
    private var manager: MediaSessionManager? = null
    private var controller: MediaController? = null
    private var callback: MediaController.Callback? = null
    private var displayable = false
    private var pending = false
    private var forceRefresh = false

    // The platform orders controllers by priority (the default target for media keys).
    private val sessions = MediaSessionManager.OnActiveSessionsChangedListener { list ->
        if (manager != null) select(list?.firstOrNull())
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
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
                    if (controller === next && displayable != state.canDisplay()) {
                        displayable = state.canDisplay()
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
        }
        scheduleRead()
    }

    private fun releaseController() {
        callback?.let { controller?.unregisterCallback(it) }
        callback = null
        controller = null
        displayable = false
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
                controller?.metadata?.toTrack()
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
            refreshMediaWidgets(applicationContext)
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

    override fun onListenerDisconnected() {
        disconnect()
        super.onListenerDisconnected()
    }
}

// An active controller need not publish playback state. A paused track remains resumable.
private fun PlaybackState?.canDisplay() = when (this?.state) {
    PlaybackState.STATE_NONE, PlaybackState.STATE_STOPPED, PlaybackState.STATE_ERROR -> false
    else -> true
}
