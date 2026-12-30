package backanyway.web

import backanyway.*
import kotlinx.html.*
import kotlinx.html.stream.createHTML

/** What the assistant proposed for one evening. */
class Proposal(val rows: List<Triple<Int, Double, String>>, val withHistory: Boolean, val problem: String? = null)

/** The picks as they appear in a link: nights split by ".", ids by "-", "x" for a night without a request. */
fun encode(picks: List<List<Int>>) = picks.joinToString(".") { if (it.isEmpty()) "x" else it.joinToString("-") }
fun decode(s: String): List<List<Int>> = if (s.isBlank()) emptyList() else s.take(600).split(".").take(7).map { n -> n.split("-").mapNotNull { it.toIntOrNull() } }

fun weekday(data: WeekData, night: Int): String {
    val d = epochDay(data.firstDate)!! + night
    return listOf("Thursday", "Friday", "Saturday", "Sunday", "Monday", "Tuesday", "Wednesday")[d % 7]
}

fun week(r: Replay, sort: Rule, proposal: Proposal? = null, checked: Set<Int> = emptySet()): String =
    createHTML(prettyPrint = false).section { id = "week"; attributes["aria-live"] = "polite"; if (r.finished) finished(r) else evening(r, sort, proposal, checked) }

private fun SECTION.evening(r: Replay, sort: Rule, proposal: Proposal?, checked: Set<Int>) {
    val open = r.ranked(r.open(), sort)
    ol("nights") { r.data.nights.indices.forEach { n -> li(if (n < r.night) "done" else if (n == r.night) "now" else "") { if (n == r.night) attributes["aria-current"] = "step"; +weekday(r.data, n).take(3) } } }
    if (r.night > 0) lastNight(r)
    form("/week", method = FormMethod.get) {
        attributes["hx-get"] = "/week"; attributes["hx-target"] = "#week"; attributes["hx-swap"] = "outerHTML show:#week:top"; attributes["hx-push-url"] = "true"
        id = "night"
        hiddenInput(name = "p") { value = encode(r.picks) }
        hiddenInput(name = "night") { value = "${r.night}" }
        div("top") {
            div {
                h2 { +"${weekday(r.data, r.night)} evening" }
                p("sub") { +"${open.size} items were sold out all day in your 20 stores. You can send $REQUESTS urgent requests. In this replay every request works and puts its item back on the shelf tomorrow." }
            }
        }
        proposal?.let { advice(r, it) }
        div("tools") {
            div("seg") {
                span { +"Sort by" }
                for ((rule, name, key) in listOf(Triple(Rule.AT_RISK, "Sales at risk", "risk"), Triple(Rule.WORTH, "Worth a request", "worth")))
                    a("/week?p=${encode(r.picks)}&sort=$key") {
                        attributes["hx-get"] = "/week?p=${encode(r.picks)}&sort=$key"; attributes["hx-target"] = "#week"; attributes["hx-swap"] = "outerHTML"; attributes["hx-include"] = "#night [name=pick]"
                        if (rule == sort) attributes["aria-current"] = "true"; +name
                    }
            }
            hiddenInput(name = "sort") { value = if (sort == Rule.WORTH) "worth" else "risk" }
            div("ask") {
                span { +"Let a model pick" }
                for ((key, name) in listOf("plain" to "from the list", "history" to "with return history"))
                    button(type = ButtonType.button) {
                        attributes["hx-post"] = "/assist?mode=$key"; attributes["hx-include"] = "#night"; attributes["hx-target"] = "#week"; attributes["hx-swap"] = "outerHTML"
                        attributes["hx-indicator"] = "#thinking"; attributes["hx-disabled-elt"] = ".ask button"; +name
                    }
                span("htmx-indicator") { id = "thinking"; attributes["role"] = "status"; +"Reading the list…" }
            }
        }
        table("list") {
            thead { tr {
                th { span("vh") { +"Send" } }; th { +"Item" }; th { +"Last 4 weeks" }
                th(classes = "n") { +"Sold out" }; th(classes = "n") { +"Back tomorrow without you" }; th(classes = "n") { +"At risk, a week" }; th(classes = "n") { +"Worth a request" }
            } }
            tbody {
                for (a in open) tr {
                    val box = "pick-${a.id}"
                    td("send") { checkBoxInput(name = "pick") { id = box; value = "${a.id}"; this.checked = a.id in checked } }
                    td("what") { label { htmlFor = box; b { +"Item ${a.item}" }; +" store ${a.store}" } }
                    td("hist") { raw(spark(a)) }
                    td("n") { attributes["data-name"] = "Sold out"; +days(a.out) }
                    td("n") { attributes["data-name"] = "Back tomorrow without you"; +pct(r.curve.backTomorrow(a.out)) }
                    td("n risk") { attributes["data-name"] = "At risk, a week"; +fix(a.weekAtRisk) }
                    td("n worth") { attributes["data-name"] = "Worth a request"; +fix(r.worth(a)) }
                }
            }
        }
        div("go") {
            output { id = "count"; attributes["data-max"] = "$REQUESTS"; +"${checked.size} of $REQUESTS chosen" }
            submitInput { value = "Send and see tomorrow" }
        }
    }
}

private fun SECTION.lastNight(r: Replay) {
    val n = r.night - 1
    val sent = r.sent(n)
    val t = r.totals
    div("result") {
        h3 { +"What ${weekday(r.data, n)}’s requests did" }
        if (sent.isEmpty()) p { +"You sent none." }
        ul {
            for (a in r.ranked(sent, Rule.HINDSIGHT)) li(if (a.stays == 0) "nil" else "won") {
                b { +"Item ${a.item}, store ${a.store}" }
                span { +(if (a.stays == 0) "Selling again. It was coming back that day anyway." else "Selling again. It would have stayed out ${days(a.stays)} more${if (a.stays == HORIZON) " or longer" else ""}.") }
                span("n") { +"+${fix(a.earned)}" }
            }
        }
        if (t.sent > 0) tally(t)
    }
}

private fun FlowContent.tally(t: Totals) = ul("tally") {
    for ((name, value, kind) in listOf(
        Triple("Sales at risk on your requests", fix(t.atRisk), "risk"), Triple("Worth, by the return curve", fix(t.worth), "worth"),
        Triple("Added in the replay", fix(t.earned), ""), Triple("Back the next day anyway", "${t.backAnyway} of ${t.sent}", ""),
    )) li { span { +name }; b(kind) { +value } }
}

private fun FlowContent.advice(r: Replay, p: Proposal) = div("advice") {
    if (p.problem != null) { p { attributes["role"] = "alert"; +p.problem }; return@div }
    h3 { +(if (p.withHistory) "The model’s picks, with the return history" else "The model’s picks, from the plain list") }
    val byId = r.open().associateBy { it.id }
    ul { for ((id, units, why) in p.rows) li { val a = byId.getValue(id); b { +"Item ${a.item}, store ${a.store}" }; span { +why }; span("n") { +"says +${fix(units)}" } } }
    p("sub") {
        +"It expects ${fix(p.rows.sumOf { it.second })} extra units. The return curve puts these five at ${fix(p.rows.sumOf { r.worth(byId.getValue(it.first)) })}. They are ticked below, and nothing is sent until you send it."
    }
}

private fun SECTION.finished(r: Replay) {
    val t = r.totals
    h2 { +"The week is over" }
    p("lead") {
        if (t.sent == 0) +"You sent no requests, so nothing was added."
        else +"In this replay every item you asked for was back the next day. ${t.backAnyway} of ${t.sent} would have been anyway."
    }
    if (t.sent > 0) tally(t)
    val rows = listOf("You" to t.earned) + listOf(Rule.AT_RISK to "Highest sales at risk", Rule.DAYS_TIMES_DEMAND to "Days out × daily sales", Rule.WORTH to "Return curve", Rule.HINDSIGHT to "Knowing the future each night")
        .map { (rule, name) -> name to Replay.by(rule, r.data, r.curve).totals.earned }
    val max = rows.maxOf { it.second }.coerceAtLeast(1.0)
    bars("Units added by up to $REQUESTS requests a night, same week", max, rows.mapIndexed { i, (n, v) -> Bar(n, v, fix(v), if (i == 0) "blue" else "grey") })
    p("sub") { +"One week in 20 stores is mostly luck. The "; a("/evidence") { +"evidence page" }; +" has the same comparison over all test stores." }
    p { a("/week", classes = "button") { attributes["hx-get"] = "/week"; attributes["hx-target"] = "#week"; attributes["hx-swap"] = "outerHTML show:#week:top"; attributes["hx-push-url"] = "true"; +"Play the week again" } }
}
