package nl.redjeplant.core.care

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** A care rule from shared/care-rules/rules/<name>.json. */
data class Rule(
    val id: String,
    val weight: Int,
    val cause: String,
    val actions: List<String>,
    val condition: JsonElement,
)

/** One matched rule, in ranked order. [cause] and [actions] are i18n keys. */
data class Advice(val ruleId: String, val cause: String, val actions: List<String>, val weight: Int)

object CareEngine {
    /** Parses one rule file: {"rules": [...]}. */
    fun parseRules(json: String): List<Rule> =
        Json.parseToJsonElement(json).jsonObject.getValue("rules").jsonArray.map { element ->
            val r: JsonObject = element.jsonObject
            Rule(
                id = r.getValue("id").jsonPrimitive.content,
                weight = r.getValue("weight").jsonPrimitive.int,
                cause = r.getValue("cause").jsonPrimitive.content,
                actions = r.getValue("actions").jsonArray.map { it.jsonPrimitive.content },
                condition = r.getValue("when"),
            )
        }

    /** Matching rules, sorted by weight descending, then id ascending (byte order; ids are ASCII). */
    fun evaluate(facts: Facts, rules: List<Rule>): List<Advice> {
        val data = facts.toLogicData()
        return rules
            .filter { JsonLogic.truthy(JsonLogic.apply(it.condition, data)) }
            .map { Advice(it.id, it.cause, it.actions, it.weight) }
            .sortedWith(compareByDescending<Advice> { it.weight }.thenBy { it.ruleId })
    }

    fun advise(input: FactsInput, rules: List<Rule>): List<Advice> = evaluate(FactsComputer.compute(input), rules)
}
