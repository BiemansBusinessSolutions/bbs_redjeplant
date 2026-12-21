package nl.redjeplant.core

import nl.redjeplant.core.plantdb.PlantDbVerificationException
import nl.redjeplant.core.plantdb.PlantDbVerifier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assume.assumeTrue
import org.junit.Test

/** ML-DSA-65 verification against a real signed release (manifest of plant-db-2026.12.18) and the repo's public key. */
class PlantDbReleaseTest {
    private val verifier = PlantDbVerifier(Shared.file("plant-db/keys/plant-db-mldsa65.pub.pem").readText())
    private fun resource(name: String) = javaClass.getResourceAsStream("/plant-db-release/$name")!!.readBytes()

    @Test
    fun verifiesASignedManifest() {
        val manifest = verifier.verifyManifest(resource("manifest.json"), resource("manifest.sig"))
        assertEquals("2026.12.18", manifest.dataVersion)
        assertEquals(282, manifest.speciesCount)
    }

    @Test
    fun rejectsAChangedManifest() {
        val json = resource("manifest.json").toString(Charsets.UTF_8).replace("\"species_count\": 282", "\"species_count\": 283")
        assertThrows(PlantDbVerificationException::class.java) { verifier.verifyManifest(json.toByteArray(), resource("manifest.sig")) }
    }

    @Test
    fun rejectsAChangedSignature() {
        val sig = resource("manifest.sig").also { it[100] = (it[100].toInt() xor 1).toByte() }
        assertThrows(PlantDbVerificationException::class.java) { verifier.verifyManifest(resource("manifest.json"), sig) }
    }

    @Test
    fun rejectsADatabaseThatDoesNotMatch() {
        val manifest = verifier.verifyManifest(resource("manifest.json"), resource("manifest.sig"))
        assertThrows(PlantDbVerificationException::class.java) { verifier.verifyDatabase(manifest, ByteArray(10).inputStream()) }
    }

    /** The release bundled into the app (scripts/fetch-plant-db.sh) verifies end to end. */
    @Test
    fun bundledReleaseVerifies() {
        val dir = Shared.plantDbDir
        if (Shared.requirePlantDb) check(dir != null) { "the bundled plant DB is missing; run scripts/fetch-plant-db.sh" }
        assumeTrue(dir != null)
        val manifest = verifier.verifyManifest(dir!!.resolve("manifest.json").readBytes(), dir.resolve("manifest.sig").readBytes())
        dir.resolve("plant.db").inputStream().use { verifier.verifyDatabase(manifest, it) }
    }
}
