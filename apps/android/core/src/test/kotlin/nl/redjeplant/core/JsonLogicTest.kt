package nl.redjeplant.core

import kotlinx.serialization.json.Json
import nl.redjeplant.core.care.JsonLogic
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** The operator semantics of shared/care-rules/README.md, which follow json-logic-js. */
class JsonLogicTest {
    private fun eval(logic: String, data: Map<String, Any?> = emptyMap()) = JsonLogic.apply(Json.parseToJsonElement(logic), data)

    @Test
    fun truthiness() {
        for (falsy in listOf(null, false, 0.0, "", emptyList<Any?>(), Double.NaN)) assertFalse("$falsy", JsonLogic.truthy(falsy))
        for (truthy in listOf(true, 1.0, -1.0, "0", listOf(0.0))) assertTrue("$truthy", JsonLogic.truthy(truthy))
    }

    @Test
    fun strictEquality() {
        assertEquals(true, eval("""{"===": [1, 1.0]}"""))
        assertEquals(false, eval("""{"===": [1, "1"]}"""))
        assertEquals(true, eval("""{"===": [null, null]}"""))
        assertEquals(true, eval("""{"!==": [{"var": "x"}, null]}""", mapOf("x" to 0.0)))
        assertEquals(false, eval("""{"!==": [{"var": "x"}, null]}""", mapOf("x" to null)))
    }

    @Test
    fun andOrReturnOperands() {
        assertEquals(0.0, eval("""{"and": [true, 0, true]}"""))
        assertEquals("b", eval("""{"and": ["a", "b"]}"""))
        assertEquals("a", eval("""{"or": [0, "a", "b"]}"""))
        assertEquals(0.0, eval("""{"or": [false, 0]}"""))
        assertEquals(true, eval("""{"!": [[]]}"""))
        assertEquals(false, eval("""{"!": ["0"]}"""))
    }

    @Test
    fun comparisonsAndProduct() {
        assertEquals(true, eval("""{">=": [{"var": "d"}, {"*": [{"var": "m"}, 30]}]}""", mapOf("d" to 360.0, "m" to 12.0)))
        assertEquals(false, eval("""{"<": [2, 1]}"""))
        // JavaScript coerces null to 0; rules must guard nullable facts (validateRuleSafety).
        assertEquals(true, eval("""{">=": [null, 0]}"""))
        assertEquals(0.0, eval("""{"*": [null, 30]}"""))
    }

    @Test
    fun membership() {
        assertEquals(true, eval("""{"in": ["summer", ["spring", "summer"]]}"""))
        assertEquals(false, eval("""{"in": ["winter", ["spring", "summer"]]}"""))
        assertEquals(true, eval("""{"in": ["symptom.drooping", {"var": "s"}]}""", mapOf("s" to listOf("symptom.drooping"))))
        assertEquals(false, eval("""{"in": [1, ["1"]]}"""))
    }

    @Test
    fun unknownOperatorsAreRejected() {
        assertThrows(JsonLogic.UnsupportedOperator::class.java) { eval("""{"==": [1, "1"]}""") }
        assertThrows(JsonLogic.UnsupportedOperator::class.java) { eval("""{"if": [true, 1, 2]}""") }
    }
}
