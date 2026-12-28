package nl.redjeplant.app.sync

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import nl.redjeplant.app.billing.GardenAnswer
import nl.redjeplant.app.billing.PaidGarden
import nl.redjeplant.app.data.UserDbStore
import nl.redjeplant.core.sync.Device
import nl.redjeplant.core.sync.GardenInfo
import nl.redjeplant.core.sync.GardenKeys
import nl.redjeplant.core.sync.Pairing
import nl.redjeplant.core.sync.PlantCode
import nl.redjeplant.core.sync.Subscription
import nl.redjeplant.core.sync.SyncApi
import nl.redjeplant.core.sync.SyncDb
import nl.redjeplant.core.sync.SyncEngine
import nl.redjeplant.core.sync.SyncException
import nl.redjeplant.core.sync.SyncHttp
import nl.redjeplant.core.sync.toHex
import nl.redjeplant.core.userdb.UserRepo
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.IOException
import java.time.Instant
import java.time.LocalDate

/** What the server can do now. */
enum class SyncOffer {
    /** No answer, or no sync at all. */
    NONE,
    /** Only for a garden that is paid for elsewhere. */
    JOIN,
    ALL,
}

enum class SyncStatus { LOADING, OFF, ON }

/** What the user has to do something about; an error of the network solves itself. */
enum class SyncAttention { REMOVED, GONE, LAPSED, FULL }

data class SyncState(
    val status: SyncStatus = SyncStatus.LOADING,
    /** The code, as 14 bytes, for [PlantCode.names]. */
    val entropy: ByteArray? = null,
    /** Whether the user said to have kept the code. Until then there is nothing to pay. */
    val kept: Boolean = false,
    /** What the server last said. */
    val garden: GardenInfo? = null,
    /** All devices of the garden, this phone first; empty until the server told. */
    val devices: List<Device> = emptyList(),
    /** Another device removed this phone. */
    val removed: Boolean = false,
    val running: Boolean = false,
    /** Why the last round failed: a code of [SyncException]. */
    val problem: String? = null,
    val last: Instant? = null,
) {
    val attention: SyncAttention?
        get() = when {
            status == SyncStatus.OFF && removed -> SyncAttention.REMOVED
            status != SyncStatus.ON -> null
            problem == SyncException.UNKNOWN_GARDEN -> SyncAttention.GONE
            problem == SyncException.FULL -> SyncAttention.FULL
            garden?.subscription?.state == Subscription.State.LAPSED -> SyncAttention.LAPSED
            else -> null
        }
}

/**
 * Sync on this phone: whether it is on, with which code, and when a round runs (shared/sync/SPEC.md §5, §7 and §8).
 * A port of apps/web/src/lib/sync/state.svelte.ts; keep the two in step.
 */
class SyncManager(
    private val userDb: UserDbStore,
    private val http: SyncHttp,
    private val secrets: Secrets,
    /** Reminders came in, for the daily check. */
    private val onReminders: () -> Unit,
    /** What the other devices call this phone. */
    private val name: String,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val deriveRoot: (ByteArray) -> ByteArray = GardenKeys::deriveRoot,
) : PaidGarden {
    private val scope = CoroutineScope(SupervisorJob() + io)
    private val _state = MutableStateFlow(SyncState())
    val state: StateFlow<SyncState> = _state.asStateFlow()

    /** Held by whatever changes the garden or talks to it for a round. */
    private val turn = Mutex()
    private var keys: GardenKeys? = null
    /** The id of this phone in the garden. */
    private var device = ""
    /** The token of the garden that this one takes over from. */
    private var old: String? = null
    private var retry: Job? = null
    private var failures = 0
    /** [UserDbStore.ownChanges] when the last good round began. */
    @Volatile private var taken = 0

    /** Whether the user changed something that no round has sent. */
    val hasNews: Boolean get() = state.value.status == SyncStatus.ON && userDb.ownChanges.value != taken

    private val db = object : SyncDb {
        override fun <T> use(block: (UserRepo) -> T): T = runBlocking { userDb.read(block) }
        override fun changed() {
            userDb.changedBySync()
            if (use { it.listReminders().isNotEmpty() }) onReminders()
        }
    }

    init {
        scope.launch { turn.withLock { load() } }
        @OptIn(FlowPreview::class)
        scope.launch { userDb.ownChanges.drop(1).debounce(AFTER_CHANGE).collect { sync() } }
    }

    private fun api(token: String) = SyncApi(token, http)

    private fun load() {
        val s = db.use { it.sync.settings() }
        val entropy = s[CODE]?.let(secrets::unlock)
        val root = s[ROOT]?.let(secrets::unlock)
        if (entropy == null || root == null) {
            keys = null
            old = null
            _state.value = SyncState(SyncStatus.OFF, removed = s[REMOVED] == "1")
            return
        }
        // Sync that started before devices had an id.
        device = s[DEVICE] ?: Device.newId().also { id -> db.use { it.sync.set(DEVICE to id) } }
        keys = GardenKeys(root)
        old = s[OLD]?.let(secrets::unlock)?.decodeToString()
        _state.value = SyncState(SyncStatus.ON, entropy, s[KEPT] == "1", last = s[LAST]?.let(Instant::parse))
    }

    private suspend fun <T> alone(block: suspend () -> T): T {
        retry?.cancel()
        return withContext(io) { turn.withLock { block() } }
    }

    private class Opened(val settings: Map<String, String?>, val api: SyncApi)

    private fun open(entropy: ByteArray): Opened {
        val root = deriveRoot(entropy)
        return Opened(mapOf(CODE to secrets.lock(entropy), ROOT to secrets.lock(root)), api(GardenKeys(root).token))
    }

    private fun switch(settings: Map<String, String?>, garden: GardenInfo? = null) {
        db.use { it.sync.startOver(SETTINGS.associateWith { null } + settings) }
        load()
        _state.update { it.copy(garden = garden) }
    }

    /** A new garden with a new code. Nothing leaves the phone before there is a subscription. */
    suspend fun start() = alone {
        val new = open(PlantCode.newEntropy())
        val garden = new.api.create()
        switch(new.settings + (DEVICE to Device.newId()), garden)
    }

    /** Looks whether there is a garden with this code. Throws a [SyncException] `unknown_garden` when there is none. */
    suspend fun find(entropy: ByteArray): GardenInfo = withContext(io) { open(entropy).api.garden() }

    /** Puts the plants on this phone and those of a garden together. */
    suspend fun join(entropy: ByteArray) {
        alone {
            val new = open(entropy)
            val garden = new.api.garden()
            switch(new.settings + mapOf(KEPT to "1", DEVICE to Device.newId()), garden)
        }
        sync()
    }

    suspend fun keep() {
        alone {
            db.use { it.sync.set(KEPT to "1") }
            _state.update { it.copy(kept = true) }
        }
        scope.launch { sync() }
    }

    /** Another code for the same plants, and the subscription goes along. Other devices need the new code after this. */
    suspend fun replace() {
        sync()
        state.value.problem?.let { throw SyncException(it) }
        if (state.value.garden?.subscription?.state != Subscription.State.ACTIVE) throw SyncException(SyncException.SUBSCRIPTION_REQUIRED)
        alone {
            val before = keys!!.token
            val new = open(PlantCode.newEntropy())
            new.api.create()
            // From here the new code is safe on this phone; every round first finishes the move.
            switch(new.settings + mapOf(OLD to secrets.lock(before.toByteArray()), DEVICE to device))
        }
        sync()
    }

    /** Only this phone stops; its plants stay, and so does the garden. */
    suspend fun stop() = alone {
        val token = keys?.tokenOf(device)
        val goodbye = scope.launch { token?.let { runCatching { api(it).removeDevice(device) } } }
        withTimeoutOrNull(GOODBYE) { goodbye.join() }
        switch(emptyMap())
    }

    /** Shuts out another device: it forgets the code as soon as it asks the server something. */
    suspend fun remove(id: String) = withContext(io) {
        api(token()).removeDevice(id)
        _state.update { s -> s.copy(devices = s.devices.filter { it.id != id }) }
    }

    /** Gives the code to a new device that showed its [publicKey] in a QR code. */
    suspend fun answer(publicKey: ByteArray) = withContext(io) {
        val entropy = state.value.entropy ?: throw IOException("sync is off")
        api(token()).answerPairing(Pairing.id(publicKey).toHex(), Pairing.seal(publicKey, entropy))
        // By then it is in the list.
        scope.launch {
            delay(AFTER_ANSWER)
            sync()
        }
    }

    /** What another device sent for [pairing]: the code, or null as long as there is nothing. Without a connection there is nothing. */
    suspend fun received(pairing: Pairing): ByteArray? = withContext(io) {
        try {
            api("").pairing(Pairing.id(pairing.publicKey).toHex())
        } catch (_: SyncException) {
            null
        }?.let(pairing::open)
    }

    /** The user read that this phone was removed. */
    fun seen() {
        if (state.value.removed) scope.launch {
            turn.withLock {
                db.use { it.sync.set(REMOVED to null) }
                _state.update { it.copy(removed = false) }
            }
        }
    }

    /** Deletes what is on the server, and stops. The plants stay on every device. */
    suspend fun delete() = alone {
        old?.let { ignoreGone { api(it).delete() } }
        ignoreGone { api(keys!!.tokenOf(device)).delete() }
        switch(emptyMap())
    }

    /** False when that garden is not there any more. */
    private fun ignoreGone(request: () -> Unit): Boolean = try {
        request()
        true
    } catch (e: SyncException) {
        if (e.code != SyncException.UNKNOWN_GARDEN) throw e
        false
    }

    /** One round. Never throws: [SyncState.problem] says what went wrong. */
    suspend fun sync() = withContext(io) {
        turn.withLock {
            val keys = keys ?: return@withLock
            retry?.cancel()
            _state.update { it.copy(running = true) }
            val changes = userDb.ownChanges.value
            try {
                val garden = round(keys)
                val now = Instant.now()
                db.use { it.sync.set(LAST to now.toString()) }
                failures = 0
                taken = changes
                _state.update { it.copy(garden = garden, problem = null, last = now) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if ((e as? SyncException)?.code == SyncException.DEVICE_REMOVED) return@withLock switch(mapOf(REMOVED to "1"))
                _state.update { it.copy(problem = (e as? SyncException)?.code ?: "unexpected") }
                if (state.value.attention != SyncAttention.GONE) later()
            } finally {
                _state.update { it.copy(running = false) }
            }
        }
    }

    private fun later() {
        val wait = RETRY shl failures.coerceAtMost(5)
        failures++
        retry = scope.launch {
            delay(wait)
            // Not as a part of this job: the round cancels it.
            scope.launch { sync() }
        }
    }

    private fun round(keys: GardenKeys): GardenInfo {
        val api = api(keys.tokenOf(device))
        // The garden that this one takes over from may be gone already, when the last answer got lost.
        old?.let { if (!ignoreGone { api.takeOver(it) }) forgetOld() }
        val garden = SyncEngine(db, api, keys).round { greet(api, keys, it) }
        old?.takeIf { garden.subscription.state == Subscription.State.ACTIVE }?.let {
            ignoreGone { api(it).delete() }
            forgetOld()
        }
        return garden
    }

    /** Reads who else is there, and tells the others about this phone when that changed or was another day. */
    private fun greet(api: SyncApi, keys: GardenKeys, garden: GardenInfo) {
        val own = Device(device, name, "android", LocalDate.now())
        val said = garden.devices[device]?.let { runCatching { Device.read(device, keys.openDevice(device, it)) }.getOrNull() }
        if (said != own) {
            try {
                api.describeDevice(keys.sealDevice(device, own.json()))
            } catch (e: SyncException) {
                // The plants matter more than the list.
                if (e.code == SyncException.DEVICE_REMOVED) throw e
            }
        }
        _state.update { it.copy(devices = Device.all(garden, keys, own)) }
    }

    private fun forgetOld() {
        db.use { it.sync.set(OLD to null) }
        old = null
    }

    /** For when the app opens. */
    fun refresh() {
        scope.launch { sync() }
    }

    /** Whether sync can be shown to who does not use it. */
    suspend fun offer(): SyncOffer = withContext(io) {
        try {
            val answer = http.send("GET", "/v1/billing/google", "", null, null)
            when {
                answer.status != 200 -> SyncOffer.NONE
                Json.parseToJsonElement(answer.body.decodeToString()).jsonObject["available"]?.jsonPrimitive?.booleanOrNull == true -> SyncOffer.ALL
                else -> SyncOffer.JOIN
            }
        } catch (_: IOException) {
            SyncOffer.NONE
        } catch (_: IllegalArgumentException) {
            SyncOffer.NONE // Not from us: a Wi-Fi sign-in page.
        }
    }

    /** For reminders: what other devices did, unless that takes too long. */
    suspend fun fresh() {
        withTimeoutOrNull(FRESH) { scope.launch { sync() }.join() }
    }

    // --- For a payment (shared/sync/SPEC.md §6) ---

    override suspend fun billingRef(): String = withContext(io) {
        state.value.garden?.billingRef ?: try {
            api(token()).garden().billingRef
        } catch (e: SyncException) {
            throw IOException(e)
        }
    }

    override suspend fun post(path: String, json: String): GardenAnswer = withContext(io) {
        val answer = http.send("POST", path, token(), json.toByteArray(), "application/json")
        GardenAnswer(answer.status, answer.body.decodeToString())
    }

    private suspend fun token(): String = turn.withLock { keys?.tokenOf(device) } ?: throw IOException("sync is off")

    private companion object {
        const val CODE = "sync_code"
        const val ROOT = "sync_root"
        const val KEPT = "sync_kept"
        const val OLD = "sync_old"
        const val LAST = "sync_last"
        const val DEVICE = "sync_device"
        const val REMOVED = "sync_removed"
        val SETTINGS = listOf(CODE, ROOT, KEPT, OLD, LAST, DEVICE, REMOVED)
        /** Waits this long after a change, so that a few in a row go together. */
        const val AFTER_CHANGE = 4_000L
        /** After an error, and then ever longer. */
        const val RETRY = 30_000L
        const val FRESH = 20_000L
        const val AFTER_ANSWER = 10_000L
        /** Stopping does not wait longer than this for the server. */
        const val GOODBYE = 4_000L
    }
}
