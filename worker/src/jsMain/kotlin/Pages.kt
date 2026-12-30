package backanyway.web

import backanyway.*
import kotlinx.html.*
import kotlinx.html.stream.createHTML

fun home(s: Study, css: String, week: String) = page("Back Anyway: what was one fix worth?", "/", css) {
    div("hero") {
        h1 { +"What was one fix worth?" }
        p("lead") {
            +"A sold out item gets flagged, somebody requests stock, and sales recover within days. But in ${fix(s.num("data", "items") / 1000, 0)},000 real item histories from an online grocer, "
            b { +"${pct(s.num("all", "backTomorrow"))} of newly sold out items were selling again the next day" }
            +", with only what the retailer already does about stock."
        }
        p { +"A week of sales at risk is a simple way to value a request. Here it comes out ${fix(s.num("stricter", "everySoldOutDayThatWeek"), 0)} to ${fix(s.num("value", "week"), 0)} times too high, depending on what counts as back. This tool learns how fast items come back on their own and counts only the days a request saves. Try it on a real week: you have 20 stores and $REQUESTS requests a night." }
    }
    raw(week)
}

fun evidence(s: Study, css: String) = page("Evidence · Back Anyway", "/evidence", css) {
    div("hero") {
        h1 { +"Evidence" }
        p("lead") { +"${fix(s.num("data", "detections") / 1000, 0)},000 sold out days, ${fix(s.num("data", "stores"), 0)} stores, ${fix(s.num("data", "days"), 0)} days. The curve was learned on half of the stores and the first nine weeks, and scored on the other stores in the weeks after." }
    }
    article {
        h2 { +"Most outages end fast without help. Older ones linger." }
        p { +"Share of items still sold out, by how long they had been out already." }
        div("chart") { raw(curveChart(s.curve)) }
        details { summary { +"The numbers" }
            table("data") {
                thead { tr { th { +"Sold out for" }; (1..7).forEach { th(classes = "n") { +"+$it" } } } }
                tbody { (1..10).forEach { k -> tr { th { +(if (k == 10) "10 days or more" else days(k)) }; (1..7).forEach { j -> td("n") { +pct(s.curve.stillOut(k, j)) } } } } }
            }
        }

        h2 { +"What a request is said to be worth, against what it earns" }
        val w = s.ci("value", "weekCI"); val c = s.ci("value", "curveCI")
        bars("Value given to every sold out item in the test stores, divided by what the outage went on to cost", 12.0, listOf(
            Bar("A week of sales at risk", s.num("value", "week"), "${fix(s.num("value", "week"))}×", "orange", w),
            Bar("Return curve", s.num("value", "curve"), "${fix(s.num("value", "curve"), 2)}×", "blue", c)), 1.0 to "1× is exactly right")
        p { +"An item is back once it was in stock for at least an hour of the day. Other readings are kinder to the weekly figure. It is ${fix(s.num("stricter", "backMeansOutHalfTheDayAtMost"))} times too high if back means in stock for half the day, and ${fix(s.num("stricter", "everySoldOutDayThatWeek"))} times if a request also gets credit for every new outage that week." }
        p { +"${pct(s.num("value", "nothingToEarn"))} of these requests would have earned nothing, because the item was back the next day. If a request takes two days to arrive, sales at risk from then on are ${fix(s.num("lead", "2", "week"), 0)} times too high." }

        h2 { +"Models discount too little, until they see the history" }
        p { +"Claude Haiku 5.5 and Sonnet 5.6 got ${s.agentNights} evening lists from the test stores, up to 25 rows each. They picked five requests and estimated the extra units “compared with not sending it”." }
        val arms = listOf("plain" to "Model, from the list", "warned" to "Model, told that many items come back", "curve" to "Model, with the return history")
        val top = listOf("haiku", "sonnet").maxOf { s.agentCi("plain.$it", "weekCI")[1] }
        for ((m, name) in listOf("haiku" to "Haiku 5.5", "sonnet" to "Sonnet 5.6"))
            bars("$name: units promised, divided by units earned", top, listOf(Bar("A week of sales at risk, same picks", s.agent("plain.$m", "weekOverReal"), "${fix(s.agent("plain.$m", "weekOverReal"))}×", "grey", s.agentCi("plain.$m", "weekCI"))) +
                arms.map { (arm, label) -> Bar(label, s.agent("$arm.$m", "saidOverReal"), "${fix(s.agent("$arm.$m", "saidOverReal"))}×", if (arm == "curve") "blue" else "orange", s.agentCi("$arm.$m", "saidCI")) }, 1.0 to "1× is exactly right")
        p { +"With the history the models mostly read out the curve’s own number, which is the point: the estimate should come from data, and the model should explain it. It is still above 1×. Part of the reason is that strong sellers came back faster than the curve expects, and most of these picks are strong sellers. For the best selling quarter of items its days were ${fix((s.list("value", "daysBySales").last() - 1) * 100, 0)}% too high. A curve per sales level is the next thing I would try." }

        h2 { +"Picking the right items is harder" }
        val best = "5"
        val rk = listOf("random" to "Random", "demand" to "Highest sales at risk", "days" to "Longest sold out", "daysTimesDemand" to "Days out × daily sales", "curve" to "Return curve", "model" to "Gradient boosted model")
        bars("Share of the best possible result, five requests per city and night", 1.0, rk.map { (k, n) -> Bar(n, s.num("ranking", best, k, "share"), pct(s.num("ranking", best, k, "share")), if (k == "curve") "blue" else "grey", s.ci("ranking", best, k, "ci")) })
        p { +"The curve picks better than sales at risk, but no better than multiplying days out by daily sales. Use it for what a request is worth. For the order of the list, the simple rule is enough." }

        h2 { +"What this does not show" }
        ul("plain") {
            li { +"This is one online grocer. Its “stores” are local warehouses that deliver fresh food nearby and are restocked every morning, so there are no shoppers walking past a gap. A chain with weekly deliveries will probably have a much slower curve. That is why the curve is learned from each retailer’s own history, which you can try under "; a("/your-data") { +"Your data" }; +"." }
            li { +"Nobody ran an experiment. “Without help” means without a flag from a tool like this. People at the retailer may well have chased some of this stock. The clean way to measure is to hold back a few requests at random." }
            li { +"One curve for everyone is right on average and off in places. By city, its value ran from ${fix(s.cities.filter { it.first >= 200 }.minOf { it.second })}× to ${fix(s.cities.filter { it.first >= 200 }.maxOf { it.second })}× of the real cost, among cities with 200 or more cases." }
            li { +"What an outage cost is itself an estimate: the days out times average sales before and after. On days with stock, where the answer is known, that estimate is ${fix((s.num("yardstick", "predictedOverActual") - 1) * 100, 0)}% high." }
            li { +"It covers sold out items only, not margin errors, excess stock or phantom inventory." }
        }
        p { a("https://github.com/RobOHt/back-anyway/blob/main/PROTOCOL.md") { +"The protocol" }; +" for the study was written before these numbers and says what I had already looked at. It also lists what was added later, including the test with models." }
    }
}

fun yourData(css: String) = page("Your data · Back Anyway", "/your-data", css) {
    div("hero") {
        h1 { +"Your data" }
        p("lead") { +"Drop in a sales file and see how fast your own sold out items come back, and what tonight’s requests are worth. The file is read in your browser and is not uploaded." }
    }
    div { id = "check"
        div("drop") {
            label { htmlFor = "file"; b { +"Choose a CSV file" }; span { +"with the columns store, item, date, units and either sold_out or on_hand. At least 36 days." } }
            fileInput { id = "file"; accept = ".csv,.txt,.tsv,text/csv" }
            p { button(type = ButtonType.button) { id = "sample"; +"Try the sample file" }; +" "; a("/sample.csv") { attributes["download"] = "sample.csv"; +"Download it" } }
        }
        div("arrive") { label { htmlFor = "arrives"; +"A request arrives in" }; select { id = "arrives"; (1..5).forEach { n -> option { value = "$n"; +days(n) } } } }
        div { id = "report"; attributes["aria-live"] = "polite" }
    }
    script(src = "/check.js", type = "module") {}
}

fun reportHtml(f: SalesFile, r: Report, arrives: Int): String = createHTML(prettyPrint = false).div("report") {
    for (w in f.warnings) p("warn") { +w }
    p("lead") {
        +"${pct(r.curve.backTomorrow(1))} of newly sold out items were back the next day. "
        if (r.cost > 0) +"Sales at risk ${if (arrives == 1) "over the next week" else "from day $arrives to the end of the week"} are ${fix(r.atRisk / r.cost)} times what these outages went on to cost." else +"No outage lasted long enough for a request to have helped."
    }
    p("sub") { +"${f.items.size} store items, ${f.dates.first()} to ${f.dates.last()}, ${r.outages} sold out days with a known ending." }
    if (r.tested >= 30 && r.testCost > 0) p { +"Check on your own data: a curve learned on the first half valued the ${r.tested} sold out days in the second half at ${fix(r.predicted / r.testCost, 2)} times what they went on to cost. Sales at risk valued them at ${fix(r.testAtRisk / r.testCost)} times. Both use the same daily sales, so this checks the days and not the units." }
    else p { +"There are too few outages to check the curve on a second half of the file, so treat the numbers below as rough." }
    h2 { +"Sold out on ${f.dates.last()}" }
    if (r.tonight.isEmpty() && r.unvalued.isEmpty()) p { +"Nothing was sold out on the last day of the file." }
    if (r.tonight.isNotEmpty()) {
        table("list") {
            thead { tr { th { +"Item" }; th(classes = "n") { +"Sold out" }; th(classes = "n") { +"Back tomorrow without a request" }; th(classes = "n") { +"At risk, a week" }; th(classes = "n") { +"Worth a request" } } }
            tbody { for (o in r.tonight.take(25)) tr {
                td("what") { b { +o.item }; +" store ${o.store}" }
                td("n") { attributes["data-name"] = "Sold out"; +days(o.daysOut) }
                td("n") { attributes["data-name"] = "Back tomorrow without a request"; +pct(o.backTomorrow) }
                td("n risk") { attributes["data-name"] = "At risk, a week"; +fix(HORIZON * o.demand) }
                td("n worth") { attributes["data-name"] = "Worth a request"; +fix(o.worth, 2) }
            } }
        }
        if (r.tonight.size > 25) p("sub") { +"The 25 most valuable of ${r.tonight.size}." }
    }
    if (r.unvalued.isNotEmpty()) {
        p { b { +"${r.unvalued.size} more ${if (r.unvalued.size == 1) "item is" else "items are"} sold out with no sales in the last four weeks," }; +" so there is nothing recent to value ${if (r.unvalued.size == 1) "it" else "them"} by. Look at these first, or take them off the range." }
        ul("plain") { for (o in r.unvalued.take(25)) li { b { +o.item }; +" store ${o.store}, sold out for ${days(o.daysOut)}" } }
        if (r.unvalued.size > 25) p("sub") { +"The 25 longest of ${r.unvalued.size}." }
    }
    h2 { +"Your return curve" }
    div("chart") { raw(curveChart(r.curve)) }
    if (r.curve.seen.any { it < ReturnCurve.ENOUGH }) p("sub") { +"Outage lengths with fewer than ${ReturnCurve.ENOUGH} examples borrow from their neighbours." }
}
