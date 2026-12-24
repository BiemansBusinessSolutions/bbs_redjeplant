package nl.redjeplant.core.check

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import nl.redjeplant.core.plantdb.Lang
import nl.redjeplant.core.plantdb.PlantDb
import java.time.LocalDate

// The plant check ("Red mij"): walks the ready-made question routes in the plant DB (shared/plant-db/README.md).
// All knowledge is in the data; this only follows the answers and finds the words that fit the plant.
// A port of apps/web/src/lib/check/check.ts; keep the two in step.

enum class Season {
    growing, autumn, winter;

    companion object {
        /** April to September, October and November, December to March. */
        fun of(date: LocalDate): Season = when (date.monthValue) {
            in 4..9 -> growing
            10, 11 -> autumn
            else -> winter
        }
    }
}

data class CheckPlant(
    /** Versions of a text, the most specific first (`<key>@<scope>`). */
    val scopes: List<String>,
    /** The plant's name as it stands in the middle of a sentence. */
    val name: String,
    internal val routes: Long,
)

/** An answer, or a symptom on the first screen, and the step it leads to. */
data class Choice(val id: String, val node: Long)

sealed interface Step {
    data class Question(val id: String, val answers: List<Choice>) : Step

    /** [causes] has the likeliest first. [next] is only there for `normal`: where to go on when there is something else. */
    data class Result(val kind: ResultKind, val causes: List<String>, val next: Long? = null) : Step
}

enum class ResultKind { one, two, open, feel_soil_first, normal }

private val SYMPTOMS =
    listOf("yellow_leaves", "drooping", "brown_leaves", "dull_leaves", "small_leaves", "leaf_drop", "spots", "pests", "other")

/** Null for an unknown plant and for an older database without the check. */
fun PlantDb.checkPlant(speciesId: String, lang: Lang): CheckPlant? {
    val columns = db.prepare("SELECT name FROM pragma_table_info('species_check')").use { st -> buildSet { while (st.step()) add(st.getText(0)) } }
    if ("name_nl" !in columns) return null
    // A database from before this language has no column for it.
    val name = "name_$lang".let { if (it in columns) "c.$it" else "s.scientific_name" }
    return db.prepare(
        """SELECT s.scientific_name, c.plant_group, c.leaf_cycle, c.place, $name, c.routes
             FROM species_check c JOIN species s ON s.id = c.species_id WHERE c.species_id = ?1""",
    ).use { st ->
        st.bindText(1, speciesId)
        if (!st.step()) return null
        CheckPlant(
            scopes = listOf(st.getText(0).substringBefore(' '), st.getText(1), st.getText(2), st.getText(3)),
            name = st.getText(4),
            routes = st.getLong(5),
        )
    }
}

/** The symptoms this plant can have, in the order of the tiles, each with the first step of its route. */
fun PlantDb.symptomsOf(plant: CheckPlant, season: Season): List<Choice> =
    db.prepare("SELECT symptom, node FROM check_route WHERE routes = ?1 AND season = ?2").use { st ->
        st.bindLong(1, plant.routes)
        st.bindText(2, season.name)
        buildList { while (st.step()) add(Choice(st.getText(0), st.getLong(1))) }
    }.sortedBy { SYMPTOMS.indexOf(it.id) }

fun PlantDb.checkStep(node: Long): Step {
    val body = db.prepare("SELECT body FROM check_node WHERE id = ?1").use { st ->
        st.bindLong(1, node)
        check(st.step()) { "plant check: no node $node" }
        Json.parseToJsonElement(st.getText(0)).jsonArray.map { it.jsonPrimitive }
    }
    val first = body.first().content
    val rest = body.drop(1)
    val kind = ResultKind.entries.find { it.name == first }
    if (kind == ResultKind.normal) return Step.Result(kind, emptyList(), rest.first().content.toLong())
    if (kind != null) return Step.Result(kind, rest.map(JsonPrimitive::content))
    val answers = db.prepare("SELECT answers FROM check_question WHERE id = ?1").use { st ->
        st.bindText(1, first)
        check(st.step()) { "plant check: no question $first" }
        Json.parseToJsonElement(st.getText(0)).jsonArray.map { it.jsonPrimitive.content }
    }
    return Step.Question(first, answers.mapIndexedNotNull { i, id -> rest.getOrNull(i)?.intOrNull?.let { Choice(id, it.toLong()) } })
}

/** An answer that was given and the step it led to. [known]: the app answered it from what it knows about the plant. */
data class Taken(val question: String, val answer: String, val step: Step, val known: Boolean = false) {
    companion object {
        /** The question on the first screen. */
        const val SYMPTOM = "symptom"

        /** Not a question: going on after "this is normal". */
        const val MORE = "normal"
    }
}

/** The step after this choice, past every question that the app knows the answer to. */
fun PlantDb.take(question: String, choice: Choice, known: Map<String, String>): List<Taken> = buildList {
    add(Taken(question, choice.id, checkStep(choice.node)))
    while (true) {
        val asked = last().step as? Step.Question ?: break
        val answer = asked.answers.find { it.id == known[asked.id] } ?: break
        add(Taken(asked.id, answer.id, checkStep(answer.node), known = true))
    }
}

/** The questions and the advice in one language (shared/i18n/checks.<lang>.json). */
class CheckTexts(private val messages: Map<String, String>) {
    /** The most specific version of a text for this plant; null when there is none. */
    fun of(key: String, plant: CheckPlant?): String? =
        (plant?.scopes?.firstNotNullOfOrNull { messages["$key@$it"] } ?: messages[key])?.replace("{plant}", plant?.name.orEmpty())

    /** What a check of a while ago found, in a few words. */
    fun found(check: PastCheck, plant: CheckPlant?): String {
        val (result, causes) = check.advised
        val cause = causes.firstOrNull().takeIf { result == ResultKind.one.name || result == ResultKind.two.name || result == Advised.CHANGED }
        return of(if (cause != null) "cause.$cause.name" else "result.$result.title", plant).orEmpty()
    }

    companion object {
        fun parse(json: String) = CheckTexts(Json.parseToJsonElement(json).jsonObject.mapValues { it.value.jsonPrimitive.contentOrNull.orEmpty() })
    }
}
