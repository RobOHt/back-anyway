package backanyway

import kotlinx.serialization.Serializable

/** A sold out item on one evening of the recorded week. `stays` and `after` are the future: only scoring may read them. */
@Serializable
data class Alert(
    val id: Int, val store: Int, val item: Int, val out: Int, val demand: Double, val after: Double,
    val elsewhere: Double, val others: Int, val stays: Int, val past: List<Double>, val gone: String,
) {
    val weekAtRisk get() = HORIZON * demand

    /** What the outage really went on to cost, and so what a request tonight really earns. */
    val earned get() = stays * (demand + after) / 2
}

@Serializable
data class WeekData(val firstDate: String, val city: Int, val nights: List<List<Alert>>)

enum class Rule { AT_RISK, DAYS_TIMES_DEMAND, WORTH, HINDSIGHT }

const val REQUESTS = 5

/** Replays the recorded week. The state is only the picks, so a week fits in a link. */
class Replay(val data: WeekData, val curve: ReturnCurve, picks: List<List<Int>>) {
    val picks: List<List<Int>>

    init {
        // A link can be edited by hand: keep only picks that were possible on that evening.
        val kept = ArrayList<List<Int>>()
        for (n in 0 until minOf(picks.size, data.nights.size)) {
            val open = open(n, kept).map { it.id }.toSet()
            kept += picks[n].distinct().filter { it in open }.take(REQUESTS)
        }
        this.picks = kept
    }

    val night get() = picks.size
    val finished get() = night >= data.nights.size

    fun open(night: Int = this.night): List<Alert> = open(night, picks)

    /** Sold out that evening, minus the outages an earlier request already ended. */
    private fun open(night: Int, picks: List<List<Int>>): List<Alert> = data.nights[night].filter { a ->
        picks.take(night).withIndex().none { (n, ids) -> a.id in ids && a.out > night - n }
    }

    fun sent(night: Int): List<Alert> = data.nights[night].filter { it.id in picks[night] }

    fun worth(a: Alert) = curve.worth(a.out, a.demand)

    fun ranked(alerts: List<Alert>, rule: Rule): List<Alert> = alerts.sortedWith(compareByDescending<Alert> {
        when (rule) {
            Rule.AT_RISK -> it.weekAtRisk
            Rule.DAYS_TIMES_DEMAND -> it.out * it.demand
            Rule.WORTH -> worth(it)
            Rule.HINDSIGHT -> it.earned
        }
    }.thenBy { it.id })

    val totals: Totals get() {
        val all = (0 until night).flatMap { sent(it) }
        return Totals(all.size, all.count { it.stays == 0 }, all.sumOf { it.weekAtRisk }, all.sumOf { worth(it) }, all.sumOf { it.earned })
    }

    companion object {
        /** The same week played by a rule. */
        fun by(rule: Rule, data: WeekData, curve: ReturnCurve, nights: Int = data.nights.size): Replay {
            var r = Replay(data, curve, emptyList())
            repeat(nights) { r = Replay(data, curve, r.picks + listOf(r.ranked(r.open(), rule).take(REQUESTS).map { it.id })) }
            return r
        }
    }
}

data class Totals(val sent: Int, val backAnyway: Int, val atRisk: Double, val worth: Double, val earned: Double)
