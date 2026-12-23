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
import nl.redjeplant.core.check.CheckPlant
import nl.redjeplant.core.check.CheckTexts
import nl.redjeplant.core.check.Choice
import nl.redjeplant.core.check.Season
import nl.redjeplant.core.check.Step
import nl.redjeplant.core.check.checkPlant
import nl.redjeplant.core.check.checkStep
import nl.redjeplant.core.check.symptomsOf
import nl.redjeplant.core.plantdb.Lang
import nl.redjeplant.core.plantdb.Species
import nl.redjeplant.core.userdb.PlantRow
import java.time.LocalDate

/** An answer that was given, and the step that it led to. */
data class Taken(val question: String, val answer: String, val step: Step) {
    companion object {
        /** The question on the first screen. */
        const val SYMPTOM = "symptom"

        /** Not a question: going on after "this is normal". */
        const val MORE = "normal"
    }
}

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
        val taken: List<Taken> = emptyList(),
        /** The plant could not be added to My plants. */
        val addFailed: Boolean = false,
    ) : CheckState {
        val name get() = plant?.nickname ?: species.primaryName
        val symptom get() = taken.firstOrNull()?.answer
        val answered get() = taken.filter { it.question != Taken.MORE }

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
    private val lang: Lang,
) : ViewModel() {
    private val _state = MutableStateFlow<CheckState>(CheckState.Loading)
    val state: StateFlow<CheckState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            _state.value = runCatching {
                val plant = plantId?.let { id -> userDb.read { it.getPlant(id) } }
                val words = texts.texts(lang)
                plantDb.use { db ->
                    val species = db.species(speciesId, lang)
                    val check = db.checkPlant(speciesId, lang)
                    if (species == null || check == null) CheckState.NotFound else
                        CheckState.Loaded(species, plant, check, words, db.symptomsOf(check, Season.of(LocalDate.now())))
                }
            }.getOrDefault(CheckState.Error)
        }
    }

    fun take(question: String, choice: Choice) {
        val asked = _state.value as? CheckState.Loaded ?: return
        viewModelScope.launch {
            val next = runCatching { plantDb.use { it.checkStep(choice.node) } }
                .fold({ asked.copy(taken = asked.taken + Taken(question, choice.id, it)) }, { CheckState.Error })
            // A second press on the same screen changes nothing.
            _state.compareAndSet(asked, next)
        }
    }

    fun back() = change { it.copy(taken = it.taken.dropLast(1)) }

    fun again() = change { it.copy(taken = emptyList()) }

    /** Adds this species to My plants and hands over the new plant's id. */
    fun add(onAdded: (String) -> Unit) {
        viewModelScope.launch {
            runCatching { userDb.write { it.addPlant(speciesId) } }.fold(onAdded) { change { it.copy(addFailed = true) } }
        }
    }

    private fun change(new: (CheckState.Loaded) -> CheckState) {
        (_state.value as? CheckState.Loaded)?.let { _state.value = new(it) }
    }
}
