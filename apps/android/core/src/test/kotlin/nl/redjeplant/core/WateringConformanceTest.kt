package nl.redjeplant.core

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.int
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import nl.redjeplant.core.care.Reminders
import nl.redjeplant.core.care.RhythmOffer
import nl.redjeplant.core.care.Watering
import nl.redjeplant.core.plantdb.CareProfile
import nl.redjeplant.core.userdb.CareEventRow
import nl.redjeplant.core.userdb.PlantLook
import nl.redjeplant.core.userdb.PlantRow
import nl.redjeplant.core.userdb.ReminderKind
import nl.redjeplant.core.userdb.ReminderRow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** shared/conformance/watering: the same rhythm, amount, due date and offer as on the web. */
class WateringConformanceTest {
    private val vectors = Shared.json("conformance/watering/watering.json").jsonObject

    private fun each(name: String, check: (JsonObject) -> Unit) {
        val cases = vectors.getValue(name).jsonArray
        assertTrue(cases.isNotEmpty())
        cases.forEach { check(it.jsonObject) }
    }

    private fun JsonObject.text(key: String) = getValue(key).jsonPrimitive.contentOrNull
    private fun JsonObject.int(key: String) = getValue(key).jsonPrimitive.intOrNull

    @Test
    fun rhythm() = each("rhythm") { v ->
        val rhythm = Watering.suggest(v.text("water_need")!!, PlantLook(heightCm = v.int("height_cm"), potDiameterCm = v.int("pot_diameter_cm"), light = v.text("light")))
        assertEquals("$v", v.int("days"), rhythm.days)
        assertEquals("$v", v.text("size")?.let { it == "large" }, rhythm.large)
    }

    @Test
    fun tooDark() = each("too_dark") { v ->
        assertEquals("$v", v.getValue("too_dark").jsonPrimitive.boolean, Watering.tooDark(v.text("needs")!!, v.text("stands")))
    }

    @Test
    fun amount() = each("amount") { v ->
        val care = CareProfile(
            waterNeed = "medium", soilMoisture = v.text("soil_moisture")!!, light = "shade", tempMinC = null, tempMaxC = null, humidity = "medium",
            repotIntervalMonths = 12, fertilizeWeeks = null, toxicityPets = "none", toxicityChildren = "none",
            category = v.text("category")!!, hardiness = "tender", difficulty = "easy", confidence = "high",
        )
        assertEquals("$v", v.int("ml"), Watering.amount(v.text("name")!!, v.text("family"), care, v.int("pot_diameter_cm")))
    }

    @Test
    fun due() = each("due") { v ->
        assertEquals("$v", v.text("due"), Watering.due(v.text("last_watered_at"), v.text("last_wet_at"), v.int("interval_days")!!)?.toString())
    }

    @Test
    fun offer() = each("offer") { v ->
        val events = v.getValue("events").jsonArray.map { it.jsonObject }.map { CareEventRow("e", "p", it.text("type")!!, it.text("occurred_at")!!, null) }
        val expected = (v["offer"] as? JsonObject)?.let { RhythmOffer(it.text("kind") == "longer", it.getValue("days").jsonPrimitive.int) }
        assertEquals(v.text("name"), expected, Watering.offer(events, v.int("interval_days")!!, v.text("since")))
    }

    @Test
    fun anotherSpecies() = each("species_change") { v ->
        fun care(key: String) = (v[key] as? JsonObject)?.let {
            CareProfile(
                waterNeed = it.text("water_need")!!, soilMoisture = "even", light = "shade", tempMinC = null, tempMaxC = null, humidity = "medium",
                repotIntervalMonths = it.int("repot_interval_months")!!, fertilizeWeeks = it.int("fertilize_weeks"), toxicityPets = "none", toxicityChildren = "none",
                category = "foliage", hardiness = "tender", difficulty = "easy", confidence = "high",
            )
        }
        fun days(key: String) = v.getValue(key).jsonObject.map { (kind, days) -> ReminderKind.valueOf(kind) to days.jsonPrimitive.int }.toMap()
        val plant = PlantRow("p", null, null, null, "", null, null, null, PlantLook(light = v.text("light_was")), waterIntervalDays = v.int("water_interval_days"))
        val reminders = days("reminders").map { (kind, days) -> ReminderRow("r", "p", kind, days, LocalDate.EPOCH) }
        assertEquals(v.text("name"), days("after"), Reminders.afterSpecies(plant, care("was"), reminders, care("now"), PlantLook(light = v.text("light"))))
    }
}
