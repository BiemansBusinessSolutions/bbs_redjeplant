package nl.redjeplant.core

import androidx.sqlite.SQLiteConnection
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import nl.redjeplant.core.check.CheckPlant
import nl.redjeplant.core.check.CheckTexts
import nl.redjeplant.core.check.Choice
import nl.redjeplant.core.check.ResultKind
import nl.redjeplant.core.check.Season
import nl.redjeplant.core.check.Step
import nl.redjeplant.core.check.checkPlant
import nl.redjeplant.core.check.checkStep
import nl.redjeplant.core.check.symptomsOf
import nl.redjeplant.core.plantdb.Lang
import nl.redjeplant.core.plantdb.PlantDb
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** Walks a small check in a database made from the shared schema. */
class PlantCheckTest {
    private val maple = "00000000-0000-5000-8000-000000000001"

    private fun <T> withDb(vararg sql: String, block: (PlantDb) -> T): T {
        val conn: SQLiteConnection = BundledSQLiteDriver().open(":memory:")
        return conn.use {
            sql.forEach(conn::execSQL)
            block(PlantDb(conn))
        }
    }

    /** The tables of shared/plant-db/schema.sql that the check reads. */
    private fun tables(): Array<String> {
        val schema = Shared.file("plant-db/schema.sql").readText().lines().joinToString("\n") { it.substringBefore("--") }
        return listOf("species", "species_check", "check_question", "check_node", "check_route")
            .map { Regex("CREATE TABLE $it \\(.*?;", RegexOption.DOT_MATCHES_ALL).find(schema)!!.value }.toTypedArray()
    }

    private fun <T> withCheck(block: (PlantDb, CheckPlant) -> T): T = withDb(
        *tables(),
        "INSERT INTO species (id, scientific_name) VALUES ('$maple', 'Acer palmatum')",
        "INSERT INTO species_check VALUES ('$maple', 'shrub', 'loses_leaves', 'outdoor', 'Japanse esdoorn', 'Japanese maple', 'ton érable du Japon', 'dein Japanischer Ahorn', 7)",
        """INSERT INTO check_question VALUES ('soil', '["wet","moist","dry","unknown"]')""",
        """INSERT INTO check_node VALUES (1, '["soil",2,null,3,4]'), (2, '["one","too_wet"]'), (3, '["two","too_dry","too_hot"]'),
           (4, '["feel_soil_first"]'), (5, '["normal",1]')""",
        "INSERT INTO check_route VALUES (7, 'growing', 'other', 1), (7, 'growing', 'yellow_leaves', 1), (7, 'winter', 'leaf_drop', 5)",
    ) { db -> block(db, db.checkPlant(maple, Lang.nl)!!) }

    @Test
    fun followsTheAnswers() = withCheck { db, plant ->
        assertEquals(listOf(Choice("yellow_leaves", 1), Choice("other", 1)), db.symptomsOf(plant, Season.growing))
        // An answer without a step is not offered.
        assertEquals(Step.Question("soil", listOf(Choice("wet", 2), Choice("dry", 3), Choice("unknown", 4))), db.checkStep(1))
        assertEquals(Step.Result(ResultKind.one, listOf("too_wet")), db.checkStep(2))
        assertEquals(Step.Result(ResultKind.two, listOf("too_dry", "too_hot")), db.checkStep(3))
        assertEquals(Step.Result(ResultKind.feel_soil_first, emptyList()), db.checkStep(4))
        assertEquals(Step.Result(ResultKind.normal, emptyList(), next = 1), db.checkStep(db.symptomsOf(plant, Season.winter).single().node))
    }

    @Test
    fun takesTheTextThatFitsThePlant() = withCheck { db, plant ->
        val texts = CheckTexts(mapOf("a" to "x {plant}", "a@outdoor" to "y {plant}", "a@Acer" to "z {plant}", "b" to "b", "b@indoor" to "c"))
        assertEquals("z Japanse esdoorn", texts.of("a", plant))
        assertEquals("z Japanese maple", texts.of("a", db.checkPlant(maple, Lang.en)!!))
        assertEquals("b", texts.of("b", plant))
        assertNull(texts.of("c", plant))
    }

    @Test
    fun everyResultHasItsWords() = withCheck { _, plant ->
        for (lang in Lang.entries) {
            val texts = CheckTexts.parse(Shared.file("i18n/checks.$lang.json").readText())
            for (kind in ResultKind.entries - ResultKind.one) assertTrue("$kind", !texts.of("result.$kind.title", plant).isNullOrEmpty())
            assertTrue(texts.of("cause.too_wet.likely", plant)!!.contains(plant.name))
        }
    }

    @Test
    fun hasNoCheckForAnUnknownPlantOrInAnOlderDatabase() {
        withCheck { db, _ -> assertNull(db.checkPlant("nothing", Lang.nl)) }
        withDb(tables().first()) { assertNull(it.checkPlant(maple, Lang.nl)) }
    }

    @Test
    fun usesTheScientificNameWhenTheDatabaseIsFromBeforeALanguage() = withDb(
        *tables().map { it.replace(Regex("""name_(fr|de)\s+TEXT NOT NULL,"""), "") }.toTypedArray(),
        "INSERT INTO species (id, scientific_name) VALUES ('$maple', 'Acer palmatum')",
        "INSERT INTO species_check VALUES ('$maple', 'shrub', 'loses_leaves', 'outdoor', 'Japanse esdoorn', 'Japanese maple', 7)",
    ) { db ->
        assertEquals("Acer palmatum", db.checkPlant(maple, Lang.de)!!.name)
        assertEquals("Japanese maple", db.checkPlant(maple, Lang.en)!!.name)
    }

    @Test
    fun knowsTheSeasons() = assertEquals(
        listOf(Season.winter, Season.growing, Season.growing, Season.autumn, Season.autumn, Season.winter),
        listOf("2026-03-31", "2026-04-01", "2026-09-30", "2026-10-01", "2026-11-30", "2026-12-01").map { Season.of(LocalDate.parse(it)) },
    )
}
