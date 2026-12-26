package com.widgetai.app.renderer

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.view.View
import android.view.View.MeasureSpec
import android.widget.FrameLayout
import android.widget.TextView
import androidx.core.graphics.PathParser
import kotlinx.serialization.json.*

/** A leaf that paints itself. Takes the room it is given, or [desired] when it may choose. */
@SuppressLint("ViewConstructor")
internal class DrawView(context: Context, private val desired: (Int) -> Pair<Int, Int>, private val paint: Canvas.(Float, Float) -> Unit) : View(context) {
    override fun onMeasure(w: Int, h: Int) {
        val room = if (MeasureSpec.getMode(w) == MeasureSpec.UNSPECIFIED) 0 else MeasureSpec.getSize(w)
        val width = if (MeasureSpec.getMode(w) == MeasureSpec.EXACTLY) room else desired(room).first.let { if (room > 0) minOf(it, room) else it }
        setMeasuredDimension(width, resolveSize(desired(width).second, h))
    }

    override fun onDraw(canvas: Canvas) = canvas.paint(width.toFloat(), height.toFloat())
}

/** Shrinks single-line text to its room, down to half its size, before it would be cut. */
internal fun TextView.fit(widthSpec: Int, base: Float, sample: String) {
    if (MeasureSpec.getMode(widthSpec) == MeasureSpec.UNSPECIFIED) return
    val room = MeasureSpec.getSize(widthSpec) - paddingLeft - paddingRight
    var size = base
    paint.textSize = size
    while (size > base * 0.5f && paint.measureText(sample) > room) {
        size *= 0.95f
        paint.textSize = size
    }
    setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, size)
}

@SuppressLint("ViewConstructor", "AppCompatCustomView")
internal class FitText(context: Context, private val base: Float, private val shrink: Boolean) : TextView(context) {
    override fun onMeasure(w: Int, h: Int) {
        if (shrink) fit(w, base, text.toString())
        super.onMeasure(w, h)
    }
}

@SuppressLint("ViewConstructor")
internal class FitClock(context: Context, private val base: Float, private val sample: String) : android.widget.TextClock(context) {
    override fun onMeasure(w: Int, h: Int) { fit(w, base, sample); super.onMeasure(w, h) }
}

@SuppressLint("ViewConstructor")
internal class FitTimer(context: Context, private val base: Float, private val sample: String) : android.widget.Chronometer(context) {
    override fun onMeasure(w: Int, h: Int) { fit(w, base, sample); super.onMeasure(w, h) }
}

/** Clips itself and its children to rounded corners. Works on the software canvas, unlike outline clipping. */
@SuppressLint("ViewConstructor")
internal class RoundFrame(context: Context, private val radius: Float) : FrameLayout(context) {
    private val outline = Path()
    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        outline.reset()
        outline.addRoundRect(0f, 0f, w.toFloat(), h.toFloat(), radius, radius, Path.Direction.CW)
    }

    override fun draw(canvas: Canvas) {
        val save = canvas.save()
        canvas.clipPath(outline)
        super.draw(canvas)
        canvas.restoreToCount(save)
    }
}

@SuppressLint("ViewConstructor")
internal class RingFrame(context: Context, private val value: Float, private val thickness: Float, private val color: Int, private val track: Int) : FrameLayout(context) {
    private val brush = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = thickness; strokeCap = Paint.Cap.ROUND }
    init { setWillNotDraw(false) }
    override fun onDraw(canvas: Canvas) {
        val r = (minOf(width, height) - thickness) / 2
        val box = RectF(width / 2f - r, height / 2f - r, width / 2f + r, height / 2f + r)
        brush.color = track
        canvas.drawOval(box, brush)
        brush.color = color
        if (value > 0) canvas.drawArc(box, -90f, 360 * value, false, brush)
    }
}

internal fun Canvas.drawImage(bitmap: Bitmap, w: Float, h: Float, radius: Float, contain: Boolean) {
    val scale = if (contain) minOf(w / bitmap.width, h / bitmap.height) else maxOf(w / bitmap.width, h / bitmap.height)
    val dw = bitmap.width * scale
    val dh = bitmap.height * scale
    val brush = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    brush.shader = BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
        setLocalMatrix(Matrix().apply { setScale(scale, scale); postTranslate((w - dw) / 2, (h - dh) / 2) })
    }
    val box = if (contain) RectF((w - dw) / 2, (h - dh) / 2, (w + dw) / 2, (h + dh) / 2) else RectF(0f, 0f, w, h)
    drawRoundRect(box, radius, radius, brush)
}

internal class ChartStyle(val type: String, val color: Int, val soft: Int, val ink: Int, val highlight: Int?, val density: Float)

internal fun Canvas.drawChart(values: List<Float>, labels: List<String>?, style: ChartStyle, w: Float, h: Float) {
    if (values.isEmpty()) return
    val d = style.density
    val brush = Paint(Paint.ANTI_ALIAS_FLAG)
    val step = w / values.size
    var bottom = h
    if (labels != null && h > 40 * d) {
        brush.textSize = 11 * d
        brush.textAlign = Paint.Align.CENTER
        brush.color = style.ink
        // Skip labels that would touch instead of drawing them over each other.
        val widest = labels.maxOf { brush.measureText(it) }
        val every = maxOf(1, kotlin.math.ceil((widest + 4 * d) / step).toInt())
        labels.take(values.size).forEachIndexed { i, label -> if (i % every == 0) drawText(label, step * (i + 0.5f), h - 2 * d, brush) }
        bottom = h - 16 * d
    }
    val top = 3 * d
    if (style.type == "bar" || values.size < 2) {
        val low = minOf(values.min(), 0f)
        val high = maxOf(values.max(), if (low == 0f) 0.001f else 0f)
        val span = high - low
        fun y(v: Float) = top + (high - v) / span * (bottom - top)
        val bar = minOf(step * 0.62f, 28 * d)
        values.forEachIndexed { i, v ->
            brush.color = if (style.highlight == null || style.highlight == i) style.color else style.soft
            val x = step * (i + 0.5f)
            val a = minOf(y(v), y(0f))
            val b = maxOf(y(v), y(0f))
            // A zero still shows where its bar will grow.
            drawRoundRect(x - bar / 2, minOf(a, b - 3 * d), x + bar / 2, b, minOf(bar / 3, 5 * d), minOf(bar / 3, 5 * d), brush)
        }
        return
    }
    val low = values.min()
    val span = (values.max() - low).takeIf { it > 0 } ?: 1f
    val edge = 4 * d
    fun x(i: Int) = if (labels != null) step * (i + 0.5f) else edge + (w - 2 * edge) * i / (values.size - 1)
    fun y(v: Float) = top + edge + (1 - (v - low) / span) * (bottom - top - 2 * edge)
    val line = Path()
    values.forEachIndexed { i, v -> if (i == 0) line.moveTo(x(i), y(v)) else line.lineTo(x(i), y(v)) }
    if (style.type == "area") {
        val area = Path(line).apply { lineTo(x(values.lastIndex), bottom); lineTo(x(0), bottom); close() }
        brush.shader = LinearGradient(0f, top, 0f, bottom, (style.color and 0xFFFFFF) or (0x59 shl 24), style.color and 0xFFFFFF, Shader.TileMode.CLAMP)
        drawPath(area, brush)
        brush.shader = null
    }
    brush.color = style.color
    brush.style = Paint.Style.STROKE
    brush.strokeWidth = 2.5f * d
    brush.strokeJoin = Paint.Join.ROUND
    brush.strokeCap = Paint.Cap.ROUND
    drawPath(line, brush)
    brush.style = Paint.Style.FILL
    val mark = (style.highlight ?: values.lastIndex).coerceIn(values.indices)
    drawCircle(x(mark), y(values[mark]), 4 * d, brush)
}

/** Free drawing in the widget's own units, scaled evenly and centered. Bad commands are skipped, not fatal. */
internal fun Canvas.drawCommands(commands: JsonArray, box: List<Float>, w: Float, h: Float, color: (String) -> Int) {
    val scale = minOf(w / box[0], h / box[1])
    translate((w - box[0] * scale) / 2, (h - box[1] * scale) / 2)
    scale(scale, scale)
    for (item in commands.take(500)) {
        val c = item as? JsonObject ?: continue
        fun num(key: String) = (c[key] as? JsonPrimitive)?.floatOrNull
        fun nums(key: String, count: Int) = (c[key] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.floatOrNull }?.takeIf { it.size >= count }
        fun word(key: String) = (c[key] as? JsonPrimitive)?.contentOrNull
        val path = Path()
        var line = false
        nums("rect", 4)?.let { (x, y, rw, rh) -> val r = num("radius") ?: 0f; path.addRoundRect(x, y, x + rw, y + rh, r, r, Path.Direction.CW) }
        nums("oval", 4)?.let { (x, y, rw, rh) -> path.addOval(x, y, x + rw, y + rh, Path.Direction.CW) }
        nums("circle", 3)?.let { (x, y, r) -> path.addCircle(x, y, r, Path.Direction.CW) }
        nums("line", 4)?.let { (x, y, x2, y2) -> path.moveTo(x, y); path.lineTo(x2, y2); line = true }
        word("path")?.let { data -> try { PathParser.createPathFromPathData(data)?.let(path::addPath) } catch (_: RuntimeException) { } }
        val brush = Paint(Paint.ANTI_ALIAS_FLAG)
        val fills = (c["fill"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
        val alpha = ((num("opacity") ?: 1f).coerceIn(0f, 1f) * 255).toInt()
        val text = word("text")
        if (text != null) {
            brush.color = color(word("fill") ?: word("color") ?: "text")
            brush.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            brush.textSize = num("size") ?: 12f
            num("max")?.let { while (brush.textSize > 4 && brush.measureText(text) > it) brush.textSize *= 0.95f }
            brush.textAlign = when (word("anchor") ?: word("align")) { "middle", "center" -> Paint.Align.CENTER; "end", "right" -> Paint.Align.RIGHT; else -> Paint.Align.LEFT }
            if (alpha < 255) brush.alpha = alpha
            drawText(text, num("x") ?: 0f, num("y") ?: 0f, brush)
            continue
        }
        val stroke = word("stroke") ?: if (line) word("color") ?: word("fill") ?: "text" else null
        val fill = word("fill") ?: if (stroke == null && fills == null) "accent" else null
        if (!line && (fill != null || fills != null) && fill != "none") {
            if (fills != null && fills.size >= 2) {
                val b = RectF().also { @Suppress("DEPRECATION") path.computeBounds(it, true) }
                val across = word("dir") == "horizontal"
                brush.shader = LinearGradient(b.left, b.top, if (across) b.right else b.left, if (across) b.top else b.bottom, fills.map(color).toIntArray(), null, Shader.TileMode.CLAMP)
            } else brush.color = color(fill ?: fills!!.firstOrNull() ?: "accent")
            if (alpha < 255) brush.alpha = alpha
            drawPath(path, brush)
        }
        if (stroke != null) {
            brush.shader = null
            brush.style = Paint.Style.STROKE
            brush.color = color(stroke)
            if (alpha < 255) brush.alpha = alpha
            brush.strokeWidth = num("lineWidth") ?: num("strokeWidth") ?: 2f
            brush.strokeCap = Paint.Cap.ROUND
            brush.strokeJoin = Paint.Join.ROUND
            drawPath(path, brush)
        }
    }
}
