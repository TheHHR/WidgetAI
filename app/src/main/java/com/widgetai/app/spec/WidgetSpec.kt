package com.widgetai.app.spec

import java.util.Collections

/** Validated widget. Dimensions and layer coordinates are in virtual canvas units. */
class WidgetSpec internal constructor(
    val version: Int,
    val width: Int,
    val height: Int,
    val backgroundArgb: Int,
    layers: List<WidgetLayer>,
    val feature: WidgetFeature? = null,
) {
    /** Back-to-front drawing order. */
    val layers: List<WidgetLayer> = Collections.unmodifiableList(ArrayList(layers))
}

enum class WidgetFeature { CLOCK, MEDIA }

enum class GradientDirection { HORIZONTAL, VERTICAL }

class GradientFill internal constructor(
    val startArgb: Int,
    val endArgb: Int,
    val direction: GradientDirection,
)

sealed class WidgetLayer(
    val x: Int,
    val y: Int,
    val width: Int,
    val height: Int,
    val colorArgb: Int,
) {
    sealed class Shape(
        x: Int, y: Int, width: Int, height: Int, colorArgb: Int,
        val gradient: GradientFill?,
    ) : WidgetLayer(x, y, width, height, colorArgb)

    class Rectangle internal constructor(
        x: Int, y: Int, width: Int, height: Int, colorArgb: Int,
        val radius: Int, gradient: GradientFill? = null,
    ) : Shape(x, y, width, height, colorArgb, gradient)

    class Oval internal constructor(
        x: Int, y: Int, width: Int, height: Int, colorArgb: Int, gradient: GradientFill?,
    ) : Shape(x, y, width, height, colorArgb, gradient)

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
  "background": "#F4ECD9",
  "layers": [
    {"type": "oval", "x": 204, "y": 34, "width": 92, "height": 92, "color": "#D2C7AC"},
    {"type": "oval", "x": 216, "y": 46, "width": 68, "height": 68, "color": "#F4ECD9"},
    {"type": "oval", "x": 236, "y": 66, "width": 28, "height": 28, "color": "#AD492A"},
    {"type": "text", "x": 24, "y": 38, "width": 176, "height": 44,
     "color": "#25291F", "text": "One thing", "fontSize": 36},
    {"type": "text", "x": 24, "y": 80, "width": 176, "height": 44,
     "color": "#25291F", "text": "at a time.", "fontSize": 36}
  ]
}
"""

const val LIVE_CLOCK_JSON = """
{
  "version": 1, "width": 320, "height": 160, "background": "#12243B", "feature": "clock",
  "layers": [
    {"type": "text", "x": 24, "y": 25, "width": 172, "height": 36,
     "color": "#EFF5FA", "text": "Local time", "fontSize": 26},
    {"type": "oval", "x": 240, "y": 22, "width": 36, "height": 36, "color": "#E9B97D"},
    {"type": "rect", "x": 224, "y": 42, "width": 68, "height": 20, "color": "#12243B"},
    {"type": "rect", "x": 220, "y": 46, "width": 76, "height": 4, "color": "#E9B97D"}
  ]
}
"""

const val MEDIA_CONTROLS_JSON = """
{
  "version": 1, "width": 320, "height": 160, "background": "#302036", "feature": "media",
  "layers": [
    {"type": "text", "x": 24, "y": 25, "width": 196, "height": 36,
     "color": "#FFF1F4", "text": "Playback", "fontSize": 26},
    {"type": "oval", "x": 244, "y": 14, "width": 52, "height": 52, "color": "#DCACA2"},
    {"type": "oval", "x": 251, "y": 21, "width": 38, "height": 38, "color": "#302036"},
    {"type": "oval", "x": 260, "y": 30, "width": 20, "height": 20, "color": "#DCACA2"},
    {"type": "oval", "x": 267, "y": 37, "width": 6, "height": 6, "color": "#302036"}
  ]
}
"""
