package com.widgetai.app.runtime

import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.text.format.DateFormat
import com.widgetai.app.renderer.Palette
import kotlinx.serialization.json.JsonElement

/** The engine with its Android surroundings: bundled script, locale, clock format and wallpaper colors. */
object WidgetRuntime {
    @Volatile private var engine: WidgetEngine? = null

    fun engine(context: Context): WidgetEngine = engine ?: WidgetEngine(asset(context, "widget-runtime.js")).also { engine = it }

    fun asset(context: Context, path: String): String = context.assets.open(path).use { it.readBytes().decodeToString() }

    fun starter(context: Context, name: String): String = asset(context, "starters/$name.js")

    /** The design guide with its examples filled in. This is the whole system prompt. */
    fun guide(context: Context): String = fillGuide(asset(context, "widget-guide.md")) { starter(context, it) }

    internal fun fillGuide(guide: String, starter: (String) -> String) = Regex("\\{\\{(\\w+)\\}\\}").replace(guide) { "```\n${starter(it.groupValues[1]).trim()}\n```" }

    fun env(context: Context) = WidgetEnv(isDark(context), !DateFormat.is24HourFormat(context), context.resources.configuration.locales[0])

    fun palette(context: Context, theme: JsonElement): Palette {
        val dark = isDark(context)
        return Palette.of(theme, dark) {
            if (Build.VERSION.SDK_INT < 31) Palette.named("paper", dark)!!
            else if (dark) Palette(context.getColor(android.R.color.system_neutral1_900), context.getColor(android.R.color.system_neutral1_50), context.getColor(android.R.color.system_accent1_200))
            else Palette(context.getColor(android.R.color.system_neutral1_50), context.getColor(android.R.color.system_neutral1_900), context.getColor(android.R.color.system_accent1_600))
        }
    }

    private fun isDark(context: Context) = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
}
