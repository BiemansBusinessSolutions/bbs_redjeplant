package nl.redjeplant.core

import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import nl.redjeplant.core.care.CareEngine
import nl.redjeplant.core.care.CareEventInput
import nl.redjeplant.core.care.CareProfileInput
import nl.redjeplant.core.care.FactsComputer
import nl.redjeplant.core.care.FactsInput
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** Every vector in shared/conformance/care-engine/ against the rules in shared/care-rules/rules/. */
class CareEngineConformanceTest {
    private val rules = Shared.dir.resolve("care-rules/rules").listFiles { f -> f.name.endsWith(".json") }!!
        .sortedBy { it.name }
        .flatMap { CareEngine.parseRules(it.readText()) }

    private val vectors = Shared.dir.resolve("conformance/care-engine").listFiles { f -> f.name.endsWith(".json") }!!
        .sortedBy { it.name }

    @Test
    fun allVectorsPass() {
        assertTrue("no vectors found", vectors.size >= 8)
        for (file in vectors) {
            val v = Shared.json("conformance/care-engine/${file.name}").jsonObject
            val input = v.getValue("input").jsonObject
            val p = input.getValue("profile").jsonObject
            val factsInput = FactsInput(
                profile = CareProfileInput(
                    p.getValue("water_need").jsonPrimitive.content,
                    p.getValue("soil_moisture").jsonPrimitive.content,
                    p.getValue("light").jsonPrimitive.content,
                    p.getValue("repot_interval_months").jsonPrimitive.int,
                ),
                events = input.getValue("events").jsonArray.map {
                    val e = it.jsonObject
                    CareEventInput(e.getValue("type").jsonPrimitive.content, e.getValue("occurred_at").jsonPrimitive.content)
                },
                symptoms = input.getValue("symptoms").jsonArray.map { it.jsonPrimitive.content },
                today = LocalDate.parse(input.getValue("today").jsonPrimitive.content),
            )

            val facts = FactsComputer.compute(factsInput)
            val expected = v.getValue("expected_facts").jsonObject
            val actual = facts.toLogicData()
            assertEquals("${file.name}: fact keys", expected.keys, actual.keys)
            for ((key, want) in expected) {
                val got = actual[key]
                val wantValue: Any? = when {
                    want is JsonNull -> null
                    key == "symptoms" -> want.jsonArray.map { it.jsonPrimitive.content }
                    want.jsonPrimitive.isString -> want.jsonPrimitive.content
                    else -> want.jsonPrimitive.content.toDouble()
                }
                assertEquals("${file.name}: $key", wantValue, got)
            }

            val advice = CareEngine.evaluate(facts, rules).map { it.ruleId }
            val expectedAdvice = v.getValue("expected_advice").jsonArray.map { it.jsonPrimitive.content }
            assertEquals("${file.name}: advice", expectedAdvice, advice)
        }
    }
}
