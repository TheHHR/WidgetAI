package com.widgetai.app.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.widgetai.app.media.NowPlaying

@Composable
internal fun MediaAccessCard() {
    val context = LocalContext.current
    var granted by remember { mutableStateOf(false) }
    var unavailable by remember { mutableStateOf(false) }
    LifecycleResumeEffect(context) {
        granted = NowPlaying.hasAccess(context)
        onPauseOrDispose { }
    }
    Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Album artwork", style = MaterialTheme.typography.titleMedium)
            SupportingText(if (granted) "Access granted. Compatible players can show artwork and track details on your media widget."
                else "Optional. Show the current track and its cover on your home screen. Playback buttons work without access.")
            SupportingText("Android requires notification access for media sessions. WidgetAI doesn’t read notification contents or send playback data to your AI provider. Revoke access here anytime.")
            OutlinedButton(onClick = {
                try {
                    val detail = NowPlaying.settingsIntent(context)
                    try { context.startActivity(detail) } catch (_: ActivityNotFoundException) {
                        context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                    }
                    unavailable = false
                }
                catch (_: ActivityNotFoundException) { unavailable = true }
                catch (_: SecurityException) { unavailable = true }
            }) { Text(if (granted) "Manage notification access" else "Open notification access") }
            if (unavailable) SupportingText("Open Android Settings and search for ‘Notification access’, then select WidgetAI.")
        }
    }
}
