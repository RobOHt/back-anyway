package backanyway

/** A sales file as a retailer would export it: store, item, date, units, and sold_out or on_hand. */
class SalesFile(val names: List<Pair<String, String>>, val items: List<History>, val dates: List<String>, val warnings: List<String>)

class BadFile(message: String) : Exception(message)

private val NAMES = mapOf(
    "store" to listOf("store", "store_id", "site", "location"),
    "item" to listOf("item", "item_id", "sku", "product", "product_id"),
    "date" to listOf("date", "dt", "day"),
    "units" to listOf("units", "sales", "qty", "quantity", "units_sold", "sale_amount"),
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

fun readSales(text: String): SalesFile {
    val lines = text.removePrefix("\uFEFF").lineSequence().filter { it.isNotBlank() }.toList()
    if (lines.size < 2) throw BadFile("The file has no rows.")
    val sep = listOf(',', ';', '\t').maxBy { c -> lines[0].count { it == c } }
    val head = splitCsvLine(lines[0], sep).map { it.lowercase().replace(' ', '_') }
    fun col(name: String) = head.indexOfFirst { it in NAMES.getValue(name) }
    val store = col("store"); val item = col("item"); val date = col("date"); val units = col("units")
    val soldOut = col("sold_out"); val onHand = col("on_hand")
    val missing = listOf("store" to store, "item" to item, "date" to date, "units" to units).filter { it.second < 0 }.map { it.first }
    if (missing.isNotEmpty()) throw BadFile("Missing column: ${missing.joinToString(", ")}. Found: ${head.joinToString(", ")}.")
    if (soldOut < 0 && onHand < 0) throw BadFile("The file needs a sold_out column (1 or 0) or an on_hand column.")

    class Row(val units: Double, val out: Boolean)
    val rows = LinkedHashMap<Pair<String, String>, HashMap<Int, Row>>()
    var bad = 0; var firstBad = 0; var twice = 0
    var lo = Int.MAX_VALUE; var hi = Int.MIN_VALUE
    for (n in 1 until lines.size) {
        val c = splitCsvLine(lines[n], sep)
        fun cell(i: Int) = c.getOrNull(i) ?: ""
        val day = epochDay(cell(date))
        val u = cell(units).toDoubleOrNull()
        val out = if (soldOut >= 0) when (cell(soldOut).lowercase()) {
            "1", "true", "yes", "y", "t" -> true
            "0", "false", "no", "n", "f" -> false
            else -> null
        } else cell(onHand).toDoubleOrNull()?.takeIf { it.isFinite() }?.let { it <= 0 }
        if (day == null || u == null || !u.isFinite() || out == null || cell(store).isEmpty() || cell(item).isEmpty()) {
            if (bad++ == 0) firstBad = n + 1
            continue
        }
        lo = minOf(lo, day); hi = maxOf(hi, day)
        val m = rows.getOrPut(cell(store) to cell(item)) { HashMap() }
        // The same day twice is usually two lines of one receipt file: add the units, and call it sold out only if both say so.
        val before = m[day]
        if (before != null) twice++
        m[day] = if (before == null) Row(maxOf(u, 0.0), out) else Row(before.units + maxOf(u, 0.0), before.out && out)
    }
    if (rows.isEmpty()) throw BadFile("No row could be read. Dates must look like 2026-12-30.")
    val span = hi - lo + 1
    if (span > 1100) throw BadFile("The dates span $span days. Is there a wrong year in the file?")
    if (span < WINDOW + HORIZON + 1) throw BadFile("The file covers $span days. At least ${WINDOW + HORIZON + 1} are needed.")
    var gaps = 0
    val items = rows.values.map { m ->
        gaps += span - m.size
        // A day without a row counts as no sales and in stock, which can only end an outage, never invent one.
        History(DoubleArray(span) { m[lo + it]?.units ?: 0.0 }, BooleanArray(span) { m[lo + it]?.out ?: false })
    }
    val warnings = buildList {
        if (bad > 0) add("$bad ${if (bad == 1) "row was" else "rows were"} skipped because a value could not be read. The first is line $firstBad.")
        if (twice > 0) add("$twice ${if (twice == 1) "row repeats" else "rows repeat"} a store, item and day. Their units were added up.")
        if (gaps > 0) add("$gaps item days have no row. They count as in stock with no sales, which makes outages look shorter.")
    }
    return SalesFile(rows.keys.toList(), items, List(span) { dateOf(lo + it) }, warnings)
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
class Report(val curve: ReturnCurve, val outages: Int, val atRisk: Double, val cost: Double, val tested: Int, val predicted: Double, val testCost: Double, val testAtRisk: Double, val tonight: List<Open>) {
    class Open(val store: String, val item: String, val daysOut: Int, val demand: Double, val backTomorrow: Double, val worth: Double)
}

fun report(f: SalesFile, arrives: Int = 1): Report {
    val curve = ReturnCurve.learn(f.items)
    val last = f.dates.size - 1
    // Learn on the earlier half of the outages that have played out, try it on the later half.
    val cut = WINDOW + (last - HORIZON - WINDOW + 1) / 2
    val early = runCatching { ReturnCurve.learn(f.items.map { h -> History(h.units.copyOf(cut + 0), h.soldOut.copyOf(cut + 0)) }) }.getOrNull()
    var outages = 0; var atRisk = 0.0; var cost = 0.0
    var tested = 0; var predicted = 0.0; var testCost = 0.0; var testAtRisk = 0.0
    val tonight = ArrayList<Report.Open>()
    f.items.forEachIndexed { i, h ->
        for (day in WINDOW..last) {
            if (!h.soldOut[day]) continue
            val dem = h.demand(day) ?: continue
            if (dem <= 0) continue
            val k = h.daysOut(day)
            if (day == last) tonight += Report.Open(f.names[i].first, f.names[i].second, k, dem, curve.backTomorrow(k), curve.worth(k, dem, arrives))
            val stayed = h.stayedOut(day) ?: continue
            val real = maxOf(0, stayed - (arrives - 1)) * dem
            outages++; atRisk += HORIZON * dem; cost += real
            if (early != null && day >= cut) { tested++; predicted += early.worth(k, dem, arrives); testCost += real; testAtRisk += HORIZON * dem }
        }
    }
    return Report(curve, outages, atRisk, cost, tested, predicted, testCost, testAtRisk, tonight.sortedByDescending { it.worth })
}
