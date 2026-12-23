package nl.redjeplant.app.ui.check

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import nl.redjeplant.app.data.CheckTextStore
import nl.redjeplant.app.data.PlantDbStore
import nl.redjeplant.app.data.UserDbStore
import nl.redjeplant.core.check.Advised
import nl.redjeplant.core.check.Answer
import nl.redjeplant.core.check.CheckHistory
import nl.redjeplant.core.check.CheckPlant
import nl.redjeplant.core.check.CheckTexts
import nl.redjeplant.core.check.Choice
import nl.redjeplant.core.check.PastCheck
import nl.redjeplant.core.check.ResultKind
import nl.redjeplant.core.check.Season
import nl.redjeplant.core.check.Step
import nl.redjeplant.core.check.Taken
import nl.redjeplant.core.check.checkPlant
import nl.redjeplant.core.check.symptomsOf
import nl.redjeplant.core.check.take
import nl.redjeplant.core.plantdb.Lang
import nl.redjeplant.core.plantdb.Species
import nl.redjeplant.core.userdb.LocalTime
import nl.redjeplant.core.userdb.PlantRow
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

sealed interface CheckState {
    data object Loading : CheckState
    data object NotFound : CheckState
    data object Error : CheckState
    data class Loaded(
        val species: Species,
        /** The user's own plant that the check is about; null from the guide. */
        val plant: PlantRow?,
        val check: CheckPlant,
        val texts: CheckTexts,
        val symptoms: List<Choice>,
        val today: LocalDate,
        /** The checks of this plant so far. */
        val past: List<PastCheck> = emptyList(),
        /** Answers that the app has already, per question. */
        val known: Map<String, String> = emptyMap(),
        val taken: List<Taken> = emptyList(),
        /** The check could not be kept with the plant. */
        val keepFailed: Boolean = false,
        /** The plant could not be added to My plants. */
        val addFailed: Boolean = false,
    ) : CheckState {
        val name get() = plant?.nickname ?: species.primaryName
        val symptom get() = taken.firstOrNull()?.answer
        val answered get() = taken.filter { it.question != Taken.MORE && !it.known }
        val answers get() = taken.filter { it.question != Taken.MORE && it.question != Taken.SYMPTOM }.map { Answer(it.question, it.answer) }

        /** What the check found, now that earlier advice did or did not help. Null while asking, and when all is normal. */
        val advised: Advised? get() {
            val result = step as? Step.Result ?: return null
            if (result.kind == ResultKind.normal) return null
            return CheckHistory.review(Advised(result.kind.name, result.causes), symptom.orEmpty(), answers, past, today)
        }
        val earlier get() = past.filter { it.occurredAt.take(10) != today.toString() }

        /** Null as long as no symptom was chosen. */
        val step get() = taken.lastOrNull()?.step

        fun text(key: String): String? = texts.of(key, check)
        fun answer(question: String, answer: String): String = text(
            when {
                question == Taken.SYMPTOM -> "symptom.$answer"
                answer == "unknown" -> "answer.unknown"
                else -> "answer.$question.$answer"
            },
        ).orEmpty()
    }
}

/** What can be done in the plant check. */
interface CheckActions {
    fun take(question: String, choice: Choice)
    fun back()
    fun again()
    fun add()
}

/** The plant check: one symptom, a few questions made for this plant, and careful advice. */
class CheckViewModel(
    private val plantDb: PlantDbStore,
    private val userDb: UserDbStore,
    private val texts: CheckTextStore,
    private val speciesId: String,
    private val plantId: String?,
    /** Chosen already when the check goes on from an earlier one. */
    private val symptom: String?,
    private val lang: Lang,
) : ViewModel() {
    private val _state = MutableStateFlow<CheckState>(CheckState.Loading)
    val state: StateFlow<CheckState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            _state.value = runCatching {
                val today = LocalDate.now()
                val plant = plantId?.let { id -> userDb.read { it.getPlant(id) } }
                val past = plant?.let { p -> userDb.read { it.listChecks(p.id) } }.orEmpty()
                val events = plant?.let { p -> userDb.read { it.listCareEvents(p.id) } }.orEmpty()
                val known = CheckHistory.known(plant?.look?.light, events.map { it.type to it.occurredAt }, today)
                val words = texts.texts(lang)
                plantDb.use { db ->
                    val species = db.species(speciesId, lang)
                    val check = db.checkPlant(speciesId, lang)
                    if (species == null || check == null) return@use CheckState.NotFound
                    val symptoms = db.symptomsOf(check, Season.of(today))
                    val chosen = symptoms.find { it.id == symptom }?.let { db.take(Taken.SYMPTOM, it, known) }.orEmpty()
                    CheckState.Loaded(species, plant, check, words, symptoms, today, past, known, chosen)
                }
            }.getOrDefault(CheckState.Error)
        }
    }

    fun take(question: String, choice: Choice) {
        val asked = _state.value as? CheckState.Loaded ?: return
        viewModelScope.launch {
            val next = runCatching { plantDb.use { it.take(question, choice, asked.known) } }
                .fold({ asked.copy(taken = asked.taken + it) }, { CheckState.Error })
            // A second press on the same screen changes nothing.
            if (_state.compareAndSet(asked, next) && next is CheckState.Loaded) keep(next)
        }
    }

    /** Keeps the result with the user's own plant. */
    private suspend fun keep(result: CheckState.Loaded) {
        val plant = result.plant ?: return
        val advised = result.advised ?: return
        val failed = runCatching { userDb.write { it.saveCheck(plant.id, result.symptom.orEmpty(), result.answers, advised, now()) } }.isFailure
        change { it.copy(keepFailed = failed) }
    }

    /** What the app answered itself goes together with the answer before it. */
    fun back() = change { it.copy(taken = it.taken.dropLastWhile(Taken::known).dropLast(1)) }

    fun again() = change { it.copy(taken = emptyList()) }

    /** Adds this species to My plants, with this check, and hands over the new plant's id. */
    fun add(onAdded: (String) -> Unit) {
        val result = _state.value as? CheckState.Loaded ?: return
        viewModelScope.launch {
            runCatching {
                userDb.write { repo ->
                    repo.addPlant(speciesId).also { id ->
                        result.advised?.let { repo.saveCheck(id, result.symptom.orEmpty(), result.answers, it, now()) }
                    }
                }
            }.fold(onAdded) { change { it.copy(addFailed = true) } }
        }
    }

    private fun now() = LocalTime.local(Instant.now(), ZoneId.systemDefault())

    private fun change(new: (CheckState.Loaded) -> CheckState) {
        (_state.value as? CheckState.Loaded)?.let { _state.value = new(it) }
    }
}
