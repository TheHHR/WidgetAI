package com.widgetai.app.renderer

import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import com.widgetai.app.spec.GradientDirection
import com.widgetai.app.spec.WidgetLayer
import com.widgetai.app.spec.WidgetSpec

/** Draws a validated spec into a pixel viewport, centered and without stretching. */
internal class WidgetRenderer(private val spec: WidgetSpec) {
    private val shapePaints = spec.layers.map { layer ->
        if (layer !is WidgetLayer.Shape) return@map null
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = layer.colorArgb
            layer.gradient?.let { fill ->
                val x = layer.x.toFloat()
                val y = layer.y.toFloat()
                val horizontal = fill.direction == GradientDirection.HORIZONTAL
                shader = LinearGradient(x, y, if (horizontal) x + layer.width else x,
                    if (horizontal) y else y + layer.height, fill.startArgb, fill.endArgb, Shader.TileMode.CLAMP)
            }
        }
    }
    private val textLayouts = spec.layers.map { layer ->
        if (layer is WidgetLayer.Text) {
            val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
                color = layer.colorArgb
                textSize = layer.fontSize.toFloat()
            }
            StaticLayout.Builder.obtain(layer.text, 0, layer.text.length, textPaint, layer.width)
                .setIncludePad(false)
                .setMaxLines(1)
                .setEllipsize(TextUtils.TruncateAt.END)
                .build()
        } else {
            null
        }
    }

    fun draw(canvas: Canvas, width: Float, height: Float) {
        if (width <= 0f || height <= 0f) return

        val scale = minOf(width / spec.width, height / spec.height)
        val save = canvas.save()
        try {
            canvas.clipRect(0f, 0f, width, height)
            canvas.translate((width - spec.width * scale) / 2f, (height - spec.height * scale) / 2f)
            canvas.scale(scale, scale)
            canvas.clipRect(0f, 0f, spec.width.toFloat(), spec.height.toFloat())
            canvas.drawColor(spec.backgroundArgb)
            spec.layers.forEachIndexed { index, layer ->
                val left = layer.x.toFloat()
                val top = layer.y.toFloat()
                val right = left + layer.width
                val bottom = top + layer.height
                when (layer) {
                    is WidgetLayer.Rectangle -> {
                        val radius = minOf(layer.radius.toFloat(), minOf(layer.width, layer.height) / 2f)
                        canvas.drawRoundRect(left, top, right, bottom, radius, radius, checkNotNull(shapePaints[index]))
                    }
                    is WidgetLayer.Oval -> canvas.drawOval(left, top, right, bottom, checkNotNull(shapePaints[index]))
                    is WidgetLayer.Text -> {
                        val textSave = canvas.save()
                        try {
                            canvas.clipRect(left, top, right, bottom)
                            canvas.translate(left, top)
                            checkNotNull(textLayouts[index]).draw(canvas)
                        } finally {
                            canvas.restoreToCount(textSave)
                        }
                    }
                }
            }
        } finally {
            canvas.restoreToCount(save)
        }
    }
}
