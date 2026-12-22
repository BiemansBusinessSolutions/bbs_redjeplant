package nl.redjeplant.app.ui.search

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import nl.redjeplant.app.data.PlantDbStore
import nl.redjeplant.app.ui.draw.PlantDrawings
import nl.redjeplant.core.plantdb.Lang
import nl.redjeplant.core.plantdb.SpeciesFilter
import nl.redjeplant.core.plantdb.SpeciesHit
import java.time.LocalDate

data class SearchState(
    val query: String = "",
    val filters: Set<SpeciesFilter> = emptySet(),
    /** What matches the query and the filters; every plant without a query. */
    val hits: List<SpeciesHit> = emptyList(),
    /** The query that [hits] belong to; null until the first results are there. */
    val answered: String? = null,
    /** Three plants to press before anything is typed; another trio every day. */
    val trio: List<SpeciesHit> = emptyList(),
    val error: Boolean = false,
) {
    /** The first names that match what is typed. Until the first answer is there, [hits] still holds every plant. */
    val names: List<SpeciesHit> get() = if (query.isBlank() || answered.isNullOrBlank()) emptyList() else hits.take(4)
    val best: SpeciesHit? get() = names.firstOrNull()
}

class SearchViewModel(private val plantDb: PlantDbStore, private val drawings: PlantDrawings, private val lang: Lang) : ViewModel() {
    private val _state = MutableStateFlow(SearchState())
    val state: StateFlow<SearchState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            _state.map { it.query to it.filters }.distinctUntilChanged().collectLatest { (query, filters) ->
                if (query.isNotBlank()) delay(120)
                val result = runCatching {
                    val recipes = drawings.recipes()
                    plantDb.use { db ->
                        if (query.isNotBlank()) {
                            db.search(query, lang, filters) to null
                        } else {
                            val all = db.browse(lang, filters)
                            val front = recipes.frontRow.withIndex().associate { (i, name) -> name to i }
                            val trio = if (filters.isEmpty()) {
                                recipes.trios[LocalDate.now().dayOfMonth % recipes.trios.size].mapNotNull { name -> all.find { it.scientificName == name } }
                            } else {
                                null
                            }
                            all.sortedBy { front[it.scientificName] ?: front.size } to trio
                        }
                    }
                }
                _state.update { s ->
                    result.fold(
                        { (hits, trio) -> s.copy(hits = hits, answered = query, trio = trio ?: s.trio, error = false) },
                        { s.copy(error = true) },
                    )
                }
            }
        }
    }

    /** The query is kept while the app runs, so going back from a species shows the same results. */
    fun onQuery(query: String) = _state.update { it.copy(query = query) }

    fun toggle(filter: SpeciesFilter) = _state.update { it.copy(filters = if (filter in it.filters) it.filters - filter else it.filters + filter) }

    fun clear() = _state.update { it.copy(query = "", filters = emptySet()) }

    fun clearFilters() = _state.update { it.copy(filters = emptySet()) }
}
