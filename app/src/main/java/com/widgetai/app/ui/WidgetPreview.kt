package com.widgetai.app.ui

import android.app.Activity
import android.content.ActivityNotFoundException
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.Toast
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.activity.compose.LocalActivity
import com.widgetai.app.launcher.InputActivity
import com.widgetai.app.launcher.openIntent
import com.widgetai.app.launcher.showInput
import com.widgetai.app.renderer.WidgetImages
import com.widgetai.app.renderer.WidgetViews
import com.widgetai.app.runtime.Access
import com.widgetai.app.runtime.DeviceHost
import com.widgetai.app.runtime.SampleHost
import com.widgetai.app.runtime.WidgetCheck
import com.widgetai.app.runtime.WidgetHttp
import com.widgetai.app.runtime.WidgetRun
import com.widgetai.app.runtime.WidgetRuntime
import com.widgetai.app.runtime.WidgetScriptException
import com.widgetai.app.runtime.WidgetSize
import com.widgetai.app.runtime.WidgetStep
import kotlinx.coroutines.launch
import kotlinx.serialization.json.*

/** A running widget you can tap, at each home-screen size. Nothing it saves is kept. [onResult] gets a script error or null. */
@Composable
internal fun LivePreview(code: String, onResult: (String?) -> Unit = {}) {
    val context = LocalContext.current
    val activity = LocalActivity.current
    val scope = rememberCoroutineScope()
    val configuration = LocalConfiguration.current
    var sizeName by remember { mutableStateOf("wide") }
    var run by remember(code) { mutableStateOf<WidgetRun?>(null) }
    var error by remember(code) { mutableStateOf<String?>(null) }
    var grants by remember { mutableIntStateOf(0) }
    val size = WidgetCheck.sizes.getValue(sizeName)

    suspend fun step(step: WidgetStep?) {
        try {
            val engine = WidgetRuntime.engine(context)
            val env = WidgetRuntime.env(context)
            // The access list is code too, so read it before running anything that could use it.
            val access = run?.access ?: engine.run(code, { _, _ -> JsonNull }, env, emptyList()).access
            val real = access.all { key -> Access.of(key)?.granted(context) == true }
            val host = if (real) DeviceHost(context.applicationContext) { access } else SampleHost(WidgetHttp::fetch)
            val next = engine.run(code, host, env, listOf(size), run?.state, step)
            run = next
            error = null
            onResult(null)
            if (step?.action != null && next.error != null) Toast.makeText(context, next.error, Toast.LENGTH_LONG).show()
        } catch (e: WidgetScriptException) {
            error = e.message
            onResult(e.message)
        }
    }
    fun act(tap: JsonObject) {
        val open = tap["open"]
        when {
            open != null -> try { context.startActivity(openIntent(context, open)) } catch (_: ActivityNotFoundException) { Toast.makeText(context, "No app can open this", Toast.LENGTH_SHORT).show() }
            tap["input"] != null -> activity?.showInput(tap) { text -> act(InputActivity.withText(tap, text)) }
            else -> scope.launch { step(WidgetStep(tap.getValue("action").jsonPrimitive.content, tap["args"] as? JsonObject ?: JsonObject(emptyMap()))) }
        }
    }
    // New access starts over, so sample data never lingers next to the real thing.
    LaunchedEffect(code, grants) { run = null; step(null); if (run?.hasLoad == true) step(WidgetStep()) }
    LaunchedEffect(sizeName, configuration) { if (run != null) step(null) }

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            WidgetCheck.sizes.keys.forEach { name -> FilterChip(selected = name == sizeName, onClick = { sizeName = name }, label = { Text(name.replaceFirstChar(Char::uppercase)) }) }
        }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        run?.let { shown ->
            WidgetPicture(shown, size, ::act)
            val access = shown.access.mapNotNull(Access::of)
            if (access.isNotEmpty()) {
                if (access.any { !it.granted(context) }) SupportingText("Shown with sample data until you allow access.")
                AccessCard(access) { grants++ }
            }
        }
    }
}

/** Draws one finished run. Scales down when the screen is narrower than the widget. */
@Composable
internal fun WidgetPicture(run: WidgetRun, size: WidgetSize, onTap: (JsonObject) -> Unit) {
    val context = LocalContext.current
    var views by remember { mutableStateOf<Pair<WidgetRun, android.view.View>?>(null) }
    LaunchedEffect(run) {
        // A run still in flight for the previous size is replaced before it is drawn.
        val images = WidgetImages.load(context, run.trees)
        views = run to WidgetViews(context, WidgetRuntime.palette(context, run.theme), images, onTap).layout(run.trees.single(), size).view
    }
    BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        val scale = minOf(1f, maxWidth.value / size.width)
        Box(Modifier.size((size.width * scale).dp, (size.height * scale).dp)) {
            views?.let { (_, view) ->
                AndroidView(factory = { FrameLayout(it) }, modifier = Modifier.size((size.width * scale).dp, (size.height * scale).dp), update = { holder ->
                    if (holder.getChildAt(0) !== view) {
                        (view.parent as? ViewGroup)?.removeView(view)
                        holder.removeAllViews()
                        val density = context.resources.displayMetrics.density
                        holder.clipChildren = false
                        holder.addView(view, FrameLayout.LayoutParams((size.width * density).toInt(), (size.height * density).toInt()))
                        view.pivotX = 0f; view.pivotY = 0f; view.scaleX = scale; view.scaleY = scale
                    }
                })
            }
        }
    }
}

/** The first picture of a saved widget with sample data, for the library. */
@Composable
internal fun WidgetThumbnail(code: String) {
    val context = LocalContext.current
    val size = WidgetSize(330, 175)
    var run by remember(code) { mutableStateOf<WidgetRun?>(null) }
    LaunchedEffect(code) {
        run = try {
            val engine = WidgetRuntime.engine(context)
            // No network for a list of pictures; device data is made up.
            val host = SampleHost { throw com.widgetai.app.runtime.HostException("offline") }
            val first = engine.run(code, host, WidgetRuntime.env(context), listOf(size), step = null)
            if (!first.hasLoad) first else engine.run(code, host, WidgetRuntime.env(context), listOf(size), first.state, WidgetStep()).takeIf { it.error == null } ?: first
        } catch (_: WidgetScriptException) { null }
    }
    val shown = run
    if (shown != null) WidgetPicture(shown, size) { } else SupportingText("Preview unavailable")
}
