package nl.redjeplant.app.ui.identify

import android.graphics.Bitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import nl.redjeplant.app.data.PlantDbStore
import nl.redjeplant.app.data.PlantIdentifier
import nl.redjeplant.app.data.PlantPhoto
import nl.redjeplant.app.data.UserDbStore
import nl.redjeplant.core.plantdb.Lang
import nl.redjeplant.core.plantdb.SpeciesHit
import nl.redjeplant.core.plantdb.SpeciesImage

data class Candidate(val hit: SpeciesHit, val image: SpeciesImage?)

data class IdentifyState(
    val photo: Bitmap? = null,
    /** The most likely plants, best first; null while the app is looking. */
    val candidates: List<Candidate>? = null,
    /** The first candidate is probably right. */
    val sure: Boolean = false,
    val error: Boolean = false,
)

class IdentifyViewModel(
    private val photo: PlantPhoto,
    private val identifier: PlantIdentifier,
    private val plantDb: PlantDbStore,
    private val userDb: UserDbStore,
    private val lang: Lang,
) : ViewModel() {
    private val _state = MutableStateFlow(IdentifyState())
    val state: StateFlow<IdentifyState> = _state.asStateFlow()
    private var job: Job? = null

    init {
        look()
    }

    /** Identifies the photo that was just taken or chosen. */
    fun look() {
        job?.cancel()
        _state.value = IdentifyState()
        job = viewModelScope.launch {
            try {
                val bitmap = photo.read(PlantIdentifier.PHOTO_SIDE)
                _state.update { it.copy(photo = bitmap) }
                val matches = identifier.identify(bitmap)
                val found = plantDb.use { db -> db.named(matches.best.map { it.scientificName }, lang) }.map { (hit, image) -> Candidate(hit, image) }
                val sure = matches.sure && found.firstOrNull()?.hit?.scientificName == matches.best.first().scientificName
                _state.update { it.copy(candidates = found, sure = sure) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                _state.update { it.copy(error = true) }
            }
        }
    }

    /** Adds a plant that is not in the guide, and hands over its id. */
    fun addOwn(name: String, onAdded: (String) -> Unit) {
        viewModelScope.launch {
            runCatching { userDb.write { it.addPlant(null, name) } }.onSuccess(onAdded)
        }
    }

    override fun onCleared() = photo.delete()
}
