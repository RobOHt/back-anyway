package backanyway.web

import backanyway.ReturnCurve
import kotlinx.serialization.json.*

/** Every number the pages quote is read from the study's own output, never typed in. */
class Study(results: String, agents: String) {
    private val r = Json.parseToJsonElement(results).jsonObject
    private val a = Json.parseToJsonElement(agents).jsonObject

    private fun JsonElement.at(vararg path: String): JsonElement = path.fold(this) { e, k -> e.jsonObject.getValue(k) }
    fun num(vararg path: String) = r.at(*path).jsonPrimitive.double
    fun list(vararg path: String) = ci(*path)
    fun ci(vararg path: String) = r.at(*path).jsonArray.map { it.jsonPrimitive.double }
    val agentNights = a.at("together", "nights").jsonPrimitive.int
    fun agent(arm: String, field: String, set: String = "together") = a.at(set, "results", arm, field).jsonPrimitive.double
    fun agentCi(arm: String, field: String) = a.at("together", "results", arm, field).jsonArray.map { it.jsonPrimitive.double }

    val curve: ReturnCurve = r.at("curve").jsonObject.let { c ->
        ReturnCurve((1..10).map { k -> c.getValue("$k").jsonArray.map { it.jsonPrimitive.double } }, List(10) { 0 })
    }
    val cities = r.at("checks", "byCity").jsonObject.values.map { it.at("n").jsonPrimitive.int to it.at("curve").jsonPrimitive.double }
}
