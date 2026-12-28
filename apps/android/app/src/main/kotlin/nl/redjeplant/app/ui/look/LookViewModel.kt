package nl.redjeplant.app.ui.look

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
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
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import nl.redjeplant.app.data.PlantCutter
import nl.redjeplant.app.data.PlantDbStore
import nl.redjeplant.app.data.PlantPhoto
import nl.redjeplant.app.data.UserDbStore
import nl.redjeplant.app.ui.draw.OwnPhotos
import nl.redjeplant.app.ui.draw.PlantDrawings
import nl.redjeplant.core.care.Reminders
import nl.redjeplant.core.draw.Recipes
import nl.redjeplant.core.plantdb.Lang
import nl.redjeplant.core.plantdb.Species
import nl.redjeplant.core.plantdb.SpeciesHit
import nl.redjeplant.core.userdb.Picture
import nl.redjeplant.core.userdb.PlantLook
import nl.redjeplant.core.userdb.PlantRow
import nl.redjeplant.core.userdb.ReminderRow

sealed interface LookState {
    class Before(val plant: PlantRow, val species: Species?, val reminders: List<ReminderRow>)

    data object Loading : LookState
    data object NotFound : LookState
    data object Error : LookState
    data class Loaded(
        val plant: PlantRow,
        val species: Species?,
        val look: PlantLook,
        val recipes: Recipes,
        val photoId: String?,
        /** Its photo, with which part of it is the plant. */
        val picture: Picture? = null,
        /** The app is looking for the plant in the photo, or for the part that was tapped. */
        val cutting: Boolean = false,
        /** No plant was found in the photo. */
        val notFound: Boolean = false,
        /** The cut-outs before the last taps. */
        val before: List<ByteArray> = emptyList(),
        /** The photo that was just deleted, until another one comes in its place. */
        val removed: Picture? = null,
        /** The new photo could not be read. */
        val badPhoto: Boolean = false,
        /** To find another drawing by the name of its plant. */
        val query: String = "",
        val hits: List<SpeciesHit> = emptyList(),
        /** To find the species that this plant is after all. */
        val speciesQuery: String = "",
        val speciesHits: List<SpeciesHit> = emptyList(),
        /** The plant when this screen opened, to go back to its species. */
        val was: Before? = null,
        /** The last change could not be saved. */
        val failed: Boolean = false,
        /** The name and the place were saved. */
        val renamed: Boolean = false,
    ) : LookState
}

/** The pot, the size, the photo and the drawing of one plant. Every choice is saved at once. */
class LookViewModel(
    private val userDb: UserDbStore,
    private val plantDb: PlantDbStore,
    private val drawings: PlantDrawings,
    private val photo: PlantPhoto,
    private val ownPhotos: OwnPhotos,
    private val cutter: PlantCutter,
    private val plantId: String,
    private val lang: Lang,
) : ViewModel() {
    private val _state = MutableStateFlow<LookState>(LookState.Loading)
    val state: StateFlow<LookState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            _state.value = runCatching {
                val plant = userDb.read { it.getPlant(plantId) } ?: return@runCatching LookState.NotFound
                val species = species(plant.speciesId)
                val was = LookState.Before(plant, species, userDb.read { it.listReminders(plantId) })
                LookState.Loaded(plant, species, plant.look, drawings.recipes(), plant.photoId, plant.photoId?.let { id -> userDb.read { it.getPhoto(id) } }, was = was)
            }.getOrElse { LookState.Error }
            launch { _state.filterIsInstance<LookState.Loaded>().map { it.speciesQuery.trim() }.distinctUntilChanged().collectLatest(::searchSpecies) }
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

    private suspend fun species(id: String?): Species? = id?.let { runCatching { plantDb.use { db -> db.species(it, lang) } }.getOrNull() }

    /** Another species is a rare correction, so its list waits for a name. */
    private suspend fun searchSpecies(query: String) {
        if (query.isNotEmpty()) delay(120)
        val hits = if (query.isEmpty()) emptyList() else runCatching { plantDb.use { it.search(query, lang, emptySet()) } }.getOrDefault(emptyList())
        loaded { it.copy(speciesHits = hits.take(SHOWN)) }
    }

    fun onSpeciesQuery(query: String) = loaded { it.copy(speciesQuery = query) }

    private val speciesChanges = Mutex()

    /** Another species for this plant, or the one it had when this screen opened. Everything that was logged stays. */
    fun setSpecies(speciesId: String?) {
        viewModelScope.launch {
            speciesChanges.withLock {
                val species = species(speciesId)
                val s = state.value as? LookState.Loaded ?: return@withLock
                val was = s.was ?: return@withLock
                if (speciesId == s.plant.speciesId) return@withLock
                val back = speciesId == was.plant.speciesId
                val drawing = if (back) was.plant.look.drawing else null
                loaded { it.copy(plant = it.plant.copy(speciesId = speciesId), species = species, look = it.look.copy(drawing = drawing)) }
                val saved = runCatching {
                    userDb.write {
                        if (back) {
                            it.setSpecies(plantId, speciesId, drawing, was.reminders.associate { r -> r.kind to r.intervalDays }, was.plant.rhythmSince)
                        } else {
                            it.setSpecies(plantId, speciesId, drawing, Reminders.afterSpecies(was.plant, was.species?.care, was.reminders, species?.care, s.look))
                        }
                    }
                }.isSuccess
                loaded { it.copy(failed = !saved) }
            }
        }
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

    fun rename(nickname: String, location: String) {
        viewModelScope.launch {
            val saved = runCatching { userDb.write { it.updatePlant(plantId, nickname, location); it.getPlant(plantId) } }.getOrNull()
            loaded { if (saved == null) it.copy(failed = true) else it.copy(plant = saved, renamed = true, failed = false) }
        }
    }

    /** Keeps the photo that was just taken or chosen. */
    fun onPhoto() = photoChange {
        val picture = runCatching { photo.picture() }.getOrNull()
        photo.delete()
        if (picture == null) loaded { it.copy(badPhoto = true) } else {
            store(picture)
            cut()
        }
    }

    /** Deletes the photo; [restorePhoto] brings it back as long as this screen is open. */
    fun removePhoto() = photoChange {
        val id = (state.value as? LookState.Loaded)?.photoId ?: return@photoChange
        val picture = userDb.write { repo -> repo.getPhoto(id).also { repo.removePhoto(plantId) } }
        loaded { it.copy(photoId = null, picture = null, removed = picture, notFound = false, before = emptyList(), look = it.look.copy(shownAs = null)) }
    }

    fun restorePhoto() = photoChange { (state.value as? LookState.Loaded)?.removed?.let { store(it) } }

    private suspend fun store(picture: Picture) {
        val id = userDb.write { it.setPhoto(plantId, picture) }
        val shownAs = if (picture.cutout != null) PlantLook.CUTOUT else PlantLook.FRAMED
        seen = null
        loaded { it.copy(photoId = id, picture = picture, removed = null, notFound = false, before = emptyList(), look = it.look.copy(shownAs = shownAs)) }
    }

    /** Shows the plant without its background. */
    fun showCutout() {
        val state = state.value as? LookState.Loaded ?: return
        if (state.picture?.cutout != null) change { it.copy(shownAs = PlantLook.CUTOUT) } else photoChange { cut() }
    }

    /** Adds what was tapped to the cut-out, or takes it away; at fractions of the photo's width and height. */
    fun tapPhoto(x: Double, y: Double) = photoChange {
        val cutout = (state.value as? LookState.Loaded)?.picture?.cutout ?: return@photoChange
        val next = cutting { cutter.tap(it, cutout, x, y) } ?: return@photoChange
        // Taking everything away would leave nothing to show.
        if (next.contentEquals(cutout) || next.all { it == 0.toByte() }) return@photoChange
        keep(next)
        loaded { it.copy(before = it.before + cutout) }
    }

    fun undoTap() = photoChange {
        val before = (state.value as? LookState.Loaded)?.before?.lastOrNull() ?: return@photoChange
        keep(before)
        loaded { it.copy(before = it.before.dropLast(1)) }
    }

    /** What the model remembers of the photo on this screen. */
    private var seen: PlantCutter.Seen? = null

    private suspend fun cut() {
        // The photo in its frame is there whatever happens here.
        val cutout = runCatching { cutting(cutter::cut) }.getOrElse { if (it is CancellationException) throw it else null }
        if (cutout == null) loaded { it.copy(notFound = true) } else keep(cutout)
    }

    private suspend fun <T> cutting(action: suspend (PlantCutter.Seen) -> T): T? {
        val picture = (state.value as? LookState.Loaded)?.picture ?: return null
        loaded { it.copy(cutting = true, notFound = false) }
        return try {
            action(seen ?: cutter.look(picture.jpeg).also { seen = it })
        } finally {
            loaded { it.copy(cutting = false) }
        }
    }

    private suspend fun keep(cutout: ByteArray) {
        val state = state.value as? LookState.Loaded ?: return
        val (id, picture) = (state.photoId ?: return) to (state.picture ?: return)
        userDb.write { it.setCutout(plantId, id, cutout) }
        ownPhotos.changed(id)
        loaded { it.copy(picture = Picture(picture.jpeg, picture.width, picture.height, cutout), look = it.look.copy(shownAs = PlantLook.CUTOUT)) }
    }

    private val photoChanges = Mutex()

    private fun photoChange(action: suspend () -> Unit) {
        viewModelScope.launch {
            loaded { it.copy(badPhoto = false) }
            val saved = photoChanges.withLock { runCatching { action() } }.isSuccess
            loaded { it.copy(failed = !saved) }
        }
    }

    private companion object {
        const val SHOWN = 30
    }
}
