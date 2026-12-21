package nl.redjeplant.app.ui.plant

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import nl.redjeplant.app.data.PlantDbStore
import nl.redjeplant.app.data.UserDbStore
import nl.redjeplant.core.plantdb.Lang
import nl.redjeplant.core.plantdb.Species
import nl.redjeplant.core.userdb.CareEventRow
import nl.redjeplant.core.userdb.LocalTime
import nl.redjeplant.core.userdb.PlantRow
import java.time.Instant
import java.time.ZoneId

sealed interface PlantState {
    data object Loading : PlantState
    data object NotFound : PlantState
    data object Error : PlantState
    data class Loaded(val plant: PlantRow, val species: Species?, val events: List<CareEventRow>) : PlantState
}

/** Messages for the snackbar; [eventId] is set when the action can be undone. */
sealed interface PlantMessage {
    data class Logged(val eventId: String, val type: String) : PlantMessage
    data class Deleted(val eventId: String, val type: String) : PlantMessage
    data object Saved : PlantMessage
    data object Failed : PlantMessage
}

class PlantViewModel(
    private val userDb: UserDbStore,
    private val plantDb: PlantDbStore,
    private val plantId: String,
    private val lang: Lang,
) : ViewModel() {
    private val _state = MutableStateFlow<PlantState>(PlantState.Loading)
    val state: StateFlow<PlantState> = _state.asStateFlow()

    private val _messages = Channel<PlantMessage>(Channel.BUFFERED)
    val messages = _messages.receiveAsFlow()

    private var species: Species? = null

    init {
        viewModelScope.launch { userDb.revision.collect { load() } }
    }

    private suspend fun load() {
        _state.value = runCatching {
            val (plant, events) = userDb.read { it.getPlant(plantId) to it.listCareEvents(plantId) }
            if (plant == null) return@runCatching PlantState.NotFound
            val speciesId = plant.speciesId
            if (speciesId != null && species?.id != speciesId) {
                species = runCatching { plantDb.use { it.species(speciesId, lang) } }.getOrNull()
            }
            PlantState.Loaded(plant, species, events)
        }.getOrElse { PlantState.Error }
    }

    private fun attempt(action: suspend () -> PlantMessage?) {
        viewModelScope.launch {
            val message = runCatching { action() }.getOrElse { PlantMessage.Failed }
            message?.let { _messages.send(it) }
        }
    }

    /** Logs a care event now, in the device's local time with that moment's offset. */
    fun log(type: String) = attempt {
        val at = LocalTime.local(Instant.now(), ZoneId.systemDefault())
        PlantMessage.Logged(userDb.write { it.logCare(plantId, type, at) }, type)
    }

    fun deleteEvent(event: CareEventRow) = attempt {
        userDb.write { it.deleteCareEvent(event.id) }
        PlantMessage.Deleted(event.id, event.type)
    }

    fun undo(message: PlantMessage) = attempt {
        when (message) {
            is PlantMessage.Logged -> userDb.write { it.deleteCareEvent(message.eventId) }
            is PlantMessage.Deleted -> userDb.write { it.restoreCareEvent(message.eventId) }
            else -> Unit
        }
        null
    }

    fun save(nickname: String, location: String) = attempt {
        userDb.write { it.updatePlant(plantId, nickname, location) }
        PlantMessage.Saved
    }

    fun remove(onRemoved: () -> Unit) {
        viewModelScope.launch {
            runCatching { userDb.write { it.deletePlant(plantId) } }
                .onSuccess { onRemoved() }
                .onFailure { _messages.send(PlantMessage.Failed) }
        }
    }
}
