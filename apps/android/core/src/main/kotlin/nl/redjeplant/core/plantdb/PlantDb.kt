package nl.redjeplant.core.plantdb

import androidx.sqlite.SQLiteConnection
import androidx.sqlite.SQLiteStatement
import java.text.Normalizer
import java.util.Locale

enum class Lang { nl, en, fr, de }

/**
 * What the guide can be narrowed down to; each is a condition on care_profile (c). A species without a profile
 * matches no filter.
 */
enum class SpeciesFilter(internal val sql: String) {
    indoor("c.category IN ('indoor', 'both')"),
    outdoor("c.category IN ('outdoor', 'both')"),
    dry("c.water_need = 'low'"),
    /** Only plants known to be safe: 'unknown' must never pass as not toxic. */
    petsafe("c.toxicity_pets = 'none'"),
    easy("c.difficulty = 'easy'"),
}

data class SpeciesHit(
    val id: String,
    val scientificName: String,
    val primaryName: String,
    val matchedName: String,
    /** URL path of the square thumbnail, if the species has a photo. */
    val thumb: String? = null,
)

/** An open-licensed photo, shown with its attribution. */
data class SpeciesImage(
    val id: String,
    val url: String,
    val thumb: String,
    val width: Int,
    val height: Int,
    val licence: String,
    val attribution: String,
    val sourceUrl: String,
) {
    /** The photographer's name from an iNaturalist attribution, or null when it names nobody (CC0). As photoAuthor() in apps/web. */
    val author: String?
        get() {
            val text = attribution.trim()
            return NAMED.find(text)?.groupValues?.get(1)?.trim() ?: text.takeUnless { it.isEmpty() || NOBODY.containsMatchIn(it) }
        }

    /** The way Creative Commons writes it: CC BY-SA 4.0. */
    val licenceName: String get() = licence.replace(Regex("^CC-"), "CC ").replace(Regex("-(\\d)"), " $1")

    val licenceUrl: String?
        get() = when (licence) {
            "CC0-1.0" -> "https://creativecommons.org/publicdomain/zero/1.0/"
            "CC-BY-4.0" -> "https://creativecommons.org/licenses/by/4.0/"
            "CC-BY-SA-4.0" -> "https://creativecommons.org/licenses/by-sa/4.0/"
            else -> null
        }

    private companion object {
        val NAMED = Regex("^(?:\\(c\\)|©)\\s*(.+?),\\s*(?:some|all|no) rights reserved\\b", RegexOption.IGNORE_CASE)
        val NOBODY = Regex("^no rights reserved\\b", RegexOption.IGNORE_CASE)
    }
}

/** A part of the description of a plant, in the order of the page. */
enum class AboutSection(internal val key: String) { About("about"), Looks("looks"), Origin("origin"), Wild("wild"), Name("name") }

/** A care profile; enum values as in shared/plant-db/schema.sql. */
data class CareProfile(
    val waterNeed: String,
    val soilMoisture: String,
    val light: String,
    val tempMinC: Int?,
    val tempMaxC: Int?,
    val humidity: String,
    val repotIntervalMonths: Int,
    val fertilizeWeeks: Int?,
    val toxicityPets: String,
    val toxicityChildren: String,
    val category: String,
    val hardiness: String,
    val difficulty: String,
    val confidence: String,
)

data class Source(val field: String?, val source: String, val licence: String, val retrievedOn: String, val url: String?)

data class Species(
    val id: String,
    val scientificName: String,
    val family: String?,
    val primaryName: String,
    /** Names per language code (nl, en, la), primary first. */
    val names: Map<String, List<String>>,
    val care: CareProfile?,
    /** The reference photo first, then the others in the order of the data. */
    val images: List<SpeciesImage>,
    /** The description, without the sections that this plant does not have. */
    val about: Map<AboutSection, String>,
    val sources: List<Source>,
)

/**
 * Read queries on the plant DB (shared/plant-db/schema.sql). A port of apps/web/src/lib/plantdb/query.ts;
 * keep the two in step. The connection must be read-only and is not thread-safe.
 */
class PlantDb(internal val db: SQLiteConnection) {
    private val hasPhotos: Boolean by lazy {
        db.prepare("SELECT 1 FROM pragma_table_info('species_image') WHERE name = 'thumb_path'").use { it.step() }
    }

    fun meta(): Map<String, String> = buildMap {
        db.prepare("SELECT key, value FROM db_meta").use { st -> while (st.step()) put(st.getText(0), st.getText(1)) }
    }

    /** The texts of the plant check (shared/i18n/checks.<lang>.json); empty in a database from before schema v4. */
    fun checkTexts(lang: Lang): Map<String, String> = buildMap {
        if (!db.prepare("SELECT 1 FROM pragma_table_info('check_text')").use { it.step() }) return@buildMap
        db.prepare("SELECT key, text FROM check_text WHERE lang = ?1").use { st ->
            st.bindText(1, lang.name)
            while (st.step()) put(st.getText(0), st.getText(1))
        }
    }

    /** All species that pass every filter, by name in the UI language. */
    fun browse(lang: Lang, filters: Set<SpeciesFilter> = emptySet()): List<SpeciesHit> {
        val where = if (filters.isEmpty()) "" else "WHERE " + filters.joinToString(" AND ") { it.sql }
        val hits = mutableListOf<SpeciesHit>()
        db.prepare("SELECT s.id, s.scientific_name, $PRIMARY FROM species s LEFT JOIN care_profile c ON c.species_id = s.id $where").use { st ->
            st.bindText(1, lang.name)
            while (st.step()) hits += SpeciesHit(st.getText(0), st.getText(1), st.getText(2), st.getText(2))
        }
        val collator = java.text.Collator.getInstance(Locale.forLanguageTag(lang.name))
        return hits.sortedWith { a, b -> collator.compare(a.primaryName, b.primaryName) }
    }

    /** Species whose name matches the query and that pass every filter, best match first. */
    fun search(query: String, lang: Lang, filters: Set<SpeciesFilter> = emptySet()): List<SpeciesHit> {
        val q = query.trim().replace(Regex("\\s+"), " ")
        if (q.isEmpty()) return emptyList()
        val plain = stripAccents(q)
        val rows = mutableListOf<SpeciesHit>()
        if (plain.codePointCount(0, plain.length) >= 3) {
            // Trigram FTS: each variant is one quoted phrase, so FTS syntax in the input is just text.
            val match = linkedSetOf(q, plain).joinToString(" OR ") { "\"" + it.replace("\"", "\"\"") + "\"" }
            db.prepare(
                """SELECT s.id, s.scientific_name, f.name, $PRIMARY
                     FROM fts_species f JOIN species s ON s.id = f.species_id
                    WHERE fts_species MATCH ?2""",
            ).use { st ->
                st.bindText(1, lang.name)
                st.bindText(2, match)
                while (st.step()) rows += hit(st)
            }
        } else {
            val like = plain.replace(Regex("[\\\\%_]")) { "\\" + it.value } + "%"
            db.prepare(
                """SELECT s.id, s.scientific_name, n.name, $PRIMARY
                     FROM species_name n JOIN species s ON s.id = n.species_id
                    WHERE n.name LIKE ?2 ESCAPE '\'""",
            ).use { st ->
                st.bindText(1, lang.name)
                st.bindText(2, like)
                while (st.step()) rows += hit(st)
            }
        }
        if (filters.isNotEmpty()) {
            val allowed = HashSet<String>()
            db.prepare("SELECT c.species_id FROM care_profile c WHERE " + filters.joinToString(" AND ") { it.sql })
                .use { st -> while (st.step()) allowed += st.getText(0) }
            rows.retainAll { it.id in allowed }
        }
        val hits = rank(rows, plain)
        val thumbs = primaryThumbs(hits.map { it.id })
        return hits.map { h -> thumbs[h.id]?.let { h.copy(thumb = it) } ?: h }
    }

    fun species(id: String, lang: Lang): Species? {
        val head = db.prepare("SELECT s.id, s.scientific_name, s.family, $PRIMARY FROM species s WHERE s.id = ?2").use { st ->
            st.bindText(1, lang.name)
            st.bindText(2, id)
            if (!st.step()) return null
            listOf(st.getText(0), st.getText(1), st.textOrNull(2), st.getText(3))
        }
        val names = (Lang.entries.map { it.name } + "la").associateWithTo(linkedMapOf()) { mutableListOf<String>() }
        db.prepare("SELECT lang, name FROM species_name WHERE species_id = ?1 ORDER BY is_primary DESC, rowid").use { st ->
            st.bindText(1, id)
            while (st.step()) names.getOrPut(st.getText(0)) { mutableListOf() } += st.getText(1)
        }
        val care = db.prepare(
            """SELECT water_need, soil_moisture, light, temp_min_c, temp_max_c, humidity, repot_interval_months,
                      fertilize_weeks, toxicity_pets, toxicity_children, category, hardiness, difficulty, confidence
                 FROM care_profile WHERE species_id = ?1""",
        ).use { st ->
            st.bindText(1, id)
            if (!st.step()) {
                null
            } else {
                CareProfile(
                    st.getText(0), st.getText(1), st.getText(2), st.intOrNull(3), st.intOrNull(4), st.getText(5),
                    st.getLong(6).toInt(), st.intOrNull(7), st.getText(8), st.getText(9), st.getText(10),
                    st.getText(11), st.getText(12), st.getText(13),
                )
            }
        }
        val sources = mutableListOf<Source>()
        db.prepare("SELECT field, source, licence, retrieved_on, url FROM provenance WHERE entity_id = ?1 ORDER BY source").use { st ->
            st.bindText(1, id)
            while (st.step()) sources += Source(st.textOrNull(0), st.getText(1), st.getText(2), st.getText(3), st.textOrNull(4))
        }
        return Species(head[0]!!, head[1]!!, head[2], head[3]!!, names, care, images(id), about(id, lang), sources)
    }

    /**
     * The plants with these scientific names, in the same order, each with its photo. A plant that was renamed since is found
     * by its former name. Names that are not in the database are left out.
     */
    fun named(scientificNames: List<String>, lang: Lang): List<Pair<SpeciesHit, SpeciesImage?>> = scientificNames.mapNotNull { name ->
        db.prepare(
            """SELECT s.id, s.scientific_name, $PRIMARY FROM species s
                WHERE s.scientific_name = ?2 OR s.id IN (SELECT species_id FROM species_name WHERE lang = 'la' AND name = ?2)
                ORDER BY s.scientific_name = ?2 DESC, s.id LIMIT 1""",
        ).use { st ->
            st.bindText(1, lang.name)
            st.bindText(2, name)
            if (st.step()) SpeciesHit(st.getText(0), st.getText(1), st.getText(2), name) else null
        }?.let { it to images(it.id).firstOrNull() }
    }

    private fun images(id: String): List<SpeciesImage> {
        if (!hasPhotos) return emptyList()
        return db.prepare(
            """SELECT id, url_path, thumb_path, width, height, licence, attribution, source_url FROM species_image
                WHERE species_id = ?1 ORDER BY is_primary DESC, rowid""",
        ).use { st ->
            st.bindText(1, id)
            buildList {
                while (st.step()) {
                    this += SpeciesImage(
                        st.getText(0), st.getText(1), st.getText(2), st.getLong(3).toInt(), st.getLong(4).toInt(),
                        st.getText(5), st.getText(6), st.getText(7),
                    )
                }
            }
        }
    }

    /** Empty in a database from before there were descriptions. */
    private fun about(id: String, lang: Lang): Map<AboutSection, String> {
        if (!db.prepare("SELECT 1 FROM pragma_table_info('species_text')").use { it.step() }) return emptyMap()
        val texts = db.prepare("SELECT section, text FROM species_text WHERE species_id = ?1 AND lang = ?2").use { st ->
            st.bindText(1, id)
            st.bindText(2, lang.name)
            buildMap { while (st.step()) put(st.getText(0), st.getText(1)) }
        }
        return AboutSection.entries.mapNotNull { section -> texts[section.key]?.let { section to it } }.toMap()
    }

    private fun primaryThumbs(ids: List<String>): Map<String, String> {
        if (ids.isEmpty() || !hasPhotos) return emptyMap()
        val placeholders = ids.indices.joinToString(", ") { "?" }
        return buildMap {
            db.prepare("SELECT species_id, thumb_path FROM species_image WHERE is_primary = 1 AND species_id IN ($placeholders)").use { st ->
                ids.forEachIndexed { i, id -> st.bindText(i + 1, id) }
                while (st.step()) put(st.getText(0), st.getText(1))
            }
        }
    }

    companion object {
        const val MAX_RESULTS = 50

        /** A primary name in the UI language (parameter ?1), falling back to the scientific name. */
        private const val PRIMARY =
            "coalesce((SELECT name FROM species_name WHERE species_id = s.id AND lang = ?1 AND is_primary = 1), s.scientific_name)"

        fun stripAccents(s: String): String =
            Normalizer.normalize(s, Normalizer.Form.NFKD).replace(Regex("\\p{M}"), "")

        private fun hit(st: SQLiteStatement) = SpeciesHit(st.getText(0), st.getText(1), st.getText(3), st.getText(2))

        /** Lower is better: matched the shown name, then a name starting with the query, then shorter names. */
        internal fun rank(rows: List<SpeciesHit>, plainQuery: String): List<SpeciesHit> {
            val needle = plainQuery.lowercase(Locale.ROOT)
            val best = LinkedHashMap<String, Pair<SpeciesHit, Int>>()
            for (row in rows) {
                val matched = stripAccents(row.matchedName).lowercase(Locale.ROOT)
                val primary = stripAccents(row.primaryName).lowercase(Locale.ROOT)
                val shownMatches = primary.contains(needle)
                val score = (if (shownMatches) 0 else 1000) + (if (matched.startsWith(needle)) 0 else 500) + matched.length
                val seen = best[row.id]
                if (seen == null || score < seen.second) {
                    best[row.id] = (if (shownMatches) row.copy(matchedName = row.primaryName) else row) to score
                }
            }
            val collator = java.text.Collator.getInstance(Locale.ROOT)
            return best.values
                .sortedWith(compareBy<Pair<SpeciesHit, Int>> { it.second }.thenComparator { a, b -> collator.compare(a.first.primaryName, b.first.primaryName) })
                .take(MAX_RESULTS)
                .map { it.first }
        }
    }
}

private fun SQLiteStatement.textOrNull(i: Int): String? = if (isNull(i)) null else getText(i)
private fun SQLiteStatement.intOrNull(i: Int): Int? = if (isNull(i)) null else getLong(i).toInt()
