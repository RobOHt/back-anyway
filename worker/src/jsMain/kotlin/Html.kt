package backanyway.web

import backanyway.*
import kotlinx.html.*
import kotlinx.html.stream.createHTML
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.roundToLong

fun fix(v: Double, digits: Int = 1): String {
    val p = 10.0.pow(digits)
    val n = abs((v * p).roundToLong())
    val s = if (digits == 0) "$n" else "${n / p.toLong()}.${(n % p.toLong()).toString().padStart(digits, '0')}"
    return if (v < 0 && n != 0L) "-$s" else s
}
fun pct(v: Double) = "${(v * 100).roundToInt()}%"
fun days(n: Int) = if (n == 1) "1 day" else "$n days"

fun HTMLTag.raw(s: String) = unsafe { +s }

fun page(title: String, path: String, css: String, content: MAIN.() -> Unit): String = "<!doctype html>" + createHTML(prettyPrint = false).html {
    lang = "en"
    head {
        meta(charset = "utf-8")
        meta("viewport", "width=device-width, initial-scale=1")
        title(title)
        meta("description", "What was one fix worth? Most sold out items come back on their own. A small tool that counts only the sales a request really adds, tested on 50,000 real item histories from an online grocer.")
        meta { attributes["property"] = "og:title"; this.content = title }
        link("/icon.svg", "icon")
        style { raw(css) }
        script(src = "/htmx.min.js") { defer = true }
        script(src = "/site.js") { defer = true }
    }
    body {
        a("#main", classes = "skip") { +"Skip to content" }
        header {
            a("/", classes = "brand") { raw(LOGO); +"Back Anyway" }
            nav {
                for ((href, name) in listOf("/" to "The week", "/evidence" to "Evidence", "/your-data" to "Your data"))
                    a(href) { if (href == path) attributes["aria-current"] = "page"; +name }
            }
        }
        main { id = "main"; content() }
        footer {
            p {
                +"Built by "; a("https://github.com/RobOHt") { +"Robin Zhong" }; +" as a work sample. Not connected to any retailer or vendor. "
                a("https://github.com/RobOHt/back-anyway") { +"Code, protocol and tests" }; +"."
            }
            p {
                +"Sales and stock records: "; a("https://huggingface.co/datasets/Dingdong-Inc/FreshRetailNet-50K") { +"FreshRetailNet-50K" }
                +" by Dingdong, "; a("https://creativecommons.org/licenses/by/4.0/") { +"CC BY 4.0" }; +", cut down and summarised here. The publisher scaled the sales, so a unit is not one pack."
            }
        }
    }
}

const val LOGO = """<svg viewBox="0 0 24 24" width="22" height="22" aria-hidden="true"><path d="M3 5v14h18" fill="none" stroke="currentColor" stroke-width="2"/><path d="M6 8h4v7h4V8h6" fill="none" stroke="var(--blue)" stroke-width="2.6"/></svg>"""

/** Four weeks of sales as small bars. Sold out days are marked on the base line, so a zero and a gap look different. */
fun spark(a: Alert): String {
    val w = 5; val h = 26.0; val top = maxOf(a.past.max(), 0.1)
    val soldOutDays = a.gone.count { it == '1' }
    return buildString {
        append("""<svg class="spark" viewBox="0 0 ${28 * w} 32" width="${28 * w}" height="32" role="img" aria-label="Sales over the last 28 days, ${days(soldOutDays)} sold out">""")
        a.past.forEachIndexed { i, v ->
            if (a.gone[i] == '1') append("""<rect class="gone" x="${i * w}" y="29" width="${w - 1}" height="3"/>""")
            if (v > 0) { val b = maxOf(v / top * h, 1.0); append("""<rect x="${i * w}" y="${fix(27 - b)}" width="${w - 1}" height="${fix(b)}"/>""") }
        }
        append("</svg>")
    }
}

class Bar(val name: String, val value: Double, val label: String, val kind: String, val ci: List<Double>? = null)

/** Horizontal bars with the label on the bar line, plus an interval when there is one. Plain HTML, so it wraps on a phone. */
fun FlowContent.bars(caption: String, max: Double, bars: List<Bar>, mark: Pair<Double, String>? = null) = figure("bars") {
    figcaption { +caption }
    for (b in bars) div("bar") {
        span("name") { +b.name }
        span("track") {
            span("fill ${b.kind}") { style = "width:${fix(minOf(b.value / max, 1.0) * 100)}%" }
            b.ci?.let { c -> span("ci") { style = "left:${fix(c[0] / max * 100)}%;width:${fix((minOf(c[1], max) - c[0]) / max * 100)}%"; title = "95% interval ${fix(c[0], 2)} to ${fix(c[1], 2)}" } }
            mark?.let { m -> span("mark") { style = "left:${fix(m.first / max * 100)}%" } }
        }
        span("value") { +b.label }
    }
    mark?.let { p("note") { span("mark-key") {}; +it.second } }
}

/** Share of items still sold out, by days from now, for a few lengths of outage so far. */
fun curveChart(c: ReturnCurve): String {
    val l = 46; val r = 150; val w = 640; val h = 300; val t = 16; val b = 40
    fun x(j: Int) = l + (w - l - r) * j / 7.0
    fun y(v: Double) = t + (h - t - b) * (1 - v)
    val lines = listOf(1 to "s1", 3 to "s3", 10 to "s10")
    return buildString {
        append("""<svg class="curve" viewBox="0 0 $w $h" role="img" aria-label="Share of sold out items still sold out over the next seven days. The table below has the numbers.">""")
        for (g in 0..4) append("""<line class="grid" x1="$l" x2="${w - r}" y1="${fix(y(g / 4.0))}" y2="${fix(y(g / 4.0))}"/><text x="${l - 8}" y="${fix(y(g / 4.0) + 4)}" text-anchor="end">${g * 25}%</text>""")
        for (j in 0..7) append("""<text x="${fix(x(j))}" y="${h - b + 20}" text-anchor="middle">${if (j == 0) "today" else "+$j"}</text>""")
        for ((k, cls) in lines) {
            val pts = (0..7).map { j -> x(j) to y(if (j == 0) 1.0 else c.stillOut(k, j)) }
            append("""<polyline class="line $cls" points="${pts.joinToString(" ") { "${fix(it.first)},${fix(it.second)}" }}"/>""")
            pts.drop(1).forEachIndexed { i, p -> append("""<circle class="$cls" cx="${fix(p.first)}" cy="${fix(p.second)}" r="4"><title>Out ${if (k == 10) "10 days or more" else days(k)}: ${pct(c.stillOut(k, i + 1))} still out on day +${i + 1}</title></circle>""") }
        }
        val names = listOf("sold out since today" to "s1", "for 3 days" to "s3", "for 10 days or more" to "s10")
        names.forEachIndexed { i, (n, cls) -> append("""<line class="line $cls" x1="${w - r + 14}" x2="${w - r + 30}" y1="${t + 12 + i * 22}" y2="${t + 12 + i * 22}"/><text class="key" x="${w - r + 36}" y="${t + 16 + i * 22}">$n</text>""") }
        append("</svg>")
    }
}
