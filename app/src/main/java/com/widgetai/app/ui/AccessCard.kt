package com.widgetai.app.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.widgetai.app.launcher.WidgetUpdater
import com.widgetai.app.runtime.Access

/** What a widget can reach, whether Android allows it, and the way to change that. */
@Composable
internal fun AccessCard(items: List<Access>, onChanged: () -> Unit = {}) {
    val context = LocalContext.current
    val activity = LocalActivity.current
    fun read() = items.associateWith { it.granted(context) to it.needsBackground(context) }
    var state by remember(items) { mutableStateOf(read()) }
    fun update() {
        val now = read()
        if (now == state) return
        state = now
        WidgetUpdater.refreshAll(context.applicationContext)
        onChanged()
    }
    // Some access is granted on a settings screen, so look again on return.
    LifecycleResumeEffect(items) { update(); onPauseOrDispose { } }
    var asking by remember { mutableStateOf<Access?>(null) }
    fun settings(access: Access) = try { context.startActivity(access.settings(context)) } catch (_: ActivityNotFoundException) { context.startActivity(Intent(Settings.ACTION_SETTINGS)) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        val access = asking
        asking = null
        // After a second refusal Android shows no dialog any more; only its settings screen can allow it.
        if (access != null && result.isNotEmpty() && result.values.none { it } && activity != null && result.keys.none { activity.shouldShowRequestPermissionRationale(it) }) settings(access)
        update()
    }
    Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
            for (access in items) {
                val (granted, background) = state.getValue(access)
                Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(access.title, style = MaterialTheme.typography.titleMedium)
                        SupportingText(if (background) "Allowed while the app is open. Choose “Allow all the time” so widgets can update on their own." else access.reason)
                    }
                    val permissions = access.request(context)
                    if (granted && !background) Text(if (access == Access.AI) "On" else "Allowed", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
                    else TextButton(onClick = { if (permissions.isEmpty()) settings(access) else { asking = access; launcher.launch(permissions) } }) { Text(if (background) "Always allow" else "Allow") }
                }
            }
        }
    }
}
