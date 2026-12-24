package nl.redjeplant.app.ui.plants

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import nl.redjeplant.app.data.CareRules
import nl.redjeplant.app.data.PlantDbStore
import nl.redjeplant.app.data.UserDbStore
import nl.redjeplant.core.care.CareEventInput
import nl.redjeplant.core.care.PlantAdvice
import nl.redjeplant.core.care.Reminders
import nl.redjeplant.core.care.Thirst
import nl.redjeplant.core.check.CheckHistory
import nl.redjeplant.core.plantdb.Lang
import nl.redjeplant.core.userdb.LocalTime
import nl.redjeplant.core.userdb.PlantRow
import nl.redjeplant.core.userdb.ReminderKind
import nl.redjeplant.core.userdb.ReminderRow
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * A plant with the names to show: its nickname, else the species' name; null name means unknown species.
 * [attention] is set when the care engine has something urgent to say.
 */
data class PlantCard(
    val plant: PlantRow,
    val name: String?,
    val scientificName: String?,
    val thirst: Thirst,
    val attention: Boolean,
)

/** A due reminder other than watering, which the plants show themselves. */
data class DueItem(val reminder: ReminderRow, val name: String?)

sealed interface PlantsState {
    data object Loading : PlantsState
    data object Error : PlantsState
    data class Loaded(
        val plants: List<PlantCard>,
        val due: List<DueItem>,
        val today: LocalDate,
        /** Plants of which the page asks how it went after a check. */
        val toAsk: List<PlantCard> = emptyList(),
    ) : PlantsState
}

sealed interface PlantsMessage {
    data class Logged(val eventId: String, val plantId: String, val type: String, val name: String?) : PlantsMessage
    /** [plantId] is set when care could not be logged. */
    data class Failed(val plantId: String? = null) : PlantsMessage
}

class PlantsViewModel(
    private val userDb: UserDbStore,
    private val plantDb: PlantDbStore,
    private val rules: CareRules,
    private val lang: Lang,
) : ViewModel() {
    private val _state = MutableStateFlow<PlantsState>(PlantsState.Loading)
    val state: StateFlow<PlantsState> = _state.asStateFlow()

    private val _messages = Channel<PlantsMessage>(Channel.BUFFERED)
    val messages = _messages.receiveAsFlow()

    private val resumed = MutableStateFlow(0)

    /** The plants in the order they stand in. It stays the same while the screen is open: a watered plant keeps its place. */
    private var order: List<String> = emptyList()
    private var orderedFor = -1

    init {
        viewModelScope.launch { combine(userDb.revision, resumed) { _, visit -> visit }.collect { load(it) } }
    }

    /** Loads again when the screen comes back: it may be another day by then. */
    fun refresh() = resumed.update { it + 1 }

    private suspend fun load(visit: Int) {
        _state.value = runCatching {
            val today = LocalDate.now()
            val (plants, reminders) = userDb.read { it.listPlants() to it.listReminders() }
            val checks = userDb.read { it.listChecks() }.groupBy { it.plantId }
            val speciesIds = plants.mapNotNull { it.speciesId }.toSet()
            // Species names come from the plant DB; only open it when there is something to name.
            val species = if (speciesIds.isEmpty()) emptyMap() else runCatching {
                plantDb.use { db -> speciesIds.associateWith { db.species(it, lang) } }
            }.getOrDefault(emptyMap())
            val cards = plants.map { p ->
                val s = p.speciesId?.let { species[it] }
                // The latest event of each kind is all the care engine looks at.
                val events = listOf("watered" to p.lastWateredAt, "fertilised" to p.lastFertilisedAt, "repotted" to p.lastRepottedAt)
                    .mapNotNull { (type, at) -> at?.let { CareEventInput(type, it) } }
                val thirst = Thirst.of(p, s?.care, reminders.find { it.plantId == p.id && it.kind == ReminderKind.water }, today)
                PlantCard(
                    plant = p,
                    name = p.nickname ?: s?.primaryName,
                    scientificName = s?.scientificName,
                    thirst = thirst,
                    attention = s?.care?.let { PlantAdvice.of(it, events, today, rules.all, thirst.days != null && !thirst.now).urgent.isNotEmpty() } ?: false,
                )
            }
            if (visit != orderedFor || order.toSet() != cards.map { it.plant.id }.toSet()) {
                // Whatever wants water first comes first; without a rhythm it goes to the back.
                order = cards.sortedBy { it.thirst.days ?: Int.MAX_VALUE }.map { it.plant.id }
                orderedFor = visit
            }
            PlantsState.Loaded(
                plants = cards.sortedBy { order.indexOf(it.plant.id) },
                due = Reminders.due(reminders, today).filter { it.kind != ReminderKind.water }
                    .map { r -> DueItem(r, cards.find { it.plant.id == r.plantId }?.name) },
                today = today,
                toAsk = cards.filter { it.scientificName != null && CheckHistory.followUp(checks[it.plant.id].orEmpty(), today) != null },
            )
        }.getOrElse { PlantsState.Error }
    }

    /** Logs a care event now, in the device's local time with that moment's offset. */
    fun log(plantId: String, name: String?, type: String) = attempt(plantId) {
        val at = LocalTime.local(Instant.now(), ZoneId.systemDefault())
        PlantsMessage.Logged(userDb.write { it.logCare(plantId, type, at) }, plantId, type, name)
    }

    fun undo(message: PlantsMessage.Logged) = attempt {
        userDb.write { it.deleteCareEvent(message.eventId) }
        null
    }

    private fun attempt(logging: String? = null, action: suspend () -> PlantsMessage?) {
        viewModelScope.launch {
            runCatching { action() }.getOrElse { PlantsMessage.Failed(logging) }?.let { _messages.send(it) }
        }
    }
}
