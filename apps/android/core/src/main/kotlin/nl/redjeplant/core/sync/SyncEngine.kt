package nl.redjeplant.core.sync

import nl.redjeplant.core.userdb.PictureStep
import nl.redjeplant.core.userdb.PulledRecord
import nl.redjeplant.core.userdb.PushedRecord
import nl.redjeplant.core.userdb.SyncStore
import nl.redjeplant.core.userdb.UserRepo

/** The user DB for a round of sync. Each call is short, so that the user can go on in the meantime. */
interface SyncDb {
    fun <T> use(block: (UserRepo) -> T): T

    /** Something from another device came in: screens have to read again. */
    fun changed()
}

/**
 * One round of sync (shared/sync/SPEC.md §5): pull, merge, push, and get the pictures.
 * A port of apps/web/src/lib/sync/engine.ts; keep the two in step. Blocking: not for the main thread.
 */
class SyncEngine(private val db: SyncDb, private val api: SyncApi, private val keys: GardenKeys) {
    /** Returns what the server said about the garden. Without an active subscription it only pulls. [greet] hears of the garden before anything else happens. */
    fun round(greet: (GardenInfo) -> Unit = {}): GardenInfo {
        repeat(MAX_TRIES) { attempt ->
            val garden = api.garden()
            if (attempt == 0) greet(garden)
            val settings = db.use { it.sync.settings() }
            val epoch = settings[SyncStore.EPOCH]
            if (epoch != null && (epoch != garden.epoch || since(settings) > garden.seq)) db.use { it.sync.startOver() }
            try {
                pull(garden.epoch)
                if (garden.subscription.state != Subscription.State.ACTIVE || push(garden.epoch)) {
                    getPictures()
                    return garden
                }
            } catch (e: SyncException) {
                // The server lost its memory just now: the next try finds that out by itself.
                if (e.code != SyncException.START_OVER) throw e
            }
        }
        throw SyncException(SyncException.BUSY)
    }

    private fun since(settings: Map<String, String>) = settings[SyncStore.SINCE]?.toLong() ?: 0

    private fun pull(epoch: String) {
        var since = since(db.use { it.sync.settings() })
        do {
            val page = api.pull(epoch, since)
            val records = page.records.map { PulledRecord(it.name, it.version, keys.openRecord(it.name.hexToBytes(), it.version, it.data)) }
            if (db.use { it.sync.apply(records, epoch, page.next) }) db.changed()
            since = page.next
        } while (page.more)
        if (db.use { it.sync.settle() }) db.changed()
    }

    /** False when another device was first with one of the records: pull, and try again. */
    private fun push(epoch: String): Boolean {
        while (true) {
            val pending = db.use { it.sync.pending(BATCH) }
            if (pending.isEmpty()) return true
            val batch = mutableListOf<SyncApi.Change>()
            var bytes = 0
            for (record in pending) {
                if (record.picture == PictureStep.STORE) {
                    db.use { it.getPhoto(record.id) }?.let { picture ->
                        val name = keys.photoName(record.id)
                        api.storePhoto(name.toHex(), keys.sealPhoto(name, picture.jpeg))
                    }
                }
                val name = keys.recordName(record.id)
                val data = keys.sealRecord(name, record.base + 1, record.json)
                if (bytes + data.size > BATCH_BYTES) break
                bytes += data.size
                batch += SyncApi.Change(name.toHex(), record.base, data)
            }
            val sent = batch.map { it.name }.zip(pending).toMap()
            val stored = api.push(epoch, batch).filter { it.ok }.mapNotNull { result ->
                val record = sent[result.name] ?: return@mapNotNull null
                if (record.picture == PictureStep.DELETE) api.deletePhoto(keys.photoName(record.id).toHex())
                PushedRecord(record.id, result.version, record.hlc)
            }
            db.use { it.sync.pushed(stored) }
            if (stored.size < batch.size) return false
        }
    }

    private fun getPictures() {
        for (id in db.use { it.sync.missingPictures() }) {
            val name = keys.photoName(id)
            val data = try {
                api.photo(name.toHex())
            } catch (e: SyncException) {
                // Deleted on another device a moment ago; the next pull brings that.
                if (e.code == "no_photo") continue
                throw e
            }
            val jpeg = keys.openPhoto(name, data)
            if (db.use { it.sync.storePicture(id, jpeg) }) db.changed()
        }
    }

    private companion object {
        const val MAX_TRIES = 5
        /** The server takes 200 records and 4 MiB of data at once. */
        const val BATCH = 200
        const val BATCH_BYTES = 3_500_000
    }
}
