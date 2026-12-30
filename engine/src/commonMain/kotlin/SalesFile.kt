package backanyway

/** A sales file as a retailer would export it: store, item, date, units, and sold_out or on_hand. */
class SalesFile(val names: List<Pair<String, String>>, val items: List<History>, val dates: List<String>, val warnings: List<String>)

class BadFile(message: String) : Exception(message)

private val NAMES = mapOf(
    "store" to listOf("store", "store_id", "site", "location"),
    "item" to listOf("item", "item_id", "sku", "product", "product_id"),
    "date" to listOf("date", "dt", "day"),
    "units" to listOf("units", "units_sold", "qty", "quantity", "sales", "sale_amount"),
    "sold_out" to listOf("sold_out", "soldout", "stockout", "oos", "out_of_stock"),
    "on_hand" to listOf("on_hand", "onhand", "stock", "inventory", "soh"),
)

fun splitCsvLine(line: String, sep: Char): List<String> {
    val out = ArrayList<String>()
    val cell = StringBuilder()
    var quoted = false
    var i = 0
    while (i < line.length) {
        val c = line[i]
        when {
            quoted && c == '"' && i + 1 < line.length && line[i + 1] == '"' -> { cell.append('"'); i++ }
            c == '"' -> quoted = !quoted
            c == sep && !quoted -> { out += cell.toString().trim(); cell.clear() }
            else -> cell.append(c)
        }
        i++
    }
    out += cell.toString().trim()
    return out
}

/** Days since 1970-01-01, or null when [s] is not a real yyyy-mm-dd date. */
fun epochDay(s: String): Int? {
    if (s.length < 10 || s[4] != '-' || s[7] != '-' || (s.length > 10 && s[10] !in "T ")) return null
    val y = s.substring(0, 4).toIntOrNull() ?: return null
    val m = s.substring(5, 7).toIntOrNull() ?: return null
    val d = s.substring(8, 10).toIntOrNull() ?: return null
    val leap = y % 4 == 0 && (y % 100 != 0 || y % 400 == 0)
    val lengths = intArrayOf(31, if (leap) 29 else 28, 31, 30, 31, 30, 31, 31, 30, 31, 30, 31)
    if (m !in 1..12 || d !in 1..lengths[m - 1]) return null
    val yy = if (m <= 2) y - 1 else y
    val era = yy.floorDiv(400)
    val yoe = yy - era * 400
    val doy = (153 * (m + (if (m > 2) -3 else 9)) + 2) / 5 + d - 1
    return era * 146097 + yoe * 365 + yoe / 4 - yoe / 100 + doy - 719468
}

private val THOUSANDS = Regex("""^-?\d{1,3}(,\d{3})+(\.\d+)?$""")
private val LIKE_THOUSANDS = Regex("""^-?\d{1,3}\.\d{3}$""")
private val DECIMAL_COMMA = Regex("""^-?(\d+|\d{1,3}(\.\d{3})+),\d+$""")

private fun number(s: String, decimalComma: Boolean): Double? = when {
    decimalComma -> s.replace(".", "").replace(',', '.')
    THOUSANDS.matches(s) -> s.replace(",", "")
    else -> s
}.toDoubleOrNull()?.takeIf { it.isFinite() }

private fun yes(s: String): Boolean? = when (s.lowercase()) {
    "true", "yes", "y", "t" -> true
    "false", "no", "n", "f" -> false
    else -> when (s.toDoubleOrNull()) { 1.0 -> true; 0.0 -> false; else -> null }
}

private fun many(n: Int, one: String, more: String) = "$n ${if (n == 1) one else more}"

fun readSales(text: String): SalesFile {
    val lines = text.removePrefix("\uFEFF").lineSequence().filter { it.isNotBlank() }.toList()
    if (lines.size < 2) throw BadFile("The file has no rows.")
    val sep = listOf(',', ';', '\t').maxBy { c -> lines[0].count { it == c } }
    val head = splitCsvLine(lines[0], sep).map { it.lowercase().replace(' ', '_') }
    // The order of the names decides, not the order of the columns, so "units" wins over "sales", which may be money.
    fun col(name: String) = NAMES.getValue(name).firstNotNullOfOrNull { n -> head.indexOf(n).takeIf { it >= 0 } } ?: -1
    val store = col("store"); val item = col("item"); val date = col("date"); val units = col("units")
    val soldOut = col("sold_out"); val onHand = col("on_hand")
    val missing = listOf("store" to store, "item" to item, "date" to date, "units" to units).filter { it.second < 0 }.map { it.first }
    if (missing.isNotEmpty()) throw BadFile("Missing column: ${missing.joinToString(", ")}. Found: ${head.joinToString(", ")}.")
    if (soldOut < 0 && onHand < 0) throw BadFile("The file needs a sold_out column (1 or 0) or an on_hand column.")

    val cells = (1 until lines.size).map { splitCsvLine(lines[it], sep) }
    val seen = cells.mapNotNull { it.getOrNull(units) }
    val decimalComma = sep != ',' && seen.any { DECIMAL_COMMA.matches(it) && !THOUSANDS.matches(it) }
    val dotted = seen.filter { '.' in it }

    class Row(val units: Double, val out: Boolean)
    val rows = LinkedHashMap<Pair<String, String>, HashMap<Int, Row>>()
    val unread = LinkedHashMap<String, Pair<Int, String>>()
    val perDay = HashMap<Int, Int>()
    var twice = 0
    cells.forEachIndexed { n, c ->
        fun cell(i: Int) = c.getOrNull(i) ?: ""
        val day = epochDay(cell(date))
        val u = number(cell(units), decimalComma)
        val out = if (soldOut >= 0) yes(cell(soldOut)) else number(cell(onHand), decimalComma)?.let { it <= 0 }
        val broken = when {
            cell(store).isEmpty() -> store
            cell(item).isEmpty() -> item
            day == null -> date
            u == null -> units
            out == null -> if (soldOut >= 0) soldOut else onHand
            else -> -1
        }
        if (broken >= 0) {
            val before = unread[head[broken]]
            unread[head[broken]] = if (before == null) 1 to "line ${n + 2} has \"${cell(broken).take(30)}\"" else before.first + 1 to before.second
            return@forEachIndexed
        }
        val m = rows.getOrPut(cell(store) to cell(item)) { HashMap() }
        // The same day twice is usually two lines of one receipt file: add the units, and call it sold out only if both say so.
        val before = m[day!!]
        if (before != null) twice++ else perDay[day] = (perDay[day] ?: 0) + 1
        m[day] = if (before == null) Row(u!!, out!!) else Row(before.units + u!!, before.out && out!!)
    }
    val skipped = unread.map { (name, v) ->
        val hint = when (name) { head[date] -> " Dates must look like 2026-12-30."; head.getOrNull(soldOut) -> " It must be 1 or 0."; else -> "" }
        "${many(v.first, "row was", "rows were")} skipped because \"$name\" could not be read, for example ${v.second}.$hint"
    }
    fun fail(m: String): Nothing = throw BadFile((listOf(m) + skipped).joinToString(" "))
    if (rows.isEmpty()) fail("No row could be read.")

    // A stray row on another date must not decide which evening is "tonight": keep the days that at least half of the usual rows reach.
    val usual = perDay.values.sorted().let { it[it.size / 2] }
    val full = perDay.filterValues { it * 2 >= usual }.keys
    val lo = full.min(); val hi = full.max(); val span = hi - lo + 1
    val stray = perDay.filterKeys { it !in lo..hi }.values.sum()
    if (span > 1100) fail("The dates span $span days. Is there a wrong year in the file?")
    if (span < WINDOW + HORIZON + 1) fail("The file covers $span days. At least ${WINDOW + HORIZON + 1} are needed.")

    var gaps = 0; var negative = 0
    val kept = rows.filterValues { m -> m.keys.any { it in lo..hi } }
    val items = kept.values.map { m ->
        for ((d, r) in m) if (d in lo..hi && r.units < 0) negative++
        val first = m.keys.filter { it in lo..hi }.min() - lo
        gaps += (first until span).count { m[lo + it] == null }
        History(DoubleArray(span) { maxOf(m[lo + it]?.units ?: 0.0, 0.0) }, BooleanArray(span) { m[lo + it]?.out ?: false }, BooleanArray(span) { m[lo + it] != null })
    }
    val warnings = skipped + buildList {
        if (head[units] !in listOf("units", "qty", "quantity", "units_sold")) add("Units were read from the column \"${head[units]}\". If that is money, the results are in money too.")
        if (!decimalComma && dotted.isNotEmpty() && dotted.all { LIKE_THOUSANDS.matches(it) }) add("Units such as ${dotted[0]} were read with a decimal point. If that means ${dotted[0].replace(".", "")}, every amount here is far too low.")
        if (stray > 0) add("${many(stray, "row was", "rows were")} left out because hardly any item has a row on that date. The file is read from ${dateOf(lo)} to ${dateOf(hi)}.")
        if (twice > 0) add("${many(twice, "row repeats", "rows repeat")} a store, item and day. Their units were added up.")
        if (negative > 0) add("${many(negative, "item day has", "item days have")} negative units, which count as zero sales.")
        if (gaps > 0) add("${many(gaps, "item day has", "item days have")} no row and ${if (gaps == 1) "was" else "were"} left out. If your export drops days without sales, add them as zeros, otherwise daily sales look too high.")
    }
    return SalesFile(kept.keys.toList(), items, List(span) { dateOf(lo + it) }, warnings)
}

fun dateOf(epochDay: Int): String {
    val z = epochDay + 719468
    val era = z.floorDiv(146097)
    val doe = z - era * 146097
    val yoe = (doe - doe / 1460 + doe / 36524 - doe / 146096) / 365
    val doy = doe - (365 * yoe + yoe / 4 - yoe / 100)
    val mp = (5 * doy + 2) / 153
    val d = doy - (153 * mp + 2) / 5 + 1
    val m = if (mp < 10) mp + 3 else mp - 9
    val y = yoe + era * 400 + (if (m <= 2) 1 else 0)
    return "${y.toString().padStart(4, '0')}-${m.toString().padStart(2, '0')}-${d.toString().padStart(2, '0')}"
}

/** What the file says about past outages, and what tonight's requests would be worth. */
class Report(
    val curve: ReturnCurve, val outages: Int,
    /** Sales at risk from the day a request arrives to the end of the week, and what the outages went on to cost over the same days. */
    val atRisk: Double, val cost: Double,
    val tested: Int, val predicted: Double, val testCost: Double, val testAtRisk: Double,
    val tonight: List<Open>,
    /** Sold out tonight, with no sales in the last four weeks to value them by. */
    val unvalued: List<Open>,
) {
    class Open(val store: String, val item: String, val daysOut: Int, val demand: Double, val backTomorrow: Double, val worth: Double)
}

fun report(f: SalesFile, arrives: Int = 1): Report {
    val curve = ReturnCurve.learn(f.items)
    val last = f.dates.size - 1
    val left = HORIZON + 1 - arrives
    // Learn on the earlier half of the outages that have played out, try it on the later half.
    val cut = WINDOW + (last - HORIZON - WINDOW + 1) / 2
    val early = try { ReturnCurve.learn(f.items.map { h -> History(h.units.copyOf(cut), h.soldOut.copyOf(cut), h.known.copyOf(cut)) }) } catch (e: NotEnoughHistory) { null }
    var outages = 0; var atRisk = 0.0; var cost = 0.0
    var tested = 0; var predicted = 0.0; var testCost = 0.0; var testAtRisk = 0.0
    val tonight = ArrayList<Report.Open>(); val unvalued = ArrayList<Report.Open>()
    f.items.forEachIndexed { i, h ->
        for (day in WINDOW..last) {
            if (!h.soldOut[day]) continue
            val dem = h.demand(day) ?: 0.0
            val k = h.daysOut(day)
            if (day == last) (if (dem > 0) tonight else unvalued) += Report.Open(f.names[i].first, f.names[i].second, k, dem, curve.backTomorrow(k), curve.worth(k, dem, arrives))
            if (dem <= 0) continue
            val stayed = h.stayedOut(day) ?: continue
            val real = maxOf(0, stayed - (arrives - 1)) * dem
            outages++; atRisk += left * dem; cost += real
            if (early != null && day >= cut) { tested++; predicted += early.worth(k, dem, arrives); testCost += real; testAtRisk += left * dem }
        }
    }
    return Report(curve, outages, atRisk, cost, tested, predicted, testCost, testAtRisk, tonight.sortedByDescending { it.worth }, unvalued.sortedByDescending { it.daysOut })
}
