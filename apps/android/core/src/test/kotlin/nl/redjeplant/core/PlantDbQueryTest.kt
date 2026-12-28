package nl.redjeplant.core

import androidx.sqlite.SQLiteConnection
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.driver.bundled.SQLITE_OPEN_READONLY
import nl.redjeplant.core.plantdb.AboutSection
import nl.redjeplant.core.plantdb.Lang
import nl.redjeplant.core.plantdb.PlantDb
import nl.redjeplant.core.plantdb.SpeciesFilter
import nl.redjeplant.core.plantdb.SpeciesImage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Queries on the real bundled plant DB: FTS5 with the trigram tokenizer must work in the bundled SQLite. */
class PlantDbQueryTest {
    private fun <T> withDb(block: (PlantDb) -> T): T {
        val dir = Shared.plantDbDir
        if (Shared.requirePlantDb) check(dir != null) { "the bundled plant DB is missing; run scripts/fetch-plant-db.sh" }
        assumeTrue(dir != null)
        val conn: SQLiteConnection = BundledSQLiteDriver().open(dir!!.resolve("plant.db").path, SQLITE_OPEN_READONLY)
        return conn.use { block(PlantDb(it)) }
    }

    @Test
    fun searchFindsDutchAndScientificNames() = withDb { db ->
        val hits = db.search("monstera", Lang.nl)
        assertTrue(hits.isNotEmpty())
        assertTrue(hits.first().scientificName.startsWith("Monstera"))
        val accent = db.search("  MONSTÉRA ", Lang.nl)
        assertEquals(hits.map { it.id }, accent.map { it.id })
        assertTrue(db.search("vrouwentong", Lang.nl).isNotEmpty())
        assertTrue(db.search("\"); DROP", Lang.nl).isEmpty())
        assertTrue(db.search("mo", Lang.nl).isNotEmpty())
        assertTrue(db.search("", Lang.nl).isEmpty())
    }

    @Test
    fun speciesHasCareAndNames() = withDb { db ->
        val id = db.search("monstera", Lang.nl).first().id
        val s = db.species(id, Lang.nl)!!
        assertNotNull(s.care)
        assertTrue(s.names.getValue("la").isNotEmpty() || s.scientificName.isNotEmpty())
        assertTrue(s.sources.isNotEmpty())
        assertNull(db.species("00000000-0000-5000-8000-000000000000", Lang.nl))
        assertTrue(db.meta().getValue("schema_version").toInt() >= 2) // the app reads 2 and everything added since
    }

    @Test
    fun browsesAndFilters() = withDb { db ->
        val all = db.browse(Lang.nl)
        assertTrue(all.size > 200)
        val safe = db.browse(Lang.nl, setOf(SpeciesFilter.petsafe, SpeciesFilter.indoor))
        assertTrue(safe.isNotEmpty() && safe.size < all.size)
        for (hit in safe) assertEquals("none", db.species(hit.id, Lang.nl)!!.care!!.toxicityPets)
        assertTrue(db.search("monstera", Lang.nl, setOf(SpeciesFilter.petsafe)).isEmpty())
    }

    @Test
    fun photosHaveTheReferencePhotoFirst() = withDb { db ->
        val images = db.species(db.search("gatenplant", Lang.nl).first().id, Lang.nl)!!.images
        assertTrue(images.first().url.startsWith("/data/plant-images/"))
        assertTrue(images.drop(1).all { it.url.startsWith("/data/gallery/") })
        assertTrue(images.all { it.licenceUrl != null })
    }

    @Test
    fun descriptionsAreOptional() {
        BundledSQLiteDriver().open(":memory:").use { conn ->
            for (sql in listOf(
                "CREATE TABLE species (id TEXT, scientific_name TEXT, family TEXT)",
                "CREATE TABLE species_name (species_id TEXT, lang TEXT, name TEXT, is_primary INTEGER)",
                "CREATE TABLE care_profile (species_id TEXT, water_need TEXT, soil_moisture TEXT, light TEXT, temp_min_c INTEGER, temp_max_c INTEGER, humidity TEXT, " +
                    "repot_interval_months INTEGER, fertilize_weeks INTEGER, toxicity_pets TEXT, toxicity_children TEXT, category TEXT, hardiness TEXT, difficulty TEXT, confidence TEXT)",
                "CREATE TABLE provenance (entity_id TEXT, field TEXT, source TEXT, licence TEXT, retrieved_on TEXT, url TEXT)",
                "INSERT INTO species VALUES ('s1', 'Monstera deliciosa', 'Araceae')",
            )) conn.prepare(sql).use { it.step() }
            assertTrue(PlantDb(conn).species("s1", Lang.nl)!!.about.isEmpty())
            conn.prepare("CREATE TABLE species_text (species_id TEXT, lang TEXT, section TEXT, text TEXT)").use { it.step() }
            conn.prepare("INSERT INTO species_text VALUES ('s1', 'nl', 'name', 'Naam'), ('s1', 'nl', 'about', 'Over'), ('s1', 'en', 'wild', 'Wild')").use { it.step() }
            assertEquals(listOf(AboutSection.About to "Over", AboutSection.Name to "Naam"), PlantDb(conn).species("s1", Lang.nl)!!.about.toList())
        }
    }

    @Test
    fun creditsNameThePhotographer() {
        fun image(attribution: String, licence: String = "CC-BY-SA-4.0") = SpeciesImage("i", "", "", 1, 1, licence, attribution, "")
        assertEquals("A. Gardener", image("(c) A. Gardener, some rights reserved (CC BY-SA)").author)
        assertNull(image("no rights reserved, uploaded by A. Gardener").author)
        assertEquals("CC BY-SA 4.0", image("").licenceName)
        assertEquals("CC0 1.0", image("", "CC0-1.0").licenceName)
    }
}
