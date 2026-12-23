package nl.redjeplant.app.ui.species

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import nl.redjeplant.app.data.PlantDbStore
import nl.redjeplant.app.data.UserDbStore
import nl.redjeplant.core.check.checkPlant
import nl.redjeplant.core.plantdb.Lang
import nl.redjeplant.core.plantdb.Species

sealed interface SpeciesState {
    data object Loading : SpeciesState
    data object NotFound : SpeciesState
    data object Error : SpeciesState
    data class Loaded(val species: Species, /** The plant DB has a plant check for it. */ val canCheck: Boolean) : SpeciesState
}

class SpeciesViewModel(plantDb: PlantDbStore, private val userDb: UserDbStore, private val id: String, lang: Lang) : ViewModel() {
    private val _state = MutableStateFlow<SpeciesState>(SpeciesState.Loading)
    val state: StateFlow<SpeciesState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            _state.value = runCatching {
                plantDb.use { db -> db.species(id, lang)?.let { SpeciesState.Loaded(it, db.checkPlant(id, lang) != null) } ?: SpeciesState.NotFound }
            }.getOrDefault(SpeciesState.Error)
        }
    }

    /** Adds this species to My plants and hands over the new plant's id. */
    fun addToMyPlants(onAdded: (String) -> Unit) {
        viewModelScope.launch {
            runCatching { userDb.write { it.addPlant(id) } }.onSuccess(onAdded)
        }
    }
}
