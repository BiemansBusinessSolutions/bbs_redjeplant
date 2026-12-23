package nl.redjeplant.app.ui.plant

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
import nl.redjeplant.app.data.CheckTextStore
import nl.redjeplant.app.data.PlantDbStore
import nl.redjeplant.app.data.UserDbStore
import nl.redjeplant.core.care.CareEventInput
import nl.redjeplant.core.care.PlantAdvice
import nl.redjeplant.core.care.Rhythm
import nl.redjeplant.core.care.RhythmOffer
import nl.redjeplant.core.care.Thirst
import nl.redjeplant.core.care.Watering
import nl.redjeplant.core.check.CheckHistory
import nl.redjeplant.core.check.CheckPlant
import nl.redjeplant.core.check.CheckTexts
import nl.redjeplant.core.check.Outcome
import nl.redjeplant.core.check.PastCheck
import nl.redjeplant.core.check.checkPlant
import nl.redjeplant.core.plantdb.Lang
import nl.redjeplant.core.plantdb.Species
import nl.redjeplant.core.userdb.CareEventRow
import nl.redjeplant.core.userdb.LocalTime
import nl.redjeplant.core.userdb.PlantRow
import nl.redjeplant.core.userdb.ReminderKind
import nl.redjeplant.core.userdb.ReminderRow
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

sealed interface PlantState {
    data object Loading : PlantState
    data object NotFound : PlantState
    data object Error : PlantState
    data class Loaded(
        val plant: PlantRow,
        val species: Species?,
        val events: List<CareEventRow>,
        val reminders: List<ReminderRow>,
        /** Null when the species is unknown or has no care profile. */
        val advice: PlantAdvice?,
        val thirst: Thirst,
        val today: LocalDate,
        /** The days between waterings that count for this plant, or null when there is nothing to go by. */
        val interval: Int?,
        /** What we suggest for this plant; null when the species is unknown. */
        val suggested: Rhythm?,
        /** Another rhythm that fits the care log better. */
        val offer: RhythmOffer?,
        /** Null when the plant DB has no plant check for it. */
        val check: CheckPlant? = null,
        val checkTexts: CheckTexts,
        val checks: List<PastCheck> = emptyList(),
    ) : PlantState {
        /** Two weeks after a check: how did it go? */
        val askAbout get() = check?.let { CheckHistory.followUp(checks, today) }
        val waterReminder get() = reminders.find { it.kind == ReminderKind.water }
        val tooDark get() = species?.care?.let { Watering.tooDark(it.light, plant.look.light) } ?: false
    }
}

/** Messages for the snackbar; those with an id can be undone. */
sealed interface PlantMessage {
    data class CheckDeleted(val checkId: String) : PlantMessage
    data class Noted(val checkId: String) : PlantMessage
    data class Logged(val eventId: String, val type: String) : PlantMessage
    data class Deleted(val eventId: String, val type: String) : PlantMessage
    data object Saved : PlantMessage
    data object Failed : PlantMessage
}

class PlantViewModel(
    private val userDb: UserDbStore,
    private val plantDb: PlantDbStore,
    private val rules: CareRules,
    private val checkTexts: CheckTextStore,
    private val plantId: String,
    private val lang: Lang,
    /** Called after a reminder is switched on, to start the daily check. */
    private val onReminderSet: () -> Unit,
) : ViewModel(), PlantActions {
    private val _state = MutableStateFlow<PlantState>(PlantState.Loading)
    val state: StateFlow<PlantState> = _state.asStateFlow()

    private val _messages = Channel<PlantMessage>(Channel.BUFFERED)
    val messages = _messages.receiveAsFlow()

    private var species: Species? = null
    private var check: CheckPlant? = null

    private val resumed = MutableStateFlow(0)

    init {
        viewModelScope.launch { combine(userDb.revision, resumed) { _, _ -> }.collect { load() } }
    }

    /** Loads again when the screen comes back: it may be another day by then. */
    fun refresh() = resumed.update { it + 1 }

    private suspend fun load() {
        _state.value = runCatching {
            val (plant, events, reminders) = userDb.read { Triple(it.getPlant(plantId), it.listCareEvents(plantId), it.listReminders(plantId)) }
            if (plant == null) return@runCatching PlantState.NotFound
            val checks = userDb.read { it.listChecks(plantId) }
            val speciesId = plant.speciesId
            if (speciesId != null && species?.id != speciesId) {
                species = runCatching { plantDb.use { it.species(speciesId, lang) } }.getOrNull()
                check = runCatching { plantDb.use { it.checkPlant(speciesId, lang) } }.getOrNull()
            }
            val today = LocalDate.now()
            val care = species?.care
            val waterReminder = reminders.find { it.kind == ReminderKind.water }
            val thirst = Thirst.of(plant, care, waterReminder, today)
            val interval = Thirst.interval(plant, care, waterReminder)
            PlantState.Loaded(
                plant, species, events, reminders,
                advice = care?.let { c -> PlantAdvice.of(c, events.map { CareEventInput(it.type, it.occurredAt) }, today, rules.all, thirst.days != null && !thirst.now) },
                thirst = thirst,
                today = today,
                interval = interval,
                suggested = care?.let { Watering.suggest(it.waterNeed, plant.look) },
                offer = interval?.let { Watering.offer(events, it, plant.rhythmSince) },
                check = check,
                checkTexts = checkTexts.texts(lang),
                checks = checks,
            )
        }.getOrElse { PlantState.Error }
    }

    private fun attempt(action: suspend () -> PlantMessage?) {
        viewModelScope.launch {
            val message = runCatching { action() }.getOrElse { PlantMessage.Failed }
            message?.let { _messages.send(it) }
        }
    }

    /** Logs a care event now, in the device's local time with that moment's offset. */
    override fun log(type: String) = attempt {
        val at = LocalTime.local(Instant.now(), ZoneId.systemDefault())
        PlantMessage.Logged(userDb.write { it.logCare(plantId, type, at) }, type)
    }

    override fun deleteEvent(event: CareEventRow) = attempt {
        userDb.write { it.deleteCareEvent(event.id) }
        PlantMessage.Deleted(event.id, event.type)
    }

    override fun deleteCheck(check: PastCheck) = attempt {
        userDb.write { it.deleteCheck(check.id) }
        PlantMessage.CheckDeleted(check.id)
    }

    override fun setOutcome(check: PastCheck, outcome: Outcome) = attempt {
        userDb.write { it.setOutcome(check.id, outcome) }
        // After "still the same" the next check opens, so there is nothing to say here.
        PlantMessage.Noted(check.id).takeIf { outcome != Outcome.same }
    }

    fun undo(message: PlantMessage) = attempt {
        when (message) {
            is PlantMessage.Logged -> userDb.write { it.deleteCareEvent(message.eventId) }
            is PlantMessage.Deleted -> userDb.write { it.restoreCareEvent(message.eventId) }
            is PlantMessage.CheckDeleted -> userDb.write { it.restoreCheck(message.checkId) }
            is PlantMessage.Noted -> userDb.write { it.setOutcome(message.checkId, null) }
            else -> Unit
        }
        null
    }

    override fun setReminder(kind: ReminderKind, intervalDays: Int) = attempt {
        userDb.write { it.setReminder(plantId, kind, intervalDays) }
        onReminderSet()
        null
    }

    override fun deleteReminder(kind: ReminderKind) = attempt {
        userDb.write { it.deleteReminder(plantId, kind) }
        null
    }

    override fun setRhythm(own: Int?, days: Int) = attempt {
        userDb.write { it.setRhythm(plantId, own, days) }
        null
    }

    override fun keepRhythm() = attempt {
        userDb.write { it.keepRhythm(plantId) }
        null
    }

    override fun save(nickname: String, location: String) = attempt {
        userDb.write { it.updatePlant(plantId, nickname, location) }
        PlantMessage.Saved
    }

    override fun remove(onRemoved: () -> Unit) {
        viewModelScope.launch {
            runCatching { userDb.write { it.deletePlant(plantId) } }
                .onSuccess { onRemoved() }
                .onFailure { _messages.send(PlantMessage.Failed) }
        }
    }
}
