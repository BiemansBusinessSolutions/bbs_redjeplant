package nl.redjeplant.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import java.io.File

/** Paths into the repository's shared/ folder and the fetched plant DB, passed in by core/build.gradle.kts. */
object Shared {
    val dir: File = File(System.getProperty("rjp.shared") ?: error("rjp.shared is not set"))

    fun file(path: String): File = File(dir, path).also { check(it.isFile) { "missing $it" } }

    fun json(path: String): JsonElement = Json.parseToJsonElement(file(path).readText())

    val plantDbDir: File? = System.getProperty("rjp.plantDb")?.let(::File)?.takeIf { File(it, "plant.db").isFile }

    val requirePlantDb: Boolean = !System.getProperty("rjp.requirePlantDb").isNullOrEmpty()
}
