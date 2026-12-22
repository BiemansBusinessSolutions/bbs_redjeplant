package nl.redjeplant.app.ui.look

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import nl.redjeplant.app.data.PlantDbStore
import nl.redjeplant.app.data.UserDbStore
import nl.redjeplant.app.ui.draw.PlantDrawings
import nl.redjeplant.core.draw.Recipes
import nl.redjeplant.core.plantdb.Lang
import nl.redjeplant.core.plantdb.Species
import nl.redjeplant.core.plantdb.SpeciesHit
import nl.redjeplant.core.userdb.PlantLook
import nl.redjeplant.core.userdb.PlantRow

sealed interface LookState {
    data object Loading : LookState
    data object NotFound : LookState
    data object Error : LookState
    data class Loaded(
        val plant: PlantRow,
        val species: Species?,
        val look: PlantLook,
        val recipes: Recipes,
        /** To find another drawing by the name of its plant. */
        val query: String = "",
        val hits: List<SpeciesHit> = emptyList(),
        /** The last change could not be saved. */
        val failed: Boolean = false,
    ) : LookState
}

/** The pot, the size and the drawing of one plant. Every choice is saved at once. */
class LookViewModel(
    private val userDb: UserDbStore,
    private val plantDb: PlantDbStore,
    private val drawings: PlantDrawings,
    private val plantId: String,
    private val lang: Lang,
) : ViewModel() {
    private val _state = MutableStateFlow<LookState>(LookState.Loading)
    val state: StateFlow<LookState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            _state.value = runCatching {
                val plant = userDb.read { it.getPlant(plantId) } ?: return@runCatching LookState.NotFound
                val species = plant.speciesId?.let { id -> runCatching { plantDb.use { it.species(id, lang) } }.getOrNull() }
                LookState.Loaded(plant, species, plant.look, drawings.recipes())
            }.getOrElse { LookState.Error }
            _state.filterIsInstance<LookState.Loaded>().map { it.query.trim() }.distinctUntilChanged().collectLatest(::search)
        }
    }

    private suspend fun search(query: String) {
        if (query.isNotEmpty()) delay(120)
        val front = drawings.recipes().frontRow
        val hits = runCatching {
            plantDb.use { db ->
                if (query.isNotEmpty()) db.search(query, lang, emptySet()) else
                    db.browse(lang, emptySet()).sortedBy { hit -> front.indexOf(hit.scientificName).let { if (it < 0) front.size else it } }
            }
        }.getOrDefault(emptyList())
        loaded { it.copy(hits = hits.take(SHOWN)) }
    }

    private fun loaded(change: (LookState.Loaded) -> LookState.Loaded) = _state.update { if (it is LookState.Loaded) change(it) else it }

    fun onQuery(query: String) = loaded { it.copy(query = query) }

    /** Shows a change at once; [save] is false while a slider is still moving. */
    fun change(save: Boolean = true, patch: (PlantLook) -> PlantLook) {
        loaded { it.copy(look = patch(it.look)) }
        val look = (state.value as? LookState.Loaded)?.look ?: return
        if (!save) return
        viewModelScope.launch {
            val saved = runCatching { userDb.write { it.setLook(plantId, look) } }.isSuccess
            loaded { it.copy(failed = !saved) }
        }
    }

    private companion object {
        const val SHOWN = 30
    }
}
