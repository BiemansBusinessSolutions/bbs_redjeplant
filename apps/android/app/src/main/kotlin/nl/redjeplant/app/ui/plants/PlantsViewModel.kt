package nl.redjeplant.app.ui.plants

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import nl.redjeplant.app.data.PlantDbStore
import nl.redjeplant.app.data.UserDbStore
import nl.redjeplant.core.plantdb.Lang
import nl.redjeplant.core.userdb.PlantRow

/** A plant with the names to show: its nickname, else the species' name; null name means unknown species. */
data class PlantCard(val plant: PlantRow, val name: String?, val scientificName: String?)

sealed interface PlantsState {
    data object Loading : PlantsState
    data object Error : PlantsState
    data class Loaded(val plants: List<PlantCard>) : PlantsState
}

class PlantsViewModel(private val userDb: UserDbStore, private val plantDb: PlantDbStore, private val lang: Lang) : ViewModel() {
    private val _state = MutableStateFlow<PlantsState>(PlantsState.Loading)
    val state: StateFlow<PlantsState> = _state.asStateFlow()

    init {
        viewModelScope.launch { userDb.revision.collect { load() } }
    }

    private suspend fun load() {
        _state.value = runCatching {
            val plants = userDb.read { it.listPlants() }
            val speciesIds = plants.mapNotNull { it.speciesId }.toSet()
            // Species names come from the plant DB; only open it when there is something to name.
            val species = if (speciesIds.isEmpty()) emptyMap() else runCatching {
                plantDb.use { db -> speciesIds.associateWith { db.species(it, lang) } }
            }.getOrDefault(emptyMap())
            PlantsState.Loaded(plants.map { p ->
                val s = p.speciesId?.let { species[it] }
                PlantCard(p, p.nickname ?: s?.primaryName, s?.scientificName)
            })
        }.getOrElse { PlantsState.Error }
    }
}
