package backanyway

import kotlinx.serialization.json.*
import kotlin.math.abs
import kotlin.test.*

/** The study is in Python and the site is in Kotlin. Both must get the same numbers from the same 400 items. */
class PythonTest {
    private val fx = Json.parseToJsonElement(javaClass.getResource("/python.json")!!.readText()).jsonObject
    private val items = fx["items"]!!.jsonArray.map { o ->
        History(o.jsonObject["units"]!!.jsonArray.map { it.jsonPrimitive.double }.toDoubleArray(), o.jsonObject["out"]!!.jsonPrimitive.content.map { it == '1' }.toBooleanArray())
    }

    @Test fun sameCurveDemandAndWorth() {
        val curve = ReturnCurve.learn(items)
        val py = fx["curve"]!!.jsonObject
        for (k in 1..LAST_BUCKET) if (curve.seen[k - 1] >= ReturnCurve.ENOUGH) for (j in 1..HORIZON)
            assertEquals(py["$k"]!!.jsonArray[j - 1].jsonPrimitive.double, curve.stillOut(k, j), 1e-12, "k=$k j=$j")
        val rows = fx["detections"]!!.jsonArray.map { r -> r.jsonArray.map { it.jsonPrimitive.double } }
        assertEquals(rows.size, curve.seen.sum())
        assertTrue(rows.size > 500)
        for (r in rows) {
            val h = items[r[0].toInt()]; val day = r[1].toInt(); val k = h.daysOut(day)
            assertEquals(r[2].toInt(), k); assertEquals(r[3].toInt(), h.stayedOut(day)); assertTrue(abs(r[4] - h.demand(day)!!) < 1e-6)
            if (curve.seen[minOf(k, LAST_BUCKET) - 1] < ReturnCurve.ENOUGH) continue
            assertEquals(r[5], curve.worth(k, r[4]), 1e-9); assertEquals(r[6], curve.worth(k, r[4], 2), 1e-9)
        }
    }
}
