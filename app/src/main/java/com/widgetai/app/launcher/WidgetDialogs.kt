package com.widgetai.app.launcher

import android.app.Activity
import android.app.AlertDialog
import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.net.Uri
import android.os.Bundle
import android.text.InputType
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import com.widgetai.app.STARTERS
import com.widgetai.app.WidgetApplication
import com.widgetai.app.renderer.str
import com.widgetai.app.runtime.WidgetRuntime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*

/** Home-screen widgets cannot hold a text field, so typing happens in this small dialog over the launcher. */
class InputActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, 0)
        val tap = Json.parseToJsonElement(intent.getStringExtra(EXTRA_TAP) ?: return finish()).jsonObject
        showInput(tap, onClosed = ::finish) { text ->
            sendBroadcast(Intent(this, CanvasWidgetProvider::class.java).setAction(ACTION_TAP).setData(Uri.parse("widgetai://tap/$id")).putExtra(EXTRA_TAP, withText(tap, text).toString()))
        }
    }

    companion object {
        internal fun intent(context: Context, id: Int, tap: JsonObject): Intent =
            Intent(context, InputActivity::class.java).putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id).putExtra(EXTRA_TAP, tap.toString())

        /** The same tap, now carrying what was typed as args.text. */
        internal fun withText(tap: JsonObject, text: String) =
            JsonObject(tap - "input" + ("args" to JsonObject((tap["args"] as? JsonObject).orEmpty() + ("text" to JsonPrimitive(text)))))
    }
}

private fun Activity.dialogTheme() = if (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES) android.R.style.Theme_DeviceDefault_Dialog_Alert
    else android.R.style.Theme_DeviceDefault_Light_Dialog_Alert

internal fun Activity.showInput(tap: JsonObject, onClosed: () -> Unit = {}, onText: (String) -> Unit) {
    val builder = AlertDialog.Builder(this, dialogTheme())
    val field = EditText(builder.context).apply {
        hint = tap.str("input")
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or InputType.TYPE_TEXT_FLAG_AUTO_CORRECT
        imeOptions = EditorInfo.IME_ACTION_DONE
        maxLines = 4
    }
    val side = (20 * resources.displayMetrics.density).toInt()
    val dialog = builder.setTitle(tap.str("input"))
        .setView(FrameLayout(this).apply { setPadding(side, side / 2, side, 0); addView(field) })
        .setPositiveButton("Done") { _, _ -> field.text.toString().trim().take(2_000).takeIf { it.isNotEmpty() }?.let(onText) }
        .setNegativeButton("Cancel", null).setOnDismissListener { onClosed() }.create()
    dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE)
    field.setOnEditorActionListener { _, _, _ -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick() }
    dialog.show()
    field.requestFocus()
}

/** Chooses which saved widget a placed one shows. Opens when it is added from the launcher's widget list, and from its edit button. */
class PickActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        setResult(RESULT_CANCELED, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id))
        if (id !in WidgetUpdater.ids(this)) return finish()
        WidgetUpdater.scope.launch {
            val saved = (application as WidgetApplication).widgets.widgets.first().map { it.title to it.code }
            val choices = saved + STARTERS.map { (name, title) -> title to WidgetRuntime.starter(this@PickActivity, name) }
            withContext(Dispatchers.Main) {
                if (isFinishing || isDestroyed) return@withContext
                AlertDialog.Builder(this@PickActivity, dialogTheme()).setTitle("Which widget?")
                    .setItems(choices.map { it.first }.toTypedArray()) { _, which ->
                        WidgetStore(this@PickActivity).setCode(id, choices[which].second)
                        setResult(RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id))
                        sendBroadcast(Intent(this@PickActivity, CanvasWidgetProvider::class.java).setAction(ACTION_REFRESH).setData(Uri.parse("widgetai://refresh/$id")))
                    }.setOnDismissListener { finish() }.show()
            }
        }
    }
}
