package nl.redjeplant.core

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import nl.redjeplant.core.userdb.PulledRecord
import nl.redjeplant.core.userdb.Rows
import nl.redjeplant.core.userdb.UserRepo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Rows from other devices are checked before they are stored. Mirrors apps/web/test/userdb-rows.test.ts. */
class SyncedRowsTest {
    private val vectors = Shared.json("conformance/sync/rows.json").jsonObject
    private val accepted = vectors.getValue("accepted").jsonArray.map { it.jsonObject }

    private fun JsonObject.text(name: String) = getValue(name).jsonPrimitive.content

    @Test
    fun `the shared rows are accepted, and fit in the database`() {
        TestUserDb.open().use { db ->
            val repo = UserRepo.open(db)
            repo.sync.apply(accepted.mapIndexed { i, row -> PulledRecord("$i", 1, row.toString()) }, "test", 1)
            assertEquals(listOf("Fikkie"), repo.listPlants().map { it.nickname })
        }
        for (a in accepted) assertEquals(a.text("table"), emptySet<String>(), Rows.row(a.text("table"), a.getValue("row").jsonObject)!!.extra.keys)
    }

    @Test
    fun `a row with one wrong value is refused`() {
        val refused = vectors.getValue("refused").jsonArray.map { it.jsonObject }
        assertTrue(refused.size > 40)
        for (r in refused) {
            val a = accepted[r.getValue("of").jsonPrimitive.int]
            val row = JsonObject(a.getValue("row").jsonObject + (r.text("column") to r.getValue("value")))
            assertNull(r.text("name"), Rows.row(a.text("table"), row))
        }
    }
}
