package backanyway

import kotlin.test.*

class EngineTest {
    private fun h(out: String, units: Double = 2.0) = History(DoubleArray(out.length) { if (out[it] == '1') 0.0 else units }, BooleanArray(out.length) { out[it] == '1' })
    private val pad = "0".repeat(28)

    @Test fun countsDaysOutAndDaysLeft() {
        val x = h(pad + "1110000000000")
        assertEquals(1, x.daysOut(28)); assertEquals(3, x.daysOut(30)); assertEquals(0, x.daysOut(31))
        assertEquals(2, x.stayedOut(28)); assertEquals(0, x.stayedOut(30))
        assertNull(x.stayedOut(x.days - HORIZON), "the end of the data is not a return")
    }

    @Test fun demandIgnoresSoldOutDays() {
        val x = History(doubleArrayOf(4.0, 0.0, 2.0, 0.0), booleanArrayOf(false, true, false, true))
        assertEquals(3.0, x.demand(3)); assertNull(History(doubleArrayOf(0.0, 0.0), booleanArrayOf(true, true)).demand(1))
    }

    @Test fun itemsThatAlwaysReturnTomorrowAreWorthNothing() {
        val c = ReturnCurve.learn(List(30) { h(pad + "1000000000000") })
        assertEquals(1.0, c.backTomorrow(1)); assertEquals(0.0, c.worth(1, 10.0))
    }

    @Test fun itemsThatNeverReturnAreWorthTheWholeWeek() {
        val c = ReturnCurve.learn(List(30) { h(pad + "1".repeat(20)) })
        assertEquals(70.0, c.worth(1, 10.0)); assertEquals(60.0, c.worth(1, 10.0, arrives = 2))
    }

    @Test fun aLateRequestIsNeverWorthMore() {
        val c = ReturnCurve.learn(List(40) { h(pad + "1".repeat(1 + it % 9) + "0".repeat(20)) })
        for (k in 1..12) for (a in 2..7) assertTrue(c.worth(k, 1.0, a) <= c.worth(k, 1.0, a - 1))
    }

    @Test fun skippedDaysDoNotTeach() {
        val items = List(30) { h(pad + "1000000000000") } + List(30) { h(pad + "1".repeat(20)) }
        assertEquals(1.0, ReturnCurve.learn(items, skip = { i, _ -> i >= 30 }).backTomorrow(1))
    }

    @Test fun noOutageIsAnErrorNotAZero() { assertFailsWith<NotEnoughHistory> { ReturnCurve.learn(listOf(h("0".repeat(60)))) } }

    @Test fun datesRoundTrip() {
        assertEquals(0, epochDay("1970-01-01")); assertEquals(19444, epochDay("2023-03-28"))
        for (d in 19000..21000) assertEquals(d, epochDay(dateOf(d)))
        for (s in listOf("2026-02-29", "2026-13-01", "30/12/2026", "2026-1-2", "", "2026-12-300")) assertNull(epochDay(s), s)
        assertNotNull(epochDay("2028-02-29")); assertNotNull(epochDay("2026-12-30T00:00:00"))
    }

    private fun csv(rows: (Int) -> String, head: String = "store,item,date,units,sold_out") = head + "\n" + (0 until 60).joinToString("\n") { rows(it) }

    @Test fun readsAliasesQuotesSemicolonsAndOnHand() {
        val f = readSales(csv({ "\"Main St, 5\";A1;${dateOf(20000 + it)};3;${if (it == 40) 0 else 9}" }, "Site;SKU;Date;Qty;On Hand"))
        assertEquals("Main St, 5" to "A1", f.names.single()); assertEquals(1, f.items[0].soldOut.count { it }); assertTrue(f.items[0].soldOut[40])
    }

    @Test fun saysWhatIsWrongWithAFile() {
        assertTrue(assertFailsWith<BadFile> { readSales("a,b\n1,2") }.message!!.contains("store"))
        assertTrue(assertFailsWith<BadFile> { readSales("store,item,date,units\n1,2,2026-01-01,3") }.message!!.contains("sold_out"))
        assertTrue(assertFailsWith<BadFile> { readSales("store,item,date,units,oos\n1,2,2026-01-01,3,0") }.message!!.contains("1 days"))
        assertFailsWith<BadFile> { readSales("") }
    }

    @Test fun countsBadAndRepeatedRows() {
        val f = readSales(csv({ if (it == 5) "1,A,nonsense,3,0" else "1,A,${dateOf(20000 + if (it == 7) 6 else it)},3,0" }))
        assertEquals(3, f.warnings.size); assertTrue(f.warnings[0].contains("line 7")); assertEquals(6.0, f.items[0].units[6])
    }

    private fun alert(id: Int, out: Int, demand: Double, stays: Int) = Alert(id, 1, id, out, demand, demand, .5, 9, stays, List(28) { 1.0 }, "0".repeat(28))

    @Test fun aRequestEndsTheOutageAndOnlyThatOne() {
        val week = WeekData("2026-01-01", 1, listOf(
            listOf(alert(1, 1, 2.0, 2)), listOf(alert(1, 2, 2.0, 1)), listOf(alert(1, 3, 2.0, 0)), emptyList(), listOf(alert(1, 1, 2.0, 0))))
        val c = ReturnCurve(List(LAST_BUCKET) { List(HORIZON) { .5 } }, List(LAST_BUCKET) { 9 })
        val r = Replay(week, c, listOf(listOf(1), emptyList(), emptyList(), emptyList()))
        assertEquals(0, r.open(1).size); assertEquals(0, r.open(2).size); assertEquals(1, r.open(4).size, "a new outage is listed again")
        assertEquals(4.0, r.totals.earned); assertEquals(14.0, r.totals.atRisk)
        assertEquals(listOf(emptyList<Int>()), Replay(week, c, listOf(listOf(99, 98))).picks, "picks that were not on the list are dropped")
    }
}
