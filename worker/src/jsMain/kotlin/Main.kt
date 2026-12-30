@file:OptIn(ExperimentalJsExport::class)
package backanyway.web

import backanyway.*
import kotlinx.html.*
import kotlinx.serialization.json.*

/** The whole server: a request goes in, HTML comes out. The state of a week lives in its link. */
@JsExport
class Site(week: String, results: String, agents: String, private val css: String) {
    private val data = Json.decodeFromString(WeekData.serializer(), week)
    private val study = Study(results, agents)

    private fun replay(p: String) = Replay(data, study.curve, decode(p))
    private fun rule(sort: String?) = if (sort == "worth") Rule.WORTH else Rule.AT_RISK

    /** Returns null for a page that does not exist. [picks] are the boxes ticked for [night]. */
    fun get(path: String, p: String, night: Int?, picks: Array<String>, sort: String?, fragment: Boolean): String? = when (path) {
        "/", "/week" -> {
            var r = replay(p)
            val ids = picks.mapNotNull { it.toIntOrNull() }
            // Sending the same evening twice, by going back or reloading, must not send it for the next evening too.
            val sent = night != null && night == r.night && !r.finished
            if (sent) r = Replay(data, study.curve, r.picks + listOf(ids))
            val html = week(r, rule(sort), checked = if (night == null) ids.take(REQUESTS).toSet() else emptySet())
            if (fragment) html else home(study, css, html)
        }
        "/evidence" -> evidence(study, css)
        "/your-data" -> yourData(css)
        else -> null
    }

    /** The link that shows the evening after [picks] were sent. */
    fun after(p: String, night: Int, picks: Array<String>, sort: String?): String {
        var r = replay(p)
        if (night == r.night && !r.finished) r = Replay(data, study.curve, r.picks + listOf(picks.mapNotNull { it.toIntOrNull() }))
        return "/week?p=${encode(r.picks)}" + if (sort == "worth") "&sort=worth" else ""
    }

    fun notFound() = page("Not found · Back Anyway", "", css) {
        div("hero") { h1 { +"There is no page here" }; p { a("/") { +"Go to the week" } } }
    }

    /** The same prompt as study/agents.py. Null when there is nothing to choose. */
    fun prompt(p: String, history: Boolean): String? {
        val r = replay(p)
        if (r.finished) return null
        val rows = shown(r).mapIndexed { i, a ->
            "${i + 1},${a.out},${fix(a.demand, 2)},${fix(a.weekAtRisk)},${pct(a.elsewhere)}" + if (history) ",${pct(r.curve.backTomorrow(a.out))},${fix(r.worth(a), 2)}" else ""
        }
        return "Sold out tonight:\nrow,days_sold_out,average_daily_units,sales_at_risk_per_week,share_of_other_stores_with_stock" +
            (if (history) ",chance_back_tomorrow_without_request,expected_extra_units_from_request" else "") + "\n" + rows.joinToString("\n") +
            if (history) "\nThe last two columns come from this chain's own history of how long items like these stayed sold out." else ""
    }

    private fun shown(r: Replay) = r.open().sortedBy { it.id }

    /** Turns the model's answer into ticked boxes. Anything that is not on the list is refused, not repaired. */
    fun proposal(p: String, answer: String, history: Boolean, sort: String?): String {
        val r = replay(p)
        val list = shown(r)
        val rows = runCatching {
            val from = answer.indexOf('{'); val to = answer.lastIndexOf('}')
            Json.parseToJsonElement(answer.substring(from, to + 1)).jsonObject.getValue("requests").jsonArray.map {
                val o = it.jsonObject
                val units = o.getValue("extra_units").jsonPrimitive.double
                require(units.isFinite())
                Triple(list[o.getValue("row").jsonPrimitive.int - 1].id, units, o["why"]?.jsonPrimitive?.content?.take(300) ?: "")
            }.distinctBy { it.first }.take(REQUESTS)
        }.getOrDefault(emptyList())
        if (rows.isEmpty()) return problem(p, "The model’s answer could not be read, so nothing was ticked. Try again, or pick by hand.", sort)
        return week(r, rule(sort), Proposal(rows, history), rows.map { it.first }.toSet())
    }

    fun problem(p: String, message: String, sort: String?): String = replay(p).let { week(it, rule(sort), Proposal(emptyList(), false, message)) }
}

/** Runs in the browser on /your-data. */
@JsExport
fun checkFile(text: String, arrives: Int): String = try {
    val f = readSales(text)
    try { reportHtml(f, report(f, arrives), arrives) }
    catch (e: NotEnoughHistory) { oops((listOf("No sold out day in this file has a known ending, so there is nothing to learn from.") + f.warnings).joinToString(" ")) }
} catch (e: BadFile) { oops(e.message!!) }

private fun oops(m: String) = "<p class=\"warn\" role=\"alert\">" + m.replace("&", "&amp;").replace("<", "&lt;") + "</p>"
