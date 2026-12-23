package nl.redjeplant.core

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import nl.redjeplant.core.check.Advised
import nl.redjeplant.core.check.Answer
import nl.redjeplant.core.check.CheckHistory
import nl.redjeplant.core.check.Outcome
import nl.redjeplant.core.check.PastCheck
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

/** Earlier plant checks mean the same as on the site (shared/conformance/checks/history.json). */
class CheckHistoryTest {
    private val vectors = Shared.json("conformance/checks/history.json").jsonObject

    private fun JsonObject.text(name: String) = getValue(name).jsonPrimitive.contentOrNull
    private fun JsonObject.today() = LocalDate.parse(text("today"))
    private fun JsonObject.advised() = Advised(text("result")!!, texts(getValue("causes")))
    private fun texts(json: JsonElement) = json.jsonArray.map { it.jsonPrimitive.content }
    private fun JsonObject.past() = getValue("past").jsonArray.map { it.jsonObject }.map {
        PastCheck(it.text("id")!!, it.text("symptom")!!, emptyList(), it.advised(), it.text("occurred_at")!!, it.text("outcome")?.let(Outcome::valueOf), "")
    }

    private fun each(group: String, check: (String, JsonObject) -> Unit) {
        val cases = vectors.getValue(group).jsonArray.map { it.jsonObject }
        check(cases.isNotEmpty())
        cases.forEach { check(it.text("name")!!, it) }
    }

    @Test
    fun whatDidNotHelpIsNotAdvisedAgain() = each("review") { name, v ->
        val answers = v.getValue("answers").jsonArray.map { a -> texts(a).let { Answer(it[0], it[1]) } }
        assertEquals(name, v.getValue("expect").jsonObject.advised(), CheckHistory.review(v.advised(), v.text("symptom")!!, answers, v.past(), v.today()))
    }

    @Test
    fun knowsWhatThePlantPageKnows() = each("known") { name, v ->
        val events = v.getValue("events").jsonArray.map { e -> texts(e).let { it[0] to it[1] } }
        assertEquals(name, v.getValue("expect").jsonObject.mapValues { it.value.jsonPrimitive.content }, CheckHistory.known(v.text("light"), events, v.today()))
    }

    @Test
    fun asksHowItWentAfterTwoWeeks() = each("follow_up") { name, v ->
        assertEquals(name, v.text("expect"), CheckHistory.followUp(v.past(), v.today())?.id)
    }
}
