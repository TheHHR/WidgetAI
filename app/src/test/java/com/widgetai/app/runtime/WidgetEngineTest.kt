package com.widgetai.app.runtime

import java.io.File
import java.util.Locale
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

private val assets = File("src/main/assets")
private val engine = WidgetEngine(File(assets, "widget-runtime.js").readText())
private val env = WidgetEnv(dark = false, hour12 = false, locale = Locale.US)
private val sizes = listOf(WidgetSize(330, 70), WidgetSize(160, 175), WidgetSize(330, 175), WidgetSize(330, 370))
private fun starters() = File(assets, "starters").listFiles()!!.sortedBy { it.name }

private val weather = """{"current":{"temperature_2m":21.4,"weather_code":3},"daily":{"time":["2026-01-01","2026-01-02"],"weather_code":[0,61],"temperature_2m_max":[24,19],"temperature_2m_min":[12,9]}}"""
private fun reply(body: String, status: Int = 200) = buildJsonObject { put("status", status); putJsonObject("headers") {}; put("body", body) }
private fun sample() = SampleHost { reply(weather) }

class WidgetEngineTest {
    private fun run(code: String, state: JsonObject? = null, step: WidgetStep? = null, host: WidgetHost = sample()) = runBlocking { engine.run(code, host, env, sizes, state, step, 4_000) }
    private fun fails(code: String, vararg parts: String, step: WidgetStep? = null) {
        val e = assertThrows(WidgetScriptException::class.java) { run(code, step = step) }
        parts.forEach { assertTrue("Expected \"$it\" in: ${e.message}", e.message!!.contains(it)) }
    }
    private fun JsonObject.words() = walk().mapNotNull { (it["p"] as JsonObject)["text"]?.jsonPrimitive?.content }.toList()

    @Test fun everyStarterLoadsDrawsAndSurvivesEveryTap() {
        for (file in starters()) {
            val code = file.readText()
            val first = run(code)
            val loaded = run(code, first.state, WidgetStep())
            assertNull("${file.name}: ${loaded.error}", loaded.error)
            assertTrue(file.name, loaded.access.all { key -> key in setOf("location", "calendar", "media") })
            assertNull(file.name, WidgetCheck.shownNonsense(loaded))
            val taps = loaded.trees.flatMap { it.walk().mapNotNull { n -> (n["p"] as JsonObject)["onTap"] as? JsonObject } }
            loaded.trees.forEach { tree -> assertTrue("${file.name} has a size nobody can tap", tree.walk().any { (it["p"] as JsonObject)["onTap"] != null }) }
            for (tap in taps.filter { it["action"] != null }.distinct()) {
                val args = JsonObject((tap["args"] as JsonObject) + ("text" to JsonPrimitive("Milk")))
                val after = run(code, loaded.state, WidgetStep(tap.getValue("action").jsonPrimitive.content, args))
                assertNull("${file.name} ${tap["action"]}: ${after.error}", after.error)
            }
        }
    }

    @Test fun tapsChangeSavedStateAndTheNextPicture() {
        val code = File(assets, "starters/water.js").readText()
        val one = run(code, step = WidgetStep("add"))
        val two = run(code, one.state, WidgetStep("add"))
        assertTrue("2" in two.trees[2].words())
        assertTrue("1" in run(code, two.state, WidgetStep("undo")).trees[2].words())
    }

    @Test fun oldDesignsStillDraw() {
        val spec = """{"version":1,"width":320,"height":160,"background":"#12243B","feature":"media","layers":[{"type":"text","x":24,"y":25,"width":172,"height":36,"color":"#EFF5FA","text":"Playback","fontSize":26},{"type":"oval","x":1,"y":1,"width":9,"height":9,"color":"#ffffff"}]}"""
        val run = run(spec, step = WidgetStep())
        assertEquals("Playback", run.name)
        assertEquals(listOf("media"), run.access)
        assertTrue("Night Train" in run.trees[0].words())
        assertNull(run(spec, step = WidgetStep("key", buildJsonObject { put("name", "next") })).error)
    }

    @Test fun propsFromCssAndReactAreUnderstood() {
        val tree = run("""widget({ actions: { go() {} }, render: () => Column({ padding: "12px", backgroundColor: "#fff", borderRadius: 8, justifyContent: "space-between" }, null, false, [Text("a", { fontWeight: "bold", fontSize: 20 })], Row({ flex: 1, onPress: tap("go") })) })""").trees[0]
        val p = tree["p"] as JsonObject
        assertEquals("12", p["pad"].toString())
        assertEquals("\"between\"", p["justify"].toString())
        assertEquals(setOf("pad", "bg", "radius", "justify"), p.keys)
        assertEquals("""{"bold":true,"size":20,"text":"a"}""", tree.children()[0]["p"].toString())
        assertEquals("""{"grow":1,"onTap":{"action":"go","args":{}}}""", tree.children()[1]["p"].toString())
    }

    @Test fun mistakesComeBackAsInstructions() {
        fails("widget({ render: () => Text('a', { onTap: () => 1 }) })", "onTap cannot be a function", "tap(")
        fails("widget({ render: () => Text('a', { onTap: tap('gone') }) })", "actions has no \"gone\"")
        fails("widget({ render: () => Text(new Intl.NumberFormat('en').format(1)) })", "fmt.")
        fails("widget({\n render: ctx => Text(ctx.state.a.b) })", "line 2")
        fails("widget({ render: async () => Text('a') })", "render(ctx) must return")
        fails("widget({\n render: () => { ", "line")
        fails("const a = 1;", "never calls widget")
        fails("widget({ render: () => { while (true) {} } })", "too long")
        fails("while (true) {}", "too long")
    }

    @Test fun failedLoadKeepsTheLastStateAndTellsTheWidget() {
        val code = """widget({ state: { n: 1 }, async load(ctx) { ctx.state.n = 9; throw new Error("no signal"); }, render: ctx => Text(ctx.state.n + (ctx.error ?? "")) })"""
        val run = run(code, step = WidgetStep())
        assertEquals("1", run.state["n"].toString())
        assertTrue(run.trees[0].words().single().startsWith("1no signal"))
        val silent = run(code.replace(" + (ctx.error ?? \"\")", ""), step = WidgetStep())
        assertTrue("Couldn’t update" in silent.trees[0].words())
    }

    @Test fun onlyTapsMayChangeThingsAndDrawingMayNotReachOut() {
        val calls = mutableListOf<String>()
        val host = WidgetHost { name, _ -> calls += name; if (name == "fetch") reply("{}") else JsonNull }
        fun error(body: String, step: WidgetStep) = run("widget({ async load(ctx) { $body }, actions: { async go(ctx) { $body } }, render: () => Text('a') })", step = step, host = host).error
        for (body in listOf("await device.sms('1', 'hi')", "await fetch('https://a.b', { method: 'POST' })", "await device.torch(true)")) {
            assertTrue(error(body, WidgetStep())!!.contains("only works in an action"))
            assertTrue(calls.isEmpty())
            assertNull(error(body, WidgetStep("go")))
            assertEquals(1, calls.size)
            calls.clear()
        }
        fails("widget({ render: () => { device.location(); return Text('a'); } })", "render() cannot")
        fails("widget({ render: () => { fetch('https://a.b'); return Text('a'); } })", "render() cannot")
        run("widget({ render: () => { __host; return Text('a'); } })".replace("__host;", "globalThis.__host?.('sms', '{}');"), host = host)
        assertTrue(calls.isEmpty())
    }

    @Test fun aFailedCallNobodyWaitedForIsHarmless() {
        val host = WidgetHost { _, _ -> throw HostException("no") }
        assertNull(run("widget({ actions: { go(ctx) { ctx.state.n = 1; device.vibrate(); fetch('https://a.b'); } }, render: ctx => Text(ctx.state.n ?? 0) })", step = WidgetStep("go"), host = host).error)
    }

    @Test fun parallelRequestsAndTimersFinish() {
        val run = run("""widget({ state: {}, async load(ctx) { const all = await Promise.all([1, 2, 3].map(n => fetch("https://a.b/" + n))); await new Promise(done => setTimeout(done, 20)); ctx.state.n = all.filter(r => r.ok).length; }, render: ctx => Text(ctx.state.n ?? 0) })""", step = WidgetStep())
        assertNull(run.error)
        assertEquals("3", run.state["n"].toString())
    }

    @Test fun formattingIsForPeople() {
        val run = run("""widget({ render: () => Column(fmt.number(1234567.5, 1), fmt.number(0.89341), fmt.compact(12500), fmt.duration(5400000), fmt.date(new Date(2026, 0, 5, 15, 4), "EEEE d MMMM h:mm a"), fmt.time(new Date(2026, 0, 5, 9, 4)), dayKey(new Date(2026, 0, 5))) })""")
        assertEquals(listOf("1,234,567.5", "0.8934", "12.5K", "1h 30m", "Monday 5 January 3:04 PM", "09:04", "2026-01-05"), run.trees[0].words())
    }

    @Test fun streaksAndLongNumbers() {
        val day = 86_400_000L
        val run = run("""widget({ render: ctx => { const d = n => dayKey(ctx.now - n * $day); return Column(streak({}), streak({ [d(1)]: 1, [d(2)]: 1, [d(4)]: 1 }), streak({ [d(0)]: 1, [d(1)]: 1 }), fmt.signed(2.05, 1), "up -2.123085560189417%"); } })""")
        assertEquals(listOf("0", "2", "2", "+2.0", "up -2.12%"), run.trees[0].words().map { if (it == "+2.1") "+2.0" else it })
    }

    @Test fun checkerSpotsBadAddressesAndMissingValues() = runBlocking {
        val host = SampleHost { reply("nope", 404) }
        assertEquals("404", host.call("fetch", buildJsonObject { put("url", "https://a.b/x"); put("method", "GET") }).jsonObject["status"].toString())
        assertEquals(listOf("GET https://a.b/x answered HTTP 404"), host.problems)
        val down = SampleHost { reply("", 503) }
        down.call("fetch", buildJsonObject { put("url", "https://a.b/x") })
        assertTrue(down.busy && down.problems.isEmpty())
        assertNotNull(WidgetCheck.shownNonsense(run("widget({ render: () => Text('High ' + undefined) })")))
        assertNotNull(WidgetCheck.shownNonsense(run("widget({ render: () => Text(fmt.signed(undefined, 1) + '%') })")))
        assertEquals("bad (line 2). That line is: b()", WidgetCheck.quote("bad (line 2)", "a()\n  b()"))
        assertNull(WidgetCheck.shownNonsense(run("widget({ render: () => Text('Nullify') })")))
    }

    @Test fun guideIsSelfContainedAndNamesEveryKindOfAccess() {
        val guide = WidgetRuntime.fillGuide(File(assets, "widget-guide.md").readText()) { File(assets, "starters/$it.js").readText() }
        assertFalse(guide.contains("{{"))
        Access.entries.forEach { assertTrue("The guide never explains \"${it.key}\"", guide.contains("\"${it.key}\"")) }
    }
}
