package com.widgetai.app.spec

import java.util.Collections

/** Validated widget. Dimensions and layer coordinates are in virtual canvas units. */
class WidgetSpec internal constructor(
    val version: Int,
    val width: Int,
    val height: Int,
    val backgroundArgb: Int,
    layers: List<WidgetLayer>,
) {
    /** Back-to-front drawing order. */
    val layers: List<WidgetLayer> = Collections.unmodifiableList(ArrayList(layers))
}

sealed class WidgetLayer(
    val x: Int,
    val y: Int,
    val width: Int,
    val height: Int,
    val colorArgb: Int,
) {
    class Rectangle internal constructor(
        x: Int, y: Int, width: Int, height: Int, colorArgb: Int,
        val radius: Int,
    ) : WidgetLayer(x, y, width, height, colorArgb)

    class Text internal constructor(
        x: Int, y: Int, width: Int, height: Int, colorArgb: Int,
        val text: String,
        val fontSize: Int,
    ) : WidgetLayer(x, y, width, height, colorArgb)
}

const val SAMPLE_WIDGET_JSON = """
{
  "version": 1,
  "width": 320,
  "height": 160,
  "background": "#17162A",
  "layers": [
    {"type": "rect", "x": 12, "y": 12, "width": 296, "height": 136,
     "color": "#302B55", "radius": 16},
    {"type": "text", "x": 28, "y": 34, "width": 264, "height": 40,
     "color": "#FFFFFF", "text": "Hello, widgets", "fontSize": 28},
    {"type": "text", "x": 28, "y": 88, "width": 264, "height": 28,
     "color": "#DDD6FF", "text": "Made from a widget spec", "fontSize": 16}
  ]
}
"""
