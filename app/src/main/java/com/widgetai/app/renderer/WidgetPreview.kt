package com.widgetai.app.renderer

import android.graphics.Color
import android.util.TypedValue
import android.view.Gravity
import android.widget.TextClock
import android.widget.TextView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.widgetai.app.spec.WidgetFeature
import com.widgetai.app.spec.WidgetLayer
import com.widgetai.app.spec.WidgetSpec

/** Preview for a parsed widget; parent may size it with [modifier]. */
@Composable
fun WidgetPreview(spec: WidgetSpec, modifier: Modifier = Modifier) {
    val renderer = remember(spec) { WidgetRenderer(spec) }
    val description = remember(spec) {
        val text = spec.layers.filterIsInstance<WidgetLayer.Text>().joinToString(". ") { it.text }
        if (text.isEmpty()) "Widget preview" else "Widget preview: $text"
    }

    BoxWithConstraints(modifier, contentAlignment = Alignment.Center, propagateMinConstraints = true) {
        val width = if (maxWidth == Dp.Infinity) 320.dp else maxWidth
        // ponytail: Cap height in scrolling screens; add zoom if tall specs need closer inspection.
        val height = (width * (spec.height.toFloat() / spec.width)).coerceIn(1.dp, 320.dp)
        Box(Modifier.size(width, height)) {
            Canvas(Modifier.fillMaxSize().semantics {
                role = Role.Image
                contentDescription = description
            }) {
                drawIntoCanvas { renderer.draw(it.nativeCanvas, size.width, size.height) }
            }
            spec.feature?.let { feature ->
                key(feature) {
                    AndroidView(
                        modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().fillMaxHeight(0.5f),
                        factory = { context ->
                            val view = when (feature) {
                                WidgetFeature.CLOCK -> TextClock(context) // System locale and 12/24-hour preference.
                                WidgetFeature.MEDIA -> TextView(context).apply {
                                    text = "Previous   ·   Play/Pause   ·   Next"
                                    contentDescription = "Media controls preview: previous, play or pause, next"
                                }
                            }
                            view.apply {
                                gravity = Gravity.CENTER
                                maxLines = 1
                                setBackgroundColor(0xED17162A.toInt())
                                setTextColor(Color.WHITE)
                                val maxSp = if (feature == WidgetFeature.CLOCK) 22 else 16
                                setAutoSizeTextTypeUniformWithConfiguration(4, maxSp, 1, TypedValue.COMPLEX_UNIT_SP)
                            }
                        },
                    )
                }
            }
        }
    }
}
