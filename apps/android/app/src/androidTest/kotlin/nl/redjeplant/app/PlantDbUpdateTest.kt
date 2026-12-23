package nl.redjeplant.app

import android.content.Context
import android.content.ContextWrapper
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import nl.redjeplant.app.data.CheckTextStore
import nl.redjeplant.app.data.PlantDbStore
import nl.redjeplant.app.data.PlantDbUpdater
import nl.redjeplant.core.plantdb.Lang
import nl.redjeplant.core.plantdb.PlantDbUpdates
import nl.redjeplant.core.plantdb.PlantDbUpdates.Outcome
import org.bouncycastle.crypto.generators.MLDSAKeyPairGenerator
import org.bouncycastle.crypto.params.MLDSAKeyGenerationParameters
import org.bouncycastle.crypto.params.MLDSAParameters
import org.bouncycastle.crypto.signers.MLDSASigner
import org.bouncycastle.crypto.util.SubjectPublicKeyInfoFactory
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

/** Newer plant data with a changed advice text arrives, and the app uses both from its next start. */
@RunWith(AndroidJUnit4::class)
class PlantDbUpdateTest {
    private val app = ApplicationProvider.getApplicationContext<RedJePlantApp>()

    /** Its own storage, so the app itself keeps its plant data. */
    private val folder = File(app.cacheDir, "update-test").apply { deleteRecursively(); mkdirs() }
    private val context: Context = object : ContextWrapper(app) {
        override fun getNoBackupFilesDir() = folder
    }

    @After
    fun cleanUp() {
        folder.deleteRecursively()
    }

    @Test
    fun newPlantDataIsUsedFromTheNextStart() = runBlocking {
        val keys = MLDSAKeyPairGenerator().apply { init(MLDSAKeyGenerationParameters(SecureRandom(), MLDSAParameters.ml_dsa_65)) }.generateKeyPair()
        val key = "-----BEGIN PUBLIC KEY-----\n" +
            Base64.getMimeEncoder().encodeToString(SubjectPublicKeyInfoFactory.createSubjectPublicKeyInfo(keys.public).encoded) +
            "\n-----END PUBLIC KEY-----\n"
        val db = newerData()
        val sha = MessageDigest.getInstance("SHA-384").digest(db).joinToString("") { "%02x".format(it) }
        val manifest = """{"schema_version": "${PlantDbUpdates.SCHEMA}", "data_version": "2099.01.01", "species_count": 412,
            "file": "plant.db", "size": ${db.size}, "sha384": "$sha"}""".toByteArray()
        val signature = MLDSASigner().apply { init(true, keys.private); update(manifest, 0, manifest.size) }.generateSignature()
        val site = mapOf(
            "/data/plant-db/signed/manifest.json" to manifest, "/data/plant-db/signed/manifest.sig" to signature, "/data/plant-db/$sha.db" to db,
        )
        val source = PlantDbUpdates.Source { path, block -> block((site[path] ?: throw IOException(path)).inputStream()) }

        val before = PlantDbStore(context, key)
        val old = before.manifest().dataVersion
        assertEquals(Outcome.UPDATED, PlantDbUpdater(context, before, app.identifier, source).check())
        assertEquals("the open data stays", old, before.manifest().dataVersion)

        val after = PlantDbStore(context, key)
        assertEquals("2099.01.01", after.manifest().dataVersion)
        assertEquals("Better advice", CheckTextStore(context, after).texts(Lang.en).of("cause.too_wet.steps", null))
        assertEquals(1, after.use { it.search("monstera deliciosa", Lang.en).count { hit -> hit.scientificName == "Monstera deliciosa" } })
        assertEquals(Outcome.UP_TO_DATE, PlantDbUpdater(context, after, app.identifier, source).check())
    }

    /** The app's own plant data as a newer release. */
    private fun newerData(): ByteArray {
        val file = File(folder, "newer.db")
        app.assets.open("plant-db/plant.db").use { input -> file.outputStream().use { input.copyTo(it) } }
        BundledSQLiteDriver().open(file.path).use { db ->
            db.execSQL("UPDATE db_meta SET value = '2099.01.01' WHERE key = 'data_version'")
            db.execSQL("UPDATE db_meta SET value = '${PlantDbUpdates.SCHEMA}' WHERE key = 'schema_version'")
            // The app's own release can be from before the texts were in the data.
            db.execSQL("CREATE TABLE IF NOT EXISTS check_text (lang TEXT NOT NULL, key TEXT NOT NULL, text TEXT NOT NULL, PRIMARY KEY (lang, key))")
            for (lang in Lang.entries) db.execSQL("INSERT OR REPLACE INTO check_text VALUES ('${lang.name}', 'cause.too_wet.steps', 'Better advice')")
        }
        return file.readBytes()
    }
}
