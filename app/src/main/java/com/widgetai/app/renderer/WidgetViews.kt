package com.widgetai.app.renderer

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.SystemClock
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.Chronometer
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextClock
import android.widget.TextView
import com.widgetai.app.R
import com.widgetai.app.runtime.WidgetSize
import com.widgetai.app.runtime.children
import com.widgetai.app.runtime.walk
import kotlin.math.roundToInt
import kotlinx.serialization.json.*

/** What a tap on part of a widget does: {action, args, input} or {open}. */
class TapZone(val rect: Rect, val onTap: JsonObject, val label: String)

/** Text the launcher keeps ticking, so it is a real view above the picture. */
class NativeText(val rect: Rect, val view: TextView, val node: JsonObject)

class WidgetSnapshot(
    val width: Int, val height: Int,
    val bitmap: Bitmap, val zones: List<TapZone>, val native: List<NativeText>, val list: Rect?, val description: String,
)

class LaidOut(val view: View, val problems: List<String>)

/**
 * Builds a widget's component tree from ordinary Android views, so layout, text and right-to-left behave as the platform does.
 * The home screen gets a picture of it plus tap zones; the in-app preview shows the views themselves.
 * Call on the main thread.
 */
class WidgetViews(
    private val context: Context, private val palette: Palette, private val images: Map<String, Bitmap>, private val onTap: ((JsonObject) -> Unit)? = null,
) {
    private val density = context.resources.displayMetrics.density
    private val fontScale = context.resources.configuration.fontScale.coerceIn(0.85f, 1.3f)
    private val iconFont: Typeface = context.resources.getFont(R.font.material_icons)
    private var scale = 1f
    private var rescue = false
    private var strip = false

    /** Lays the tree out, tightening it step by step when it does not fit. Problems left over are what a person would see. */
    fun layout(tree: JsonObject, size: WidgetSize): LaidOut {
        strip = size.height < 120
        var best: LaidOut? = null
        for ((tryScale, tryRescue) in listOf(1f to false, 1f to true, 0.92f to true, 0.84f to true, 0.76f to true, 0.68f to true)) {
            scale = tryScale
            rescue = tryRescue
            val root = root(tree)
            exactly(root, px(size.width), px(size.height))
            val problems = problems(root)
            if (best == null || problems.size < best.problems.size) best = LaidOut(root, problems)
            if (problems.isEmpty()) break
        }
        return best!!
    }

    fun snapshot(tree: JsonObject, size: WidgetSize, maxPixels: Int): WidgetSnapshot {
        val root = layout(tree, size).view
        val native = mutableListOf<NativeText>()
        var list: Rect? = null
        visit(root) { view, rect ->
            when (view.getTag(R.id.widget_native)) {
                "text" -> { native += NativeText(rect, view as TextView, view.getTag(R.id.widget_node) as JsonObject); view.visibility = View.INVISIBLE }
                "list" -> { list = rect; view.visibility = View.INVISIBLE }
            }
        }
        return WidgetSnapshot(root.width, root.height, picture(root, maxPixels), zones(root), native, list, describe(tree))
    }

    /** One row of a List, drawn for the launcher's own scrolling list. */
    fun row(node: JsonObject, widthPx: Int, gapPx: Int): WidgetSnapshot {
        val holder = FrameLayout(context)
        val view = view(node, palette.bg)
        holder.addView(view, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        holder.setPadding(0, 0, 0, gapPx)
        measure(holder, widthPx)
        return WidgetSnapshot(holder.width, holder.height, picture(holder, Int.MAX_VALUE), zones(holder), emptyList(), null, describe(node))
    }

    private fun measure(view: View, widthPx: Int) {
        view.measure(View.MeasureSpec.makeMeasureSpec(widthPx, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        view.layout(0, 0, view.measuredWidth, maxOf(1, view.measuredHeight))
    }

    private fun exactly(view: View, w: Int, h: Int) {
        view.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
        view.layout(0, 0, w, h)
    }

    private fun picture(view: View, maxPixels: Int): Bitmap {
        val shrink = minOf(1f, kotlin.math.sqrt(maxPixels / (view.width.toFloat() * view.height)))
        val bitmap = Bitmap.createBitmap(maxOf(1, (view.width * shrink).toInt()), maxOf(1, (view.height * shrink).toInt()), Bitmap.Config.ARGB_8888)
        view.draw(Canvas(bitmap).apply { scale(shrink, shrink) })
        return bitmap
    }

    // ---------- tree ----------
    private fun root(tree: JsonObject): View {
        val p = tree.props()
        val ground = p.str("bg")?.let(palette::find) ?: palette.bg
        val frame = RoundFrame(context, cornerRadius(context))
        frame.setBackgroundColor(Palette.over(ground, palette.bg))
        val child = view(tree, Palette.over(ground, palette.bg), if (strip) listOf(8f, 16f) else listOf(16f, 16f))
        frame.addView(child, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        return frame
    }

    private fun view(node: JsonObject, under: Int, defaultPad: List<Float> = listOf(0f, 0f), parentAlign: String? = null): View {
        val p = node.props()
        val color = p.str("bg")?.let(palette::find)
        val gradient = (p["bg"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.let(palette::find) }?.takeIf { it.size >= 2 }
        val ground = gradient?.let { Palette.mix(it.first(), it.last(), 0.5f) } ?: color?.let { Palette.over(it, under) } ?: under
        val type = node.type()
        val view: View = when (type) {
            "column", "row" -> linear(node, p, ground, type == "column")
            "box" -> FrameLayout(context).also { fillBox(it, node, p, ground) }
            "ring" -> {
                val ink = Palette.readable(find(p, "accent"), ground, 2.0)
                RingFrame(context, p.num("value") ?: 0f, dp(p.num("thickness") ?: ((p.num("size") ?: 64f) / 9)), ink, palette.track).also { fillBox(it, node, buildJsonObject { p.forEach { (k, v) -> put(k, v) }; put("align", "center") }, ground) }
            }
            "text" -> text(p, ground, parentAlign)
            "icon" -> icon(p, ground)
            "image" -> image(p)
            "progress" -> {
                val ink = Palette.readable(find(p, "accent"), ground, 2.0)
                val value = p.num("value") ?: 0f
                DrawView(context, { it to px(p.num("height") ?: 8f) }) { w, h ->
                    val brush = Paint(Paint.ANTI_ALIAS_FLAG)
                    brush.color = palette.track
                    drawRoundRect(0f, 0f, w, h, h / 2, h / 2, brush)
                    brush.color = ink
                    if (value > 0) drawRoundRect(0f, 0f, maxOf(h, w * value), h, h / 2, h / 2, brush)
                }
            }
            "chart" -> {
                val values = (p["values"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.floatOrNull }.orEmpty()
                val labels = (p["labels"] as? JsonArray)?.map { (it as? JsonPrimitive)?.contentOrNull.orEmpty() }
                val ink = Palette.readable(find(p, "accent"), ground, 2.0)
                val highlight = p.num("highlight")?.toInt()?.let { if (it < 0) values.size + it else it }
                val style = ChartStyle(p.str("type") ?: "bar", ink, Palette.mix(ground, ink, 0.4f), Palette.readable(palette.muted, ground, 4.5), highlight, density * scale)
                DrawView(context, { (if (it > 0) it else px(120f)) to px(p.num("height") ?: 72f) }) { w, h -> drawChart(values, labels, style, w, h) }
            }
            "canvas" -> {
                val box = (p["viewBox"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.floatOrNull }.orEmpty().takeLast(2).takeIf { it.size == 2 && it.all { n -> n > 0 } } ?: listOf(100f, 100f)
                val commands = p["draw"] as? JsonArray ?: JsonArray(emptyList())
                DrawView(context, { w -> (if (w > 0) w else px(100f)) to (p.num("height")?.let(::px) ?: ((if (w > 0) w else px(100f)) * box[1] / box[0]).toInt()) }) { w, h ->
                    drawCommands(commands, box, w, h) { palette.find(it) ?: palette.text }
                }
            }
            "clock", "timer" -> ticking(node, p, ground, type == "clock")
            "list" -> list(node, p, ground)
            "divider" -> View(context).apply { setBackgroundColor(palette.track); minimumHeight = px(1f) }
            else -> View(context)
        }
        view.setTag(R.id.widget_node, node)
        if (type != "icon") pad(p["pad"], defaultPad).let { (v, h) -> if (v > 0 || h > 0) view.setPadding(px(h), px(v), px(h), px(v)) }
        val border = p.str("border")?.let(palette::find)
        if (type != "image" && (color != null || gradient != null || border != null)) view.background = GradientDrawable().apply {
            if (gradient != null) {
                orientation = if (p.str("bgDir") == "horizontal") GradientDrawable.Orientation.LEFT_RIGHT else GradientDrawable.Orientation.TOP_BOTTOM
                colors = gradient.toIntArray()
            } else setColor(color ?: 0)
            cornerRadius = dp(p.num("radius") ?: 0f)
            if (border != null) setStroke(maxOf(1, px(p.num("borderWidth") ?: 1f)), border)
        }
        p.num("minHeight")?.let { view.minimumHeight = px(it) }
        p.num("opacity")?.let { view.alpha = it.coerceIn(0f, 1f) }
        p.str("label")?.let { view.contentDescription = it }
        (p["onTap"] as? JsonObject)?.let { tap ->
            view.setTag(R.id.widget_tap, tap)
            if (onTap != null) {
                view.isClickable = true
                view.isFocusable = true
                if (view.contentDescription == null) view.contentDescription = describe(node)
                view.setOnClickListener { onTap.invoke(tap) }
            }
        }
        return view
    }

    private fun linear(node: JsonObject, p: JsonObject, ground: Int, vertical: Boolean): LinearLayout {
        val layout = LinearLayout(context)
        layout.orientation = if (vertical) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
        layout.isBaselineAligned = !vertical && p.str("align") == "baseline"
        val align = p.str("align")
        val children = node.children()
        val anyGrow = children.any { it.grows(vertical) }
        // A long text beside a button takes the slack, not the button's room.
        val giveWay = if (rescue && !vertical && !anyGrow && p.str("justify") !in setOf("center", "end")) children.firstOrNull { it.type() == "text" || it.type() == "column" } else null
        val gap = px(p.num("gap") ?: 0f)
        val justify = p.str("justify")
        layout.gravity = when (justify) {
            "center" -> if (vertical) Gravity.CENTER_VERTICAL else Gravity.CENTER_HORIZONTAL
            "end" -> if (vertical) Gravity.BOTTOM else Gravity.END
            else -> if (vertical) Gravity.TOP else Gravity.START
        }
        children.forEachIndexed { i, child ->
            val c = child.props()
            val spread = justify == "between" && !anyGrow && giveWay == null
            if (i > 0 && spread) layout.addView(View(context), LinearLayout.LayoutParams(if (vertical) 1 else 0, if (vertical) 0 else 1, 1f))
            val view = view(child, ground, parentAlign = if (vertical) align else null)
            val main = c[if (vertical) "height" else "width"]
            val cross = c[if (vertical) "width" else "height"]
            val grow = when {
                child === giveWay -> 1f
                child.grows(vertical) -> c.num("grow") ?: 1f
                else -> 0f
            }
            val mainSize = if (grow > 0) 0 else length(main) ?: ownSize(child, vertical) ?: WRAP_CONTENT
            val crossSize = length(cross) ?: ownSize(child, !vertical) ?: when {
                child.fills(!vertical) -> MATCH_PARENT
                vertical && align == null && child.type() !in fixed -> MATCH_PARENT
                align == "stretch" -> MATCH_PARENT
                else -> WRAP_CONTENT
            }
            val lp = LinearLayout.LayoutParams(if (vertical) crossSize else mainSize, if (vertical) mainSize else crossSize, grow)
            lp.gravity = when (align) {
                "center" -> if (vertical) Gravity.CENTER_HORIZONTAL else Gravity.CENTER_VERTICAL
                "end" -> if (vertical) Gravity.END else Gravity.BOTTOM
                "start" -> if (vertical) Gravity.START else Gravity.TOP
                "baseline" -> -1
                else -> if (vertical) Gravity.START else Gravity.CENTER_VERTICAL
            }
            if (i > 0 && gap > 0) if (vertical) lp.topMargin = gap else lp.marginStart = gap
            layout.addView(view, lp)
        }
        return layout
    }

    private fun fillBox(box: FrameLayout, node: JsonObject, p: JsonObject, ground: Int) {
        for (child in node.children()) {
            val c = child.props()
            val place = c.str("place") ?: p.str("align")
            val stretch = place == null && child.type() !in fixed
            val w = length(c["width"]) ?: ownSize(child, false) ?: if (stretch || child.fills(false)) MATCH_PARENT else WRAP_CONTENT
            val h = length(c["height"]) ?: ownSize(child, true) ?: if (child.fills(true) || (stretch && child.type() != "text")) MATCH_PARENT else WRAP_CONTENT
            box.addView(view(child, ground, parentAlign = if (place == "center") "center" else null), FrameLayout.LayoutParams(w, h, gravity(place)))
        }
    }

    private fun text(p: JsonObject, ground: Int, parentAlign: String?): TextView {
        val style = p.str("style") ?: "body"
        val base = p.num("size") ?: when (style) { "hero", "display" -> if (strip) 30f else 48f; "title", "headline" -> 24f; "label" -> 14f; "caption", "small" -> 13f; else -> 15f }
        val size = maxOf(11f, base * scale) * density * fontScale
        val big = style in heroes || style == "title"
        val bold = p.flag("bold") ?: (big || style == "label")
        val lines = p.num("lines")?.toInt()?.coerceIn(1, 40) ?: when { big -> 1; style == "body" -> 4; else -> 2 }
        return FitText(context, size, lines == 1 && (big || p.flag("fit") == true)).apply {
            text = p.str("text").orEmpty().take(4_000)
            dress(this, size, bold, Palette.readable(find(p, if (style == "caption" || style == "small") "muted" else "text"), ground, if (base >= 24 || (bold && base >= 18)) 3.0 else 4.5))
            maxLines = lines
            if (lines == 1) isSingleLine = true
            ellipsize = TextUtils.TruncateAt.END
            if (p.flag("strike") == true) paintFlags = paintFlags or Paint.STRIKE_THRU_TEXT_FLAG
            gravity = when (p.str("align") ?: parentAlign) { "center" -> Gravity.CENTER; "end" -> Gravity.END or Gravity.CENTER_VERTICAL; else -> Gravity.START or Gravity.CENTER_VERTICAL }
        }
    }

    private fun dress(view: TextView, size: Float, bold: Boolean, color: Int) {
        view.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, size)
        view.setTextColor(color)
        view.typeface = Typeface.create(if (bold) "sans-serif-medium" else "sans-serif", Typeface.NORMAL)
        view.fontFeatureSettings = "tnum"
        view.includeFontPadding = false
    }

    private fun ticking(node: JsonObject, p: JsonObject, ground: Int, clock: Boolean): TextView {
        val base = p.num("size") ?: when (p.str("style")) { "title" -> 24f; "body" -> 15f; "caption" -> 13f; else -> if (strip) 30f else 48f }
        val size = base * scale * density * fontScale
        val view: TextView = if (clock) {
            val format = p.str("format")
            FitClock(context, size, if (format == null) "00:00" else format.replace(Regex("[A-Za-z]"), "0")).apply {
                format12Hour = format ?: "h:mm"
                format24Hour = format ?: "HH:mm"
                p.str("timeZone")?.let { timeZone = it }
            }
        } else {
            val at = p["at"]?.jsonPrimitive?.doubleOrNull?.toLong() ?: 0L
            val left = kotlin.math.abs(at - System.currentTimeMillis())
            FitTimer(context, size, if (left >= 36_000_000) "00:00:00" else if (left >= 3_600_000) "0:00:00" else "00:00").apply {
                isCountDown = p.flag("up") != true
                this.base = timerBase(at)
                if (onTap != null) start()
            }
        }
        dress(view, size, true, Palette.readable(find(p, "text"), ground, 3.0))
        view.isSingleLine = true
        view.gravity = when (p.str("align")) { "center" -> Gravity.CENTER; "end" -> Gravity.END or Gravity.CENTER_VERTICAL; else -> Gravity.START or Gravity.CENTER_VERTICAL }
        if (onTap == null) view.setTag(R.id.widget_native, "text")
        return view
    }

    private fun icon(p: JsonObject, ground: Int): View {
        val asked = p.str("name").orEmpty()
        val name = icons(context).find(asked)
        val size = px(p.num("size") ?: 24f)
        val brush = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = iconFont; textAlign = Paint.Align.CENTER; color = Palette.readable(find(p, "text"), ground, 3.0) }
        return DrawView(context, { size to size }) { w, h ->
            brush.textSize = minOf(w, h)
            drawText(name ?: "help_outline", w / 2, h / 2 - (brush.fontMetrics.ascent + brush.fontMetrics.descent) / 2, brush)
        }.apply { if (name == null) setTag(R.id.widget_problem, "Icon \"$asked\" does not exist. Use a common one such as star, bolt, event or favorite, or an emoji in Text") }
    }

    private fun image(p: JsonObject): View {
        val src = p.str("src").orEmpty()
        val bitmap = images[src]
        val radius = dp(p.num("radius") ?: 0f)
        val ratio = p.num("ratio") ?: bitmap?.let { it.width.toFloat() / it.height } ?: 1f
        return DrawView(context, { w -> (if (w > 0) w else px(48f)).let { it to (it / ratio).toInt() } }) { w, h ->
            if (bitmap != null) drawImage(bitmap, w, h, radius, p.str("fit") == "contain")
            else drawRoundRect(0f, 0f, w, h, radius, radius, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = palette.box })
        }.apply { if (bitmap == null && src.startsWith("http")) setTag(R.id.widget_problem, "Image $src did not load") }
    }

    private fun list(node: JsonObject, p: JsonObject, ground: Int): View {
        if (onTap == null) return View(context).apply { setTag(R.id.widget_native, "list") }
        val column = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        node.children().take(MAX_ROWS).forEachIndexed { i, row ->
            column.addView(view(row, ground), LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { if (i > 0) topMargin = px(p.num("gap") ?: 0f) })
        }
        return ScrollView(context).apply { isVerticalScrollBarEnabled = false; addView(column) }
    }

    // ---------- reading the result ----------
    private fun visit(view: View, x: Int = 0, y: Int = 0, look: (View, Rect) -> Unit) {
        look(view, Rect(x, y, x + view.width, y + view.height))
        if (view is ViewGroup) for (i in 0 until view.childCount) view.getChildAt(i).let { visit(it, x + it.left, y + it.top, look) }
    }

    private fun zones(root: View): List<TapZone> = buildList {
        visit(root) { view, rect ->
            val tap = view.getTag(R.id.widget_tap) as? JsonObject ?: return@visit
            val node = view.getTag(R.id.widget_node) as JsonObject
            // The root's own tap covers the whole widget; intersect keeps the rest inside the picture.
            if (rect.intersect(0, 0, root.width, root.height) && size < MAX_ZONES) add(TapZone(rect, tap, node.props().str("label") ?: describe(node)))
        }
    }

    private fun problems(root: View): List<String> = buildList {
        val slack = px(1f)
        visit(root) { view, _ ->
            (view.getTag(R.id.widget_problem) as? String)?.let(::add)
            val node = view.getTag(R.id.widget_node) as? JsonObject ?: return@visit
            val name = { "${node.type().replaceFirstChar(Char::uppercase)} \"${describe(node).take(30)}\"" }
            val parent = view.parent as? ViewGroup
            if (parent != null && parent !is ScrollView && view !is ScrollView) {
                val over = maxOf(view.right - (parent.width - parent.paddingRight), view.bottom - (parent.height - parent.paddingBottom), parent.paddingLeft - view.left, parent.paddingTop - view.top)
                if (over > slack) add("${name()} goes ${(over / density).roundToInt()} dp past its container. Show less at this size")
            }
            if (view is TextView && view.text.isNotEmpty()) {
                val text = view.layout
                // A one-word name squeezed into two lines, such as "Bitc" over "oin".
                val torn = text != null && (0 until text.lineCount - 1).any { i -> text.getLineEnd(i).let { it in 1 until view.text.length && view.text[it - 1].isLetter() && view.text[it].isLetter() } }
                when {
                    torn -> add("${name()} breaks inside a word. Give it more room, make it smaller, or show less at this size")
                    text == null || view.width < px(10f) || view.height < view.textSize * 0.9f -> add("${name()} has no room. In a Row give the Text grow: 1, or show less at this size")
                    text.height > view.height - view.paddingTop - view.paddingBottom + slack * 2 -> add("${name()} is cut off at the bottom. Show less at this size")
                    text.lineCount > 0 && text.getEllipsisCount(text.lineCount - 1) > 0 && node.props()["lines"] == null -> add("${name()} is cut with dots. Shorten it, make it smaller, or set lines")
                }
            }
            if (view.getTag(R.id.widget_tap) != null && minOf(view.width, view.height) < px(28f) / 1.01f) add("${name()} is only ${(minOf(view.width, view.height) / density).roundToInt()} dp to tap. Make it at least 40")
            if (node.type() == "list" && view.height < px(40f)) add("The List has only ${(view.height / density).roundToInt()} dp of height. Leave it out at this size and show the first item instead")
        }
    }

    private fun describe(node: JsonObject): String = node.props().str("label")
        ?: node.walk().mapNotNull { n -> n.props().let { it.str("text") ?: it.str("label") } }.filter { it.isNotBlank() }.joinToString(", ").take(400)

    // ---------- props ----------
    private fun find(p: JsonObject, fallback: String): Int = p.str("color")?.let(palette::find)?.takeIf { it != 0 } ?: palette.find(fallback)!!
    private fun dp(value: Float) = value.coerceIn(-2_000f, 4_000f) * density * scale
    private fun px(value: Float) = dp(value).roundToInt()
    private fun px(value: Int) = (value * density).roundToInt()

    private fun length(value: JsonElement?): Int? {
        val v = value as? JsonPrimitive ?: return null
        return v.floatOrNull?.let(::px) ?: if (v.content == "fill") MATCH_PARENT else null
    }

    private fun ownSize(node: JsonObject, vertical: Boolean): Int? {
        val p = node.props()
        return when (node.type()) {
            "ring" -> px(p.num("size") ?: 64f)
            "spacer" -> p.num("size")?.let(::px)
            "divider" -> if (vertical) maxOf(1, px(1f)) else MATCH_PARENT
            "image" -> if (p["width"] == null && p["height"] == null && !vertical) px(48f) else null
            else -> null
        }
    }

    private fun pad(value: JsonElement?, fallback: List<Float>): List<Float> = when (value) {
        is JsonPrimitive -> value.floatOrNull?.let { listOf(it, it) } ?: fallback
        is JsonArray -> value.mapNotNull { (it as? JsonPrimitive)?.floatOrNull }.let { if (it.size >= 2) it.take(2) else fallback }
        is JsonObject -> listOf(value.num("vertical") ?: value.num("y") ?: value.num("top") ?: 0f, value.num("horizontal") ?: value.num("x") ?: value.num("start") ?: 0f)
        else -> fallback
    }

    private fun gravity(place: String?): Int {
        val at = place.orEmpty().lowercase()
        val v = if ("top" in at) Gravity.TOP else if ("bottom" in at) Gravity.BOTTOM else if ("center" in at) Gravity.CENTER_VERTICAL else Gravity.TOP
        val h = if ("end" in at || "right" in at) Gravity.END else if ("start" in at || "left" in at || at.isEmpty()) Gravity.START else Gravity.CENTER_HORIZONTAL
        return v or h
    }

    companion object {
        const val MAX_ROWS = 100
        private const val MAX_ZONES = 80
        private val heroes = setOf("hero", "display")
        private val fixed = setOf("icon", "image", "ring", "spacer")

        @Volatile private var iconNames: IconNames? = null
        private fun icons(context: Context) = iconNames ?: IconNames(context.assets.open("icons.txt").bufferedReader().use { it.readLines() }).also { iconNames = it }

        fun cornerRadius(context: Context): Float =
            if (Build.VERSION.SDK_INT >= 31) context.resources.getDimension(android.R.dimen.system_app_widget_background_radius)
            else 20 * context.resources.displayMetrics.density

        /** Chronometers count on the clock that starts at boot. */
        fun timerBase(at: Long) = SystemClock.elapsedRealtime() + (at - System.currentTimeMillis())
    }
}

internal fun JsonObject.type() = (get("t") as? JsonPrimitive)?.contentOrNull.orEmpty()
internal fun JsonObject.props() = get("p") as? JsonObject ?: JsonObject(emptyMap())
internal fun JsonObject.str(key: String) = (get(key) as? JsonPrimitive)?.contentOrNull
internal fun JsonObject.num(key: String) = (get(key) as? JsonPrimitive)?.floatOrNull
internal fun JsonObject.flag(key: String) = (get(key) as? JsonPrimitive)?.booleanOrNull

private fun JsonObject.grows(vertical: Boolean): Boolean {
    val p = props()
    val main = p[if (vertical) "height" else "width"]
    return (p.num("grow") ?: 0f) > 0 || (main as? JsonPrimitive)?.contentOrNull == "fill" || (type() == "list" && vertical && main == null)
}

/** True when the part only makes sense at the full width (or height) of its parent. */
private fun JsonObject.fills(vertical: Boolean): Boolean {
    val type = type()
    if (type == "list" || (!vertical && type in setOf("chart", "progress", "canvas"))) return true
    val along = (type == "column") == vertical
    return (type == "column" || type == "row") && children().any { child -> (if (along) child.grows(vertical) else child.fills(vertical) || (child.props()[if (vertical) "height" else "width"] as? JsonPrimitive)?.contentOrNull == "fill") } ||
        (type == "row" && !vertical && props().str("justify") == "between")
}
