package nl.redjeplant.app.ui.settings

import android.content.ContentResolver
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import nl.redjeplant.app.data.LegalStore
import nl.redjeplant.app.data.PlantDbStore
import nl.redjeplant.app.data.UserDbStore
import nl.redjeplant.app.sync.SyncManager
import nl.redjeplant.app.sync.SyncOffer
import nl.redjeplant.app.sync.SyncState
import nl.redjeplant.core.legal.LegalDetails
import nl.redjeplant.core.userdb.BackupException
import nl.redjeplant.core.userdb.RestoreResult
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream

/** How the last backup action ended. */
sealed interface BackupOutcome {
    data object Saved : BackupOutcome
    data class Restored(val result: RestoreResult, val reminders: Boolean) : BackupOutcome
    data object NotABackup : BackupOutcome
    data object TooNew : BackupOutcome
    data object Failed : BackupOutcome
}

/** A file the user picked, waiting for a yes. */
class PendingRestore(val name: String, val json: ByteArray)

data class SettingsState(
    val busy: Boolean = false,
    val outcome: BackupOutcome? = null,
    val pending: PendingRestore? = null,
    val legal: LegalDetails? = null,
    /** The version of the plant data in use. */
    val plantData: String? = null,
    val sync: SyncState = SyncState(),
    /** Whether to show sync to who does not use it. */
    val syncOffered: Boolean = false,
)

class SettingsViewModel(
    private val userDb: UserDbStore,
    private val files: ContentResolver,
    legal: LegalStore,
    plantDb: PlantDbStore,
    private val sync: SyncManager,
    /** Called when a restore brought reminders, to start the daily check. */
    private val onReminders: () -> Unit,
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

    /** Writes a backup into the document that the user just created. */
    fun save(to: Uri) = run {
        val out = withContext(Dispatchers.IO) { files.openOutputStream(to, "wt") } ?: throw IOException("no output")
        out.bufferedWriter().use { writer -> userDb.read { it.exportBackup(writer) } }
        BackupOutcome.Saved
    }

    /** Reads the picked document; nothing changes until [restore]. */
    fun pick(from: Uri) = run {
        val picked = withContext(Dispatchers.IO) {
            val bytes = (files.openInputStream(from) ?: throw IOException("no input")).use(::readLimited)
            bytes?.let { PendingRestore(nameOf(from), it) }
        } ?: return@run BackupOutcome.NotABackup
        _state.update { it.copy(pending = picked) }
        null
    }

    fun cancelRestore() = _state.update { it.copy(pending = null) }

    fun restore() {
        val pending = _state.value.pending ?: return
        cancelRestore()
        run {
            val (result, reminders) = userDb.write { it.importBackup(pending.json.inputStream()) to it.listReminders().isNotEmpty() }
            if (reminders) onReminders()
            BackupOutcome.Restored(result, reminders)
        }
    }

    private fun run(action: suspend () -> BackupOutcome?) {
        if (_state.value.busy) return
        _state.update { it.copy(busy = true, outcome = null) }
        viewModelScope.launch {
            val outcome = try {
                action()
            } catch (e: CancellationException) {
                throw e
            } catch (e: BackupException) {
                if (e.reason == BackupException.Reason.TOO_NEW) BackupOutcome.TooNew else BackupOutcome.NotABackup
            } catch (_: Exception) {
                BackupOutcome.Failed
            } catch (_: OutOfMemoryError) {
                BackupOutcome.Failed
            }
            _state.update { it.copy(busy = false, outcome = outcome) }
        }
    }

    private fun nameOf(uri: Uri): String = runCatching {
        files.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
    }.getOrNull() ?: uri.lastPathSegment.orEmpty()

    /** Null when the file is larger than any backup. */
    private fun readLimited(input: InputStream): ByteArray? {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val read = input.read(buffer)
            if (read < 0) return out.toByteArray()
            out.write(buffer, 0, read)
            if (out.size() > MAX_BYTES) return null
        }
    }

    private companion object {
        const val MAX_BYTES = 100 * 1024 * 1024
    }
}
