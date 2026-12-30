package backanyway

import kotlinx.serialization.Serializable

/** One item in one store, one entry per day. A day that is not [known] has no record, which is not the same as no sales. */
class History(val units: DoubleArray, val soldOut: BooleanArray, val known: BooleanArray = BooleanArray(units.size) { true }) {
    init { require(units.size == soldOut.size && units.size == known.size) { "units, soldOut and known must cover the same days" } }
    val days get() = units.size

    /** Days in a row the item has been sold out, counting [day] itself. */
    fun daysOut(day: Int): Int {
        var k = 0
        while (day - k >= 0 && soldOut[day - k]) k++
        return k
    }

    /** Further days it stayed sold out after [day], or null when the data ends or breaks off before we can tell. */
    fun stayedOut(day: Int, horizon: Int = HORIZON): Int? {
        if (day + horizon >= days) return null
        for (j in 0 until horizon) {
            if (!known[day + 1 + j]) return null
            if (!soldOut[day + 1 + j]) return j
        }
        return horizon
    }

    /** Mean units on the days before [day] that had stock. Null when there were none. */
    fun demand(day: Int, window: Int = WINDOW): Double? {
        var sum = 0.0
        var n = 0
        for (t in maxOf(0, day - window) until day) if (known[t] && !soldOut[t]) { sum += units[t]; n++ }
        return if (n == 0) null else sum / n
    }
}

const val HORIZON = 7
const val WINDOW = 28

/** From this many days on, items are counted together. */
const val LAST_BUCKET = 10

/**
 * How long sold out items stay sold out when nobody sends a request.
 * `stillOut[k][j]` is the share of items, out for k + 1 days so far, that were still out j + 1 days later.
 */
@Serializable
class ReturnCurve(val stillOut: List<List<Double>>, val seen: List<Int>) {

    fun stillOut(daysOut: Int, later: Int): Double {
        require(later in 1..HORIZON)
        return stillOut[bucket(daysOut)][later - 1]
    }

    fun backTomorrow(daysOut: Int) = 1 - stillOut(daysOut, 1)

    /** Sold out days a request is expected to save when it puts the item back on the shelf [arrives] days from now. */
    fun daysSaved(daysOut: Int, arrives: Int = 1): Double {
        require(arrives >= 1) { "a request cannot arrive before tomorrow" }
        var sum = 0.0
        for (j in arrives..HORIZON) sum += stillOut(daysOut, j)
        return sum
    }

    /** Units a request is expected to add over not sending it. */
    fun worth(daysOut: Int, demand: Double, arrives: Int = 1) = daysSaved(daysOut, arrives) * demand

    private fun bucket(daysOut: Int): Int {
        require(daysOut >= 1) { "the item is not sold out" }
        return minOf(daysOut, LAST_BUCKET) - 1
    }

    companion object {
        /** Fewer sold out days than this behind a row and the row borrows from the shorter outages before it. */
        const val ENOUGH = 20

        /**
         * Learns the curve from days that have already played out. Days on which a request was sent belong in [skip],
         * otherwise the curve learns from its own successes.
         */
        fun learn(items: List<History>, from: Int = WINDOW, skip: (item: Int, day: Int) -> Boolean = { _, _ -> false }): ReturnCurve {
            val seen = IntArray(LAST_BUCKET)
            val out = Array(LAST_BUCKET) { IntArray(HORIZON) }
            items.forEachIndexed { i, h ->
                for (day in from until h.days) {
                    if (!h.soldOut[day] || skip(i, day)) continue
                    val stayed = h.stayedOut(day) ?: continue
                    if ((h.demand(day) ?: 0.0) <= 0.0) continue
                    val k = minOf(h.daysOut(day), LAST_BUCKET) - 1
                    seen[k]++
                    for (j in 0 until stayed) out[k][j]++
                }
            }
            if (seen.sum() == 0) throw NotEnoughHistory("no outage in the data has played out yet")
            val rows = ArrayList<List<Double>>()
            for (k in 0 until LAST_BUCKET) {
                // Pool neighbours only when a row is thin, so a full table is exactly the plain counts.
                var lo = k
                var hi = k
                while ((lo..hi).sumOf { seen[it] } < ENOUGH && (lo > 0 || hi < LAST_BUCKET - 1)) {
                    if (lo > 0) lo--
                    if (hi < LAST_BUCKET - 1 && (lo..hi).sumOf { seen[it] } < ENOUGH) hi++
                }
                val n = (lo..hi).sumOf { seen[it] }
                rows += List(HORIZON) { j -> (lo..hi).sumOf { out[it][j] }.toDouble() / n }
            }
            return ReturnCurve(rows, seen.toList())
        }
    }
}

class NotEnoughHistory(message: String) : Exception(message)
