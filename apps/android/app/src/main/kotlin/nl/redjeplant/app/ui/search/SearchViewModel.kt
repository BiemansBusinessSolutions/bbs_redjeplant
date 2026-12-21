package nl.redjeplant.app.ui.search

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import nl.redjeplant.app.data.PlantDbStore
import nl.redjeplant.core.plantdb.Lang
import nl.redjeplant.core.plantdb.SpeciesHit

data class SearchState(
    val query: String = "",
    val hits: List<SpeciesHit> = emptyList(),
    /** True once the current query has results (possibly none). */
    val searched: Boolean = false,
    val error: Boolean = false,
)

@OptIn(FlowPreview::class)
class SearchViewModel(private val plantDb: PlantDbStore, private val lang: Lang) : ViewModel() {
    private val _state = MutableStateFlow(SearchState())
    val state: StateFlow<SearchState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            _state.map { it.query }.distinctUntilChanged().debounce(150).collect { query ->
                val result = runCatching { plantDb.use { it.search(query, lang) } }
                _state.update { s ->
                    if (s.query != query) s
                    else result.fold({ s.copy(hits = it, searched = true, error = false) }, { s.copy(error = true) })
                }
            }
        }
    }

    /** The query is kept while the app runs, so going back from a species shows the same results. */
    fun onQuery(query: String) = _state.update { it.copy(query = query, searched = it.query == query && it.searched) }
}
