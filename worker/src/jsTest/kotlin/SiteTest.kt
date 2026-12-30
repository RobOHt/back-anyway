package backanyway.web

import backanyway.*
import kotlin.test.*

class SiteTest {
    private fun read(p: String): String = js("process.getBuiltinModule('fs')").readFileSync(js("process").env.ROOT + "/" + p, "utf8") as String
    private val week = read("data/week.json")
    private val site = Site(week, read("study/results.json"), read("study/agents.json"), "")
    private val data = kotlinx.serialization.json.Json.decodeFromString(WeekData.serializer(), week)
    private val first = data.nights[0].map { it.id }

    @Test fun linksRoundTrip() {
        val picks = listOf(listOf(3, 1), emptyList(), listOf(7))
        assertEquals(picks, decode(encode(picks))); assertEquals(emptyList(), decode(""))
    }

    @Test fun sendingTheSameEveningTwiceSendsItOnce() {
        val once = site.after("", 0, arrayOf("${first[0]}"), null)
        assertEquals("/week?p=${first[0]}", once)
        assertEquals(once, site.after("${first[0]}", 0, arrayOf("${first[1]}"), null))
    }

    @Test fun madeUpLinksDoNotBreakAnything() {
        for (p in listOf("....", "abc", "-1", "99999999999", "x.x.x.x.x.x.x.x.x", "<script>", first.joinToString("-")))
            assertTrue(site.get("/week", p, null, emptyArray(), "nonsense", true)!!.startsWith("<section"), p)
        assertEquals(REQUESTS, site.after("", 0, first.map { "$it" }.toTypedArray(), null).count { it == '-' } + 1)
    }

    @Test fun theModelCanOnlyTickWhatIsOnTheList() {
        val good = """Sure: {"requests":[{"row":1,"extra_units":2,"why":"<b>x</b>"},{"row":1,"extra_units":2,"why":"again"}]}"""
        val html = site.proposal("", good, true, null)
        assertContains(html, "&lt;b&gt;x"); assertEquals(1, Regex("checked=").findAll(html).count())
        for (bad in listOf("", "no", """{"requests":[{"row":999,"extra_units":2}]}""", """{"requests":[{"row":0,"extra_units":2}]}""", """{"requests":[]}"""))
            assertContains(site.proposal("", bad, true, null), "could not be read")
    }

    @Test fun theModelNeverSeesTheFuture() {
        val p = site.prompt("", false)!!
        assertEquals(data.nights[0].size + 2, p.lines().size)
        assertTrue(p.lines().drop(2).all { it.split(",").size == 5 }); assertTrue(site.prompt("", true)!!.lines().drop(2).dropLast(1).all { it.split(",").size == 7 })
    }

    @Test fun hindsightIsNeverBeatenOnTheFirstNight() {
        val c = Study(read("study/results.json"), read("study/agents.json")).curve
        val best = Replay.by(Rule.HINDSIGHT, data, c, 1).totals.earned
        for (r in Rule.entries) { val v = Replay.by(r, data, c); println("week ${r.name} ${fix(v.totals.earned, 2)}"); assertTrue(Replay.by(r, data, c, 1).totals.earned <= best + 1e-9) }
    }

    @Test fun numbersAreRoundedNotCut() {
        assertEquals("2.0", fix(1.96)); assertEquals("-0.5", fix(-0.5)); assertEquals("10", fix(9.94, 0)); assertEquals("0.05", fix(0.05, 2)); assertEquals("0.0", fix(-0.01))
    }
}
