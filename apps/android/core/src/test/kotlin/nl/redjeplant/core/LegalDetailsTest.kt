package nl.redjeplant.core

import nl.redjeplant.core.legal.LegalDetails
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Mirrors apps/web/test/legal.test.ts. Placeholder values only: real company details never go in this repo (charter §3.5). */
class LegalDetailsTest {
    private val ok = """"available":true,"name":"Voorbeeld B.V.","kvk":"00000000","address":["Voorbeeldstraat 1"],"email":"info@example.invalid""""

    @Test
    fun acceptsAValidResponse() {
        val details = LegalDetails("Voorbeeld B.V.", listOf("Voorbeeldstraat 1"), "00000000", null, "info@example.invalid")
        assertEquals(details, LegalDetails.parse("{$ok}"))
        assertEquals(details, LegalDetails.parse("""{$ok,"extra":"x"}"""))
        assertEquals("mailto:info@example.invalid", details.mailto)
    }

    @Test
    fun refusesUnavailableOrMalformedResponses() {
        for (body in listOf(
            """{"available":false}""", """{"available":"true","name":"x"}""", """{"available":true}""", """{"available":true,"name":""}""",
            """{"available":true,"name":"x","kvk":1}""", """{"available":true,"name":"x","address":"Voorbeeldstraat 1"}""",
            """{"available":true,"name":"x","address":["1","2","3","4","5","6","7"]}""", "null", "<html>", "",
        )) assertNull(body, LegalDetails.parse(body))
    }

    @Test
    fun linksPlainAddressesOnly() {
        for (email in listOf("javascript:alert(1)", "a b@example.invalid", "a@example.invalid?bcc=b@example.invalid")) {
            assertNull(email, LegalDetails("x", emptyList(), null, null, email).mailto)
        }
    }
}
