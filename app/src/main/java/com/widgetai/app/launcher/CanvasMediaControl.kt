package com.widgetai.app.launcher

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.os.SystemClock
import android.view.KeyEvent
import com.widgetai.app.R

internal enum class CanvasMediaControl(val viewId: Int, private val keyCode: Int) {
    PREVIOUS(R.id.canvas_media_previous, KeyEvent.KEYCODE_MEDIA_PREVIOUS),
    TOGGLE(R.id.canvas_media_toggle, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE),
    NEXT(R.id.canvas_media_next, KeyEvent.KEYCODE_MEDIA_NEXT);

    val action = "com.widgetai.app.launcher.MEDIA_$name"

    fun click(context: Context): PendingIntent = PendingIntent.getBroadcast(
        context, 0, Intent(context, CanvasWidgetProvider::class.java).setAction(action), PendingIntent.FLAG_IMMUTABLE,
    )

    fun dispatch(context: Context) {
        val audio = context.getSystemService(AudioManager::class.java) ?: return
        val downTime = SystemClock.uptimeMillis()
        audio.dispatchMediaKeyEvent(KeyEvent(downTime, downTime, KeyEvent.ACTION_DOWN, keyCode, 0))
        audio.dispatchMediaKeyEvent(KeyEvent(downTime, SystemClock.uptimeMillis(), KeyEvent.ACTION_UP, keyCode, 0))
    }
}
