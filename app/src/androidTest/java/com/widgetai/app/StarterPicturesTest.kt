package com.widgetai.app

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import androidx.test.platform.app.InstrumentationRegistry
import com.widgetai.app.renderer.WidgetImages
import com.widgetai.app.renderer.WidgetViews
import com.widgetai.app.runtime.*
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.*
import org.junit.Test

/** Needs a device: layout and text measuring are Android's own. Also writes a picture of each starter to the app's files. */
class StarterPicturesTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test fun startersPassTheirOwnCheckAtEverySize() {
        val found = STARTERS.associate { (file, _) -> file to runBlocking { WidgetCheck.run(context, WidgetRuntime.starter(context, file)) }.text() }
        STARTERS.forEach { (file, _) -> picture(file, WidgetRuntime.starter(context, file)) }
        assertEquals("", found.filterValues { it.isNotEmpty() }.entries.joinToString("\n") { "${it.key}:\n${it.value}" })
    }

    @Test fun checkerSeesWhatAPersonWouldSee() = runBlocking {
        fun widget(body: String) = "widget({ state: { n: 0 }, actions: { go(ctx) { ctx.state.n++; } }, render: ctx => $body })"
        suspend fun check(body: String) = WidgetCheck.run(context, widget(body)).text()
        assertEquals("", check("Row({ onTap: tap('go') }, Text('Fine'))"))
        val rows = "Column({ onTap: tap('go') }, " + (1..30).joinToString { "Text('Line $it')" } + ")"
        assertTrue(check(rows).contains("less at this size"))
        assertTrue(check("Text('Hi', { onTap: tap('go') }, )").isEmpty())
        assertTrue(check("Icon('zzgrblx', { onTap: tap('go'), size: 40 })").contains("does not exist"))
        assertTrue(check("Text('Nothing to do')").contains("Nothing can be tapped"))
        assertTrue(check("Row(Text('a'), Icon('add', { size: 12, onTap: tap('go') }))").contains("dp to tap"))
    }

    private fun picture(name: String, code: String) = runBlocking {
        val engine = WidgetRuntime.engine(context)
        val sizes = WidgetCheck.sizes.values.toList()
        val host = SampleHost(WidgetHttp::fetch)
        val run = engine.run(code, host, WidgetRuntime.env(context), sizes, step = WidgetStep())
        val images = WidgetImages.load(context, run.trees)
        withContext(Dispatchers.Main) {
            // The live builder draws lists and clocks into the picture, which the home screen adds as separate views.
            val views = WidgetViews(context, WidgetRuntime.palette(context, run.theme), images) { }
            val d = context.resources.displayMetrics.density
            val sheet = Bitmap.createBitmap((700 * d).toInt(), (480 * d).toInt(), Bitmap.Config.ARGB_8888)
            val canvas = Canvas(sheet).apply { drawColor(Color.GRAY) }
            listOf(10f to 10f, 10f to 90f, 10f to 275f, 350f to 10f).forEachIndexed { i, (x, y) ->
                canvas.save(); canvas.translate(x * d, y * d); views.layout(run.trees[i], sizes[i]).view.draw(canvas); canvas.restore()
            }
            File(context.getExternalFilesDir(null), "$name.png").outputStream().use { sheet.compress(Bitmap.CompressFormat.PNG, 90, it) }
        }
    }
}
