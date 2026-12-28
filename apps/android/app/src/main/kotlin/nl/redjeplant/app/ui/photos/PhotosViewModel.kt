package nl.redjeplant.app.ui.photos

import androidx.compose.runtime.mutableStateMapOf
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import nl.redjeplant.app.data.PhotoVotes
import nl.redjeplant.app.data.PlantDbStore
import nl.redjeplant.core.plantdb.Lang
import nl.redjeplant.core.plantdb.Species
import nl.redjeplant.core.plantdb.SpeciesImage

sealed interface PhotosState {
    data object Loading : PhotosState
    data object NotFound : PhotosState
    /** [photos]: best liked first. The order stays while people vote. */
    data class Loaded(val species: Species, val photos: List<SpeciesImage>) : PhotosState
}

class PhotosViewModel(plantDb: PlantDbStore, private val votes: PhotoVotes, id: String, lang: Lang) : ViewModel() {
    private val _state = MutableStateFlow<PhotosState>(PhotosState.Loading)
    val state: StateFlow<PhotosState> = _state.asStateFlow()
    private val pressed = mutableStateMapOf<String, Int>()

    init {
        viewModelScope.launch {
            // Its own job: a slow server must not hold up the photos.
            val scores = viewModelScope.async { votes.scores(id) }
            val species = runCatching { plantDb.use { it.species(id, lang) } }.getOrNull()
            val known = withTimeoutOrNull(2_000) { scores.await() }.orEmpty()
            _state.value = species?.let { s -> PhotosState.Loaded(s, s.images.sortedByDescending { known[it.id] ?: 0 }) } ?: PhotosState.NotFound
        }
    }

    fun mine(photo: String): Int = pressed[photo] ?: votes.mine(photo)

    /** Pressing the same thumb again takes the vote back. */
    fun vote(photo: String, vote: Int, onFailed: () -> Unit) {
        val before = mine(photo)
        val now = if (before == vote) 0 else vote
        pressed[photo] = now
        viewModelScope.launch {
            if (!votes.vote(photo, now)) {
                pressed[photo] = before
                onFailed()
            }
        }
    }
}
