package nl.redjeplant.core

import androidx.sqlite.SQLiteConnection
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import nl.redjeplant.core.plantdb.PlantDb
import nl.redjeplant.core.plantdb.PlantDbManifest
import nl.redjeplant.core.plantdb.PlantDbUpdates
import nl.redjeplant.core.plantdb.PlantDbUpdates.Outcome
import nl.redjeplant.core.plantdb.PlantDbVerificationException
import nl.redjeplant.core.plantdb.PlantDbVerifier
import nl.redjeplant.core.plantdb.requireFits
import org.bouncycastle.crypto.generators.MLDSAKeyPairGenerator
import org.bouncycastle.crypto.params.MLDSAKeyGenerationParameters
import org.bouncycastle.crypto.params.MLDSAParameters
import org.bouncycastle.crypto.signers.MLDSASigner
import org.bouncycastle.crypto.util.SubjectPublicKeyInfoFactory
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

class PlantDbUpdatesTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val keys = MLDSAKeyPairGenerator().apply { init(MLDSAKeyGenerationParameters(SecureRandom(), MLDSAParameters.ml_dsa_65)) }.generateKeyPair()
    private val pem = Base64.getMimeEncoder().encodeToString(SubjectPublicKeyInfoFactory.createSubjectPublicKeyInfo(keys.public).encoded)
        .let { "-----BEGIN PUBLIC KEY-----\n$it\n-----END PUBLIC KEY-----\n" }
    private val dir by lazy { File(temp.root, "updates") }
    private val updates by lazy { PlantDbUpdates(dir, PlantDbVerifier(pem)) }
    private val bundled = PlantDbManifest("3", "2026.12.24", 412, "plant.db", 1, "0")

    /** What the site serves. */
    private val site = mutableMapOf<String, ByteArray>()
    private val asked = mutableListOf<String>()
    private val source = PlantDbUpdates.Source { path, block ->
        asked += path
        block((site[path] ?: throw IOException("404")).inputStream())
    }

    private fun publish(version: String, db: ByteArray = "data of $version".toByteArray(), schema: String = PlantDbUpdates.SCHEMA): String {
        val sha = MessageDigest.getInstance("SHA-384").digest(db).joinToString("") { "%02x".format(it) }
        val json = """{"schema_version": "$schema", "data_version": "$version", "species_count": 1, "file": "plant.db", "size": ${db.size}, "sha384": "$sha"}"""
            .toByteArray()
        val signer = MLDSASigner().apply { init(true, keys.private); update(json, 0, json.size) }
        site["/data/plant-db/signed/manifest.json"] = json
        site["/data/plant-db/signed/manifest.sig"] = signer.generateSignature()
        site["/data/plant-db/$sha.db"] = db
        return "/data/plant-db/$sha.db"
    }

    private fun download(current: PlantDbManifest = bundled, accept: (File) -> Unit = {}) = updates.download(current, source) { _, f -> accept(f) }

    @Test
    fun aNewerReleaseIsUsedFromTheNextStart() {
        publish("2026.12.25")
        assertNull(updates.newest(bundled))
        assertEquals(Outcome.UPDATED, download())
        val found = updates.newest(bundled)!!
        assertEquals("2026.12.25", found.manifest.dataVersion)
        assertArrayEquals("data of 2026.12.25".toByteArray(), found.file.readBytes())
        // It is not downloaded again before that start, nor after it.
        asked.clear()
        assertEquals(Outcome.UP_TO_DATE, download())
        assertEquals(Outcome.UP_TO_DATE, download(found.manifest))
        assertTrue(asked.none { it.endsWith(".db") })
    }

    @Test
    fun aNewerDownloadReplacesTheOneBefore() {
        publish("2026.12.25")
        download()
        publish("2026.12.26")
        assertEquals(Outcome.UPDATED, download())
        assertEquals("2026.12.26", updates.newest(bundled)!!.manifest.dataVersion)
        assertEquals(listOf("2026.12.26"), dir.list()!!.toList())
    }

    @Test
    fun anOlderOrTheSameReleaseIsNotTaken() {
        for (version in listOf("2026.12.23", "2026.12.24")) {
            publish(version)
            assertEquals(Outcome.UP_TO_DATE, download())
        }
        assertNull(updates.newest(bundled))
    }

    @Test
    fun anAppWithNewerDataOfItsOwnDropsTheDownload() {
        publish("2026.12.25")
        download()
        assertNull(updates.newest(bundled.copy(dataVersion = "2026.12.25")))
        assertEquals(0, dir.list()!!.size)
    }

    @Test
    fun aReleaseWithAnotherSchemaIsNotTaken() {
        publish("2026.12.25", schema = "999")
        assertEquals(Outcome.OTHER_SCHEMA, download())
        assertTrue(asked.none { it.endsWith(".db") })
        // A download from before an app update that expects another schema is dropped too.
        publish("2026.12.25")
        download()
        assertNull(PlantDbUpdates(dir, PlantDbVerifier(pem), schema = "999").newest(bundled))
    }

    @Test
    fun aReleaseWithoutAValidSignatureIsNotTaken() {
        publish("2026.12.25")
        val path = "/data/plant-db/signed/manifest.json"
        site[path] = site.getValue(path).decodeToString().replace("2026.12.25", "2026.12.26").toByteArray()
        assertThrows(PlantDbVerificationException::class.java) { download() }
        assertNull(updates.newest(bundled))
    }

    @Test
    fun aBrokenDownloadLeavesNothingBehindAndIsTriedAgain() {
        val path = publish("2026.12.25")
        val db = site.getValue(path)
        site[path] = db.copyOf(5) // The connection broke off.
        assertThrows(PlantDbVerificationException::class.java) { download() }
        site[path] = db.copyOf().also { it[3] = 0 }
        assertThrows(PlantDbVerificationException::class.java) { download() }
        site[path] = db + 1
        assertThrows(IOException::class.java) { download() }
        site.remove(path)
        assertThrows(IOException::class.java) { download() }
        assertEquals(0, dir.list()!!.size)
        site[path] = db
        assertEquals(Outcome.UPDATED, download())
    }

    @Test
    fun aDamagedDownloadIsDroppedAtTheStart() {
        publish("2026.12.25")
        download()
        File(dir, "2026.12.25/plant.db").appendText("x")
        assertNull(updates.newest(bundled))
        assertFalse(File(dir, "2026.12.25").exists())
        assertEquals(Outcome.UPDATED, download())
    }

    @Test
    fun aDownloadThatWasCutOffBeforeItWasAcceptedIsNotUsed() {
        publish("2026.12.25")
        download()
        assertTrue(File(dir, "2026.12.25").renameTo(File(dir, "new")))
        assertNull(updates.newest(bundled))
        assertEquals(0, dir.list()!!.size)
    }

    @Test
    fun aReleaseThatDoesNotFitTheAppIsDownloadedOnce() {
        publish("2026.12.25")
        assertEquals(Outcome.REFUSED, download { error("does not fit") })
        asked.clear()
        assertEquals(Outcome.REFUSED, download())
        assertTrue(asked.none { it.endsWith(".db") })
        assertNull(updates.newest(bundled))
        publish("2026.12.26")
        assertEquals(Outcome.UPDATED, download())
    }

    @Test
    fun theDatabaseMustFitTheApp() {
        val manifest = bundled.copy(schemaVersion = "5", dataVersion = "2026.12.25")
        fun problem(recognised: List<String>, manifest: PlantDbManifest, change: (SQLiteConnection) -> Unit = {}) =
            BundledSQLiteDriver().open(":memory:").use { db ->
                Shared.file("plant-db/schema.sql").readText().lines().joinToString("\n") { it.substringBefore("--") }
                    .split(";").filter { it.isNotBlank() }.forEach { db.execSQL(it) }
                db.execSQL("INSERT INTO db_meta VALUES ('schema_version', '5'), ('data_version', '2026.12.25')")
                db.execSQL("INSERT INTO species VALUES ('00000000-0000-5000-8000-000000000001', 'Dracaena trifasciata', NULL, NULL, NULL)")
                db.execSQL("INSERT INTO species_name VALUES ('00000000-0000-5000-8000-000000000001', 'la', 'Dracaena trifasciata', 1)")
                db.execSQL("INSERT INTO species_name VALUES ('00000000-0000-5000-8000-000000000001', 'la', 'Sansevieria trifasciata', 0)")
                db.execSQL("INSERT INTO check_text VALUES ('nl', 'a', 'b'), ('en', 'a', 'b'), ('fr', 'a', 'b'), ('de', 'a', 'b')")
                change(db)
                runCatching { PlantDb(db).requireFits(manifest, recognised) }.exceptionOrNull()?.message
            }
        assertNull(problem(listOf("Dracaena trifasciata"), manifest))
        assertNull("a former name counts", problem(listOf("Sansevieria trifasciata"), manifest))
        assertEquals("1 plants of the recognition model are missing", problem(listOf("Dracaena trifasciata", "Monstera deliciosa"), manifest))
        assertEquals("not the database of the manifest", problem(emptyList(), manifest.copy(dataVersion = "2026.12.26")))
        assertEquals("no plant check texts in en", problem(emptyList(), manifest) { it.execSQL("DELETE FROM check_text WHERE lang = 'en'") })
    }
}
