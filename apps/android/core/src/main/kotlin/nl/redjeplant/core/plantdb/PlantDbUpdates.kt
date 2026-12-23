package nl.redjeplant.core.plantdb

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/** A plant DB that was downloaded, checked and put in place. */
class DownloadedPlantDb(val manifest: PlantDbManifest, val file: File)

/**
 * Plant-DB releases that came after the app itself (ADR 0021). Each is a folder in [dir], named after its data version,
 * that gets its name only when everything in it has been checked. A new release is used from the next start of the app,
 * so the data never changes under an open screen.
 */
class PlantDbUpdates(private val dir: File, private val verifier: PlantDbVerifier, private val schema: String = SCHEMA) {
    /** Hands over a file of the site, by its path. An answer other than the file itself is an [IOException]. */
    fun interface Source {
        fun read(path: String, block: (InputStream) -> Unit)
    }

    enum class Outcome { UP_TO_DATE, UPDATED, OTHER_SCHEMA, REFUSED }

    /**
     * The newest download that is newer than the [bundled] release, checked again, or null. Everything else is deleted, so
     * only call this before a download is opened.
     */
    fun newest(bundled: PlantDbManifest): DownloadedPlantDb? {
        val folders = dir.listFiles { f -> f.isDirectory }.orEmpty().sortedByDescending { it.name }
        val found = folders.firstNotNullOfOrNull { folder ->
            runCatching { check(folder) }.getOrNull()
                ?.takeIf { it.manifest.dataVersion == folder.name && usable(it.manifest) && it.manifest.dataVersion > bundled.dataVersion }
        }
        folders.filter { it != found?.file?.parentFile }.forEach { it.deleteRecursively() }
        return found
    }

    /**
     * Downloads the release on the site if it is newer than [current]. [accept] gets the checked file and throws when the app
     * can't work with it; that release is then not downloaded again. Without a connection this throws an [IOException].
     */
    fun download(current: PlantDbManifest, source: Source, accept: (PlantDbManifest, File) -> Unit): Outcome {
        val json = source.small("$PATH/signed/manifest.json")
        val signature = source.small("$PATH/signed/manifest.sig")
        val manifest = verifier.verifyManifest(json, signature)
        // An older release has a valid signature too, so the version decides.
        if (manifest.dataVersion <= current.dataVersion || File(dir, manifest.dataVersion).isDirectory) return Outcome.UP_TO_DATE
        if (!usable(manifest)) return Outcome.OTHER_SCHEMA
        val refused = File(dir, "refused")
        if (refused.isFile && refused.readText() == manifest.sha384) return Outcome.REFUSED

        val tmp = File(dir, TMP).apply { deleteRecursively() }
        if (!tmp.mkdirs()) throw IOException("could not make $tmp")
        try {
            File(tmp, "manifest.json").writeBytes(json)
            File(tmp, "manifest.sig").writeBytes(signature)
            val db = File(tmp, DB)
            source.read("$PATH/${manifest.sha384}.db") { input -> db.outputStream().use { input.copyAtMost(it, manifest.size) } }
            db.inputStream().use { verifier.verifyDatabase(manifest, it) }
            try {
                accept(manifest, db)
            } catch (_: Exception) {
                refused.writeText(manifest.sha384)
                return Outcome.REFUSED
            }
            if (!tmp.renameTo(File(dir, manifest.dataVersion))) throw IOException("could not move the plant DB into place")
            return Outcome.UPDATED
        } finally {
            tmp.deleteRecursively()
        }
    }

    private fun check(folder: File): DownloadedPlantDb {
        val manifest = verifier.verifyManifest(File(folder, "manifest.json").readBytes(), File(folder, "manifest.sig").readBytes())
        val db = File(folder, DB)
        db.inputStream().use { verifier.verifyDatabase(manifest, it) }
        return DownloadedPlantDb(manifest, db)
    }

    private fun usable(manifest: PlantDbManifest) = manifest.schemaVersion == schema && VERSION.matches(manifest.dataVersion)

    companion object {
        /** The schema_version (data/pipeline/build.py) this app was made for. Raise it together with the code that reads the new schema. */
        const val SCHEMA = "5"
        private const val PATH = "/data/plant-db"
        private const val DB = "plant.db"
        private const val TMP = "new"
        private const val MAX_MANIFEST = 64 * 1024L
        private val VERSION = Regex("""\d{4}\.\d{2}\.\d{2}""")

        private fun Source.small(path: String) = ByteArrayOutputStream().also { out -> read(path) { it.copyAtMost(out, MAX_MANIFEST) } }.toByteArray()

        private fun InputStream.copyAtMost(out: OutputStream, max: Long) {
            val buffer = ByteArray(64 * 1024)
            var size = 0L
            while (true) {
                val read = read(buffer)
                if (read < 0) return
                size += read
                if (size > max) throw IOException("the file is larger than $max bytes")
                out.write(buffer, 0, read)
            }
        }
    }
}

/**
 * Throws when a downloaded database does not fit this app: it is another release than its manifest says, a plant that the
 * recognition model knows is missing, or the plant check has no texts.
 */
fun PlantDb.requireFits(manifest: PlantDbManifest, recognised: List<String>) {
    val meta = meta()
    check(meta["data_version"] == manifest.dataVersion && meta["schema_version"] == manifest.schemaVersion) { "not the database of the manifest" }
    val missing = recognised.size - named(recognised, Lang.nl).size
    check(missing == 0) { "$missing plants of the recognition model are missing" }
    for (lang in Lang.entries) check(checkTexts(lang).isNotEmpty()) { "no plant check texts in ${lang.name}" }
}
