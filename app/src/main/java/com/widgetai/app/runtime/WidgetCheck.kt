package com.widgetai.app.runtime

import android.content.Context
import com.widgetai.app.renderer.WidgetImages
import com.widgetai.app.renderer.WidgetViews
import com.widgetai.app.renderer.props
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*

/** [blocking] problems mean the widget does not work. The others mean it works but looks wrong somewhere. */
class CheckReport(val blocking: List<String>, val visual: List<String>) {
    val clean get() = blocking.isEmpty() && visual.isEmpty()
    fun text() = (blocking + visual).distinct().take(12).joinToString("\n") { "- $it" }
}

/**
 * Tries a new widget the way a person would, before anyone sees it: day one, after loading, and after each kind of tap, at every size.
 * Device data is made up and nothing is changed; only GET requests are real.
 */
object WidgetCheck {
    val sizes = linkedMapOf("strip" to WidgetSize(330, 70), "small" to WidgetSize(160, 175), "wide" to WidgetSize(330, 175), "large" to WidgetSize(330, 370))

    suspend fun run(context: Context, code: String): CheckReport {
        val engine = WidgetRuntime.engine(context)
        val env = WidgetRuntime.env(context)
        val host = SampleHost(WidgetHttp::fetch)
        val blocking = mutableListOf<String>()
        val visual = mutableListOf<Finding>()
        try {
            val first = engine.run(code, host, env, sizes.values.toList())
            for (key in first.access) if (Access.of(key) == null) blocking += "access has \"$key\", which does not exist. Use only: ${Access.entries.joinToString { it.key }}"
            look(context, first, "before anything has loaded", visual)
            val loaded = if (!first.hasLoad) first else engine.run(code, host, env, sizes.values.toList(), first.state, WidgetStep()).also { run ->
                if (!host.busy) run.error?.let { blocking += "load() failed: $it" + host.lastReply?.let { reply -> ". The last reply was: $reply" }.orEmpty() }
                look(context, run, "after load()", visual)
            }
            blocking += host.problems.distinct()
            listOf(first, loaded).firstNotNullOfOrNull(::shownNonsense)?.let { blocking += it }
            // One tap of each kind is enough to find a broken action.
            val taps = loaded.trees.asSequence().flatMap { it.walk() }.mapNotNull { it.props()["onTap"] as? JsonObject }.filter { it["action"] != null }.distinctBy { it["action"] }.take(12).toList()
            var changed = taps.isEmpty()
            for (tap in taps) {
                val name = tap.getValue("action").jsonPrimitive.content
                val args = JsonObject((tap["args"] as? JsonObject).orEmpty() + if (tap["input"] != null) mapOf("text" to JsonPrimitive("Oat milk")) else emptyMap())
                val run = engine.run(code, host, env, sizes.values.toList(), loaded.state, WidgetStep(name, args))
                if (!host.busy) run.error?.let { blocking += "The action \"$name\" failed: $it" }
                shownNonsense(run)?.let { blocking += "$it. This happens after the action \"$name\"" }
                look(context, run, "after the action \"$name\"", visual)
                changed = changed || run.state != loaded.state || host.effects > 0
            }
            if (!changed) blocking += "No tap changes anything. Actions have to change ctx.state or use the device"
            if (loaded.trees.any { tree -> tree.walk().none { it.props()["onTap"] != null } }) visual += Finding("at least one", "", "Nothing can be tapped. Give every size an onTap")
        } catch (e: WidgetScriptException) {
            blocking += e.message.orEmpty()
        }
        return CheckReport(blocking.distinct().map { quote(it, code) }, group(visual))
    }

    /** "not a function (line 13)" alone does not help a small model. Show it the line. */
    internal fun quote(problem: String, code: String): String {
        val line = Regex("\\(line (\\d+)\\)").find(problem)?.groupValues?.get(1)?.toInt() ?: return problem
        return code.lines().getOrNull(line - 1)?.trim()?.take(200)?.let { "$problem. That line is: $it" } ?: problem
    }

    private class Finding(val size: String, val moment: String, val problem: String)

    /** Says each problem once, with the sizes it affects. A long list of repeats confuses small models. */
    private fun group(found: List<Finding>) = found.groupBy { it.problem.replace(Regex("-?[\\d.,]+"), "#") }.values.map { same ->
        val first = same.first()
        "Size ${same.map { it.size }.distinct().joinToString(", ")}${if (first.moment.isEmpty()) "" else " (${first.moment})"}: ${first.problem}"
    }

    private suspend fun look(context: Context, run: WidgetRun, moment: String, into: MutableList<Finding>) {
        val images = WidgetImages.load(context, run.trees)
        withContext(Dispatchers.Main) {
            val views = WidgetViews(context, WidgetRuntime.palette(context, run.theme), images) { }
            sizes.entries.zip(run.trees).forEach { (size, tree) ->
                views.layout(tree, size.value).problems.take(3).forEach { into += Finding(size.key, moment, it) }
            }
        }
    }

    internal fun shownNonsense(run: WidgetRun): String? = run.trees.asSequence().flatMap { it.walk() }.mapNotNull { it.props()["text"]?.jsonPrimitive?.contentOrNull }
        .firstOrNull { text -> Regex("\\b(undefined|NaN|null)\\b|\\[object Object]|–%|\\$–").containsMatchIn(text) }?.let { "The widget shows the text \"${it.take(60)}\". Handle missing values" }
}
