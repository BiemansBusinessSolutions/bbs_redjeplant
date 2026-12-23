package nl.redjeplant.core

import androidx.sqlite.SQLiteConnection
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.driver.bundled.SQLITE_OPEN_READONLY
import nl.redjeplant.core.plantdb.Lang
import nl.redjeplant.core.plantdb.PlantDb
import nl.redjeplant.core.plantdb.SpeciesFilter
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
}
