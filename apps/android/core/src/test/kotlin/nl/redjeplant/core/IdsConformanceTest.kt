package nl.redjeplant.core

import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import nl.redjeplant.core.ids.Uuids
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class IdsConformanceTest {
    @Test
    fun uuidV5Vectors() {
        val v = Shared.json("conformance/ids/uuidv5.json").jsonObject
        val namespace = v.getValue("namespace").jsonPrimitive.content
        assertEquals(Uuids.PLANT_NAMESPACE, namespace)
        val cases = v.getValue("cases").jsonArray
        assertTrue(cases.isNotEmpty())
        for (c in cases) {
            val o = c.jsonObject
            assertEquals(o.getValue("uuid").jsonPrimitive.content, Uuids.v5(namespace, o.getValue("name").jsonPrimitive.content))
        }
    }

    @Test
    fun uuidV7FormatVectors() {
        val v = Shared.json("conformance/ids/uuidv7-format.json").jsonObject
        for (s in v.getValue("valid").jsonArray) assertTrue(s.toString(), Uuids.isUuidV7(s.jsonPrimitive.content))
        for (s in v.getValue("invalid").jsonArray) assertFalse(s.toString(), Uuids.isUuidV7(s.jsonPrimitive.content))
    }

    @Test
    fun generatedV7IsValidAndTimeOrdered() {
        val a = Uuids.v7(1_797_328_380_000)
        val b = Uuids.v7(1_797_328_380_001)
        assertTrue(Uuids.isUuidV7(a))
        assertTrue(a < b)
        // 1797328380000 ms = 0x01a2791ea060: the first 48 bits, big-endian.
        assertTrue(a, a.startsWith("01a2791e-a060-7"))
    }
}
