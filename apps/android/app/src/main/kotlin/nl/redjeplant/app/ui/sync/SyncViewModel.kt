package nl.redjeplant.app.ui.sync

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import java.security.GeneralSecurityException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import nl.redjeplant.app.R
import nl.redjeplant.app.data.UserDbStore
import nl.redjeplant.app.sync.SyncAttention
import nl.redjeplant.app.sync.SyncManager
import nl.redjeplant.app.sync.SyncOffer
import nl.redjeplant.app.sync.SyncState
import nl.redjeplant.app.sync.SyncStatus
import nl.redjeplant.core.sync.Pairing
import nl.redjeplant.core.sync.PlantCode
import nl.redjeplant.core.sync.SyncException

/** A text to show, with the word it is about. */
data class SyncProblem(@StringRes val text: Int, val word: String? = null)

/** What the user is asked to confirm. */
enum class SyncQuestion { REPLACE, STOP, DELETE, REMOVE }

/** The QR code that this phone shows to get the plant code from a device that syncs. */
class PairCode(val names: List<String>, internal val pairing: Pairing = Pairing(), internal val since: Long = System.nanoTime()) {
    val link: String get() = pairing.link
}

/** A new device that showed its QR code here: the two plants that it shows as well. */
data class NewDevice(val names: List<String>, val key: ByteArray, val done: Boolean = false)

/** Connecting this phone: with a QR code that another device scans, or with the plant code: name by name, pasted, or from a link. */
data class JoinState(
    val names: List<String> = emptyList(),
    /** Where the next name goes: at the end, or where one was taken away. */
    val place: Int = 0,
    val typed: String = "",
    val suggestions: List<String> = emptyList(),
    /** There is a garden with this code. Connecting needs a press of its own, because it puts the plants of two devices together. */
    val found: ByteArray? = null,
    /** Not with a link: that has the code already. */
    val pair: PairCode? = null,
    /** Nobody scanned it for a long time. */
    val pairOver: Boolean = false,
) {
    val complete: Boolean get() = names.size == PlantCode.LENGTH
}

data class SyncScreenState(
    val offer: SyncOffer? = null,
    /** Null: not entering a code. */
    val join: JoinState? = null,
    /** The names of the own code. */
    val names: List<String> = emptyList(),
    val link: String? = null,
    val shown: Boolean = false,
    val asking: SyncQuestion? = null,
    /** The device that [SyncQuestion.REMOVE] is about. */
    val removing: String? = null,
    val newDevice: NewDevice? = null,
    val busy: Boolean = false,
    val problem: SyncProblem? = null,
)

/** The sync screen. The same steps as apps/web/src/routes/sync/+page.svelte and JoinCode.svelte. */
class SyncViewModel(private val sync: SyncManager, private val code: PlantCode, private val userDb: UserDbStore) : ViewModel() {
    private val _state = MutableStateFlow(SyncScreenState())
    val state: StateFlow<SyncScreenState> = _state.asStateFlow()
    val syncState: StateFlow<SyncState> = sync.state

    init {
        viewModelScope.launch {
            sync.state.collect { s ->
                _state.update { it.copy(names = s.entropy?.let(code::names).orEmpty(), link = s.entropy?.let(code::link)) }
            }
        }
    }

    /** For every time that the screen opens. */
    fun look() {
        if (_state.value.offer == SyncOffer.ALL) return
        viewModelScope.launch { _state.update { it.copy(offer = sync.offer()) } }
    }

    /** The user saw why sync stopped here. */
    override fun onCleared() = sync.seen()

    /** With the code in [text], when it has one, or the key of a new device. */
    fun openLink(text: String) {
        if (share(PlantCode.LINK + text.substringAfter('#'))) return
        val words = PlantCode.words(text)
        if (words.size < 2) return
        _state.update { it.copy(join = JoinState(), newDevice = null, problem = null, asking = null) }
        take(words)
    }

    // --- Connecting a new device: here, or this one ---

    /** Asks about the new device whose QR code this is; false for another code. */
    private fun share(link: String): Boolean {
        val key = Pairing.read(link) ?: return false
        _state.update { it.copy(newDevice = NewDevice(Pairing.names(key, code), key), problem = null, asking = null) }
        return true
    }

    /** What the camera saw on a device that syncs: only the QR code of a new device is of use. */
    fun scannedNew(text: String?) {
        if (text == null || !share(text)) problem(SyncProblem(R.string.sync_scan_none))
    }

    fun answer() {
        val new = _state.value.newDevice ?: return
        run {
            sync.answer(new.key)
            _state.update { it.copy(newDevice = new.copy(done = true)) }
        }
    }

    fun closeNew() = _state.update { it.copy(newDevice = null, problem = null) }

    /** What the camera saw on this new phone: the code of a device that shows it. */
    fun scannedCode(text: String?) {
        val reading = text?.let(code::read) as? PlantCode.Reading.Good ?: return problem(SyncProblem(R.string.sync_scan_none))
        received(reading.entropy)
    }

    private fun newPair() = Pairing().let { PairCode(Pairing.names(it.publicKey, code), it) }

    fun pairAgain() {
        update { it.copy(pair = newPair(), pairOver = false) }
        watchPair()
    }

    private var waiting: Job? = null

    /** Asks for an answer to the QR code, as long as it is on the screen. */
    fun watchPair() {
        waiting?.cancel()
        waiting = viewModelScope.launch {
            while (isActive) {
                val pair = _state.value.join?.pair ?: return@launch
                val past = (System.nanoTime() - pair.since) / 1_000_000_000
                if (past > PAIR_TIME) return@launch update { it.copy(pairOver = true) }
                delay(if (past < 120) 2_000 else 5_000)
                val entropy = try {
                    sync.received(pair.pairing) ?: continue
                } catch (_: GeneralSecurityException) {
                    return@launch update { it.copy(pairOver = true) }
                }
                if (_state.value.join?.pair === pair) received(entropy)
                return@launch
            }
        }
    }

    fun hidePair() { waiting?.cancel() }

    /** The code came from the other device. A phone without plants has nothing to ask. */
    private fun received(entropy: ByteArray) {
        val names = code.names(entropy)
        update { JoinState(names, names.size, pair = newPair()) }
        run(unknown = R.string.sync_join_none) {
            sync.find(entropy)
            if (userDb.read { it.listPlants() }.isEmpty()) {
                sync.join(entropy)
                leave()
            } else {
                found(names, entropy)
            }
        }
    }

    fun enter() = _state.update { it.copy(join = JoinState(pair = newPair()), problem = null, asking = null) }
    fun leave() = _state.update { it.copy(join = null, problem = null) }

    fun type(text: String) {
        val words = PlantCode.words(text)
        update { it.copy(typed = text, suggestions = code.suggest(text).take(4)) }
        // A pasted code, or a space after a name.
        if (words.size > 1 || (words.size == 1 && text.last() in " ,-\n" && code.find(words[0]) != null)) take(words)
    }

    fun submit() = take(PlantCode.words(_state.value.join?.typed.orEmpty()))

    fun pick(name: String) = take(listOf(name))

    fun remove(index: Int) = update { it.copy(names = it.names.filterIndexed { i, _ -> i != index }, place = index, found = null) }

    fun clear() = update { JoinState(pair = it.pair?.let { newPair() }) }

    private fun update(change: (JoinState) -> JoinState) = _state.update { s -> s.copy(join = s.join?.let(change), problem = null) }

    private fun take(words: List<String>) {
        for (word in words) {
            val join = _state.value.join ?: return
            if (join.complete) break
            val name = code.find(word) ?: join.suggestions.singleOrNull()?.takeIf { words.size == 1 }
            if (name == null) {
                update { it.copy(typed = word, suggestions = code.suggest(word).take(4)) }
                return problem(SyncProblem(R.string.sync_join_unknown, word))
            }
            update {
                val names = it.names.take(it.place) + name + it.names.drop(it.place)
                it.copy(names = names, place = names.size)
            }
        }
        if (words.isNotEmpty()) update { it.copy(typed = "", suggestions = emptyList()) }
        if (_state.value.join?.complete == true) find()
    }

    /** Checks the code, here and then at the server. */
    fun find() {
        val names = _state.value.join?.names ?: return
        val reading = code.read(names.joinToString(" ")) as? PlantCode.Reading.Good
            ?: return problem(SyncProblem(R.string.sync_join_check))
        run(unknown = R.string.sync_join_none) {
            sync.find(reading.entropy)
            found(names, reading.entropy)
        }
    }

    /** Unless a name was taken away in the meantime. */
    private fun found(names: List<String>, entropy: ByteArray) =
        _state.update { s -> if (s.join?.names == names) s.copy(join = s.join.copy(found = entropy)) else s }

    fun join() {
        val entropy = _state.value.join?.found ?: return
        run {
            sync.join(entropy)
            leave()
        }
    }

    /** Whether a code can be entered now, and not only after stopping with the present one. */
    fun canJoin(s: SyncState) = s.status == SyncStatus.OFF || s.attention == SyncAttention.GONE

    fun start() = run { sync.start() }
    fun keep() = run { sync.keep() }
    fun now() { sync.refresh() }
    fun show() = _state.update { it.copy(shown = !it.shown) }
    fun ask(question: SyncQuestion?, device: String? = null) = _state.update { it.copy(asking = question, removing = device, problem = null) }

    fun confirm() {
        val question = _state.value.asking ?: return
        run {
            when (question) {
                SyncQuestion.REPLACE -> sync.replace()
                SyncQuestion.STOP -> sync.stop()
                SyncQuestion.DELETE -> sync.delete()
                SyncQuestion.REMOVE -> _state.value.removing?.let { sync.remove(it) }
            }
            _state.update { it.copy(asking = null, shown = false) }
        }
    }

    /** Makes a code that nothing was paid for go away again. */
    fun drop() = run { sync.delete() }

    fun failed() = problem(SyncProblem(R.string.sync_error_failed))

    private fun problem(problem: SyncProblem) = _state.update { it.copy(problem = problem) }

    private fun run(@StringRes unknown: Int = R.string.sync_error_failed, action: suspend () -> Unit) {
        if (_state.value.busy) return
        _state.update { it.copy(busy = true, problem = null) }
        viewModelScope.launch {
            try {
                action()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                problem(SyncProblem(textOf((e as? SyncException)?.code, unknown)))
            } finally {
                _state.update { it.copy(busy = false) }
            }
        }
    }

    @StringRes
    private fun textOf(error: String?, @StringRes unknown: Int): Int = when (error) {
        SyncException.OFFLINE -> R.string.sync_error_offline
        SyncException.TRY_TOMORROW -> R.string.sync_error_try_tomorrow
        SyncException.SUBSCRIPTION_RENEWS -> R.string.sync_delete_renews
        SyncException.SUBSCRIPTION_REQUIRED -> R.string.sync_replace_needs
        SyncException.ANSWERED -> R.string.sync_error_answered
        SyncException.UNKNOWN_GARDEN -> unknown
        else -> R.string.sync_error_failed
    }

    private companion object {
        /** In seconds. */
        const val PAIR_TIME = 15 * 60
    }
}
