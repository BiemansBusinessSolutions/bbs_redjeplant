package nl.redjeplant.app.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import nl.redjeplant.app.data.LegalStore
import nl.redjeplant.app.data.PlantDbStore
import nl.redjeplant.app.sync.SyncManager
import nl.redjeplant.app.sync.SyncOffer
import nl.redjeplant.app.sync.SyncState
import nl.redjeplant.core.legal.LegalDetails

data class SettingsState(
    val legal: LegalDetails? = null,
    /** The version of the plant data in use. */
    val plantData: String? = null,
    val sync: SyncState = SyncState(),
    /** Whether to show sync to who does not use it. */
    val syncOffered: Boolean = false,
)

class SettingsViewModel(
    legal: LegalStore,
    plantDb: PlantDbStore,
    private val sync: SyncManager,
) : ViewModel() {
    private val _state = MutableStateFlow(SettingsState())
    val state: StateFlow<SettingsState> = _state.asStateFlow()

    init {
        viewModelScope.launch { sync.state.collect { s -> _state.update { it.copy(sync = s) } } }
        viewModelScope.launch { legal.details.collect { details -> _state.update { it.copy(legal = details) } } }
        viewModelScope.launch { runCatching { plantDb.manifest().dataVersion }.onSuccess { v -> _state.update { it.copy(plantData = v) } } }
    }

    /** For every time that the screen opens: there may have been no connection before. */
    fun look() {
        if (_state.value.syncOffered) return
        viewModelScope.launch { _state.update { it.copy(syncOffered = sync.offer() != SyncOffer.NONE) } }
    }
}
