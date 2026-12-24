package io.github.seeramsujay.errands.sync

import io.github.seeramsujay.errands.core.Categories
import io.github.seeramsujay.errands.core.Constants
import io.github.seeramsujay.errands.core.HybridLogicalClock
import io.github.seeramsujay.errands.data.ItemDao
import io.github.seeramsujay.errands.data.SyncDao
import io.github.seeramsujay.errands.model.MutationRecord
import io.github.seeramsujay.errands.model.TodoItem
import kotlinx.coroutines.sync.Mutex
import java.util.UUID

/** Fields mirrored to HA. Order, pins, category and perishable stay local. */
object SyncField {
    const val CREATE = "create"
    const val STATUS = "status"
    const val SUMMARY = "summary"
    const val DESCRIPTION = "description"
    /** value = HA uid of the removed item */
    const val DELETED = "deleted"
    val all = setOf(CREATE, STATUS, SUMMARY, DESCRIPTION, DELETED)
}

/**
 * LWW-HLC offline mutation queue. Local edits are stamped with a hybrid
 * logical clock and drained in HLC order whenever HA is reachable. While an
 * item has unsent edits, incoming snapshots don't overwrite it.
 */
class MutationEngine(
    private val items: ItemDao,
    private val sync: SyncDao,
    private val client: HaRemote,
    val hlc: HybridLogicalClock = HybridLogicalClock(),
) {
    private val flushLock = Mutex()
    @Volatile private var flushAgain = false

    suspend fun queue(itemId: String, field: String, value: String?) {
        if (field !in SyncField.all) return
        when (field) {
            SyncField.DELETED -> {
                val dropped = sync.pendingFields(itemId)
                sync.discardPending(itemId)
                // Never reached HA: nothing to remove remotely.
                if (SyncField.CREATE in dropped || value == null) return
            }
            SyncField.CREATE -> Unit
            else -> sync.discardPending(itemId, field)
        }
        sync.enqueue(
            MutationRecord(
                id = UUID.randomUUID().toString(),
                itemId = itemId,
                field = field,
                value = value,
                hlcTimestamp = hlc.now().toString(),
                createdAt = System.currentTimeMillis(),
            )
        )
        if (client.isConnected) flush()
    }

    suspend fun flush() {
        if (!client.isConnected) return
        if (!flushLock.tryLock()) { flushAgain = true; return }
        try {
            do {
                flushAgain = false
                flushOnce()
            } while (flushAgain && client.isConnected)
        } finally {
            flushLock.unlock()
        }
    }

    private suspend fun flushOnce() {
        for (m in sync.pending()) {
            if (!client.isConnected) return
            if (m.field == SyncField.DELETED) {
                record(m, client.removeItem(m.value!!)); continue
            }
            val item = items.get(m.itemId)
            if (item == null) { sync.markSynced(m.id); continue }
            if (m.field == SyncField.CREATE) {
                if (item.haUid != null) { sync.markSynced(m.id); continue }
                // Mark the create as in flight *before* sending: HA may push the
                // snapshot containing the new uid before the call returns.
                items.upsert(item.copy(haCreateSentAt = System.currentTimeMillis()))
                if (!record(m, client.addItem(item.summary))) {
                    items.get(item.id)?.takeIf { it.haUid == null }?.let { items.upsert(it.copy(haCreateSentAt = null)) }
                }
                continue
            }
            val uid = item.haUid ?: continue // arrives with the snapshot after the create
            val res = when (m.field) {
                SyncField.STATUS -> client.updateItem(uid, status = item.status)
                SyncField.SUMMARY -> client.updateItem(uid, rename = item.summary)
                else -> client.updateItem(uid, description = item.description.orEmpty())
            }
            record(m, res)
        }
    }

    private suspend fun record(m: MutationRecord, res: HaResult): Boolean {
        if (res.success) sync.markSynced(m.id)
        else if (client.isConnected) sync.markFailed(m.id, Constants.MAX_MUTATION_RETRIES)
        // Lost the connection mid-call: stays pending without burning a retry.
        return res.success
    }

    /** Merge a full HA snapshot into the local list. */
    suspend fun reconcile(remote: List<HaTodoItem>) {
        val local = items.all().toMutableList()
        val remoteUids = HashSet<String>()
        var nextOrder = (local.maxOfOrNull { it.humanOrderIndex } ?: -1) + 1
        val now = System.currentTimeMillis()

        // Items whose add_item has been sent but whose uid we haven't seen yet,
        // oldest first. Only these may adopt an unknown uid: an item still queued
        // offline must never swallow a same-named item someone else added in HA.
        val awaiting = local.filter { it.haUid == null && it.haCreateSentAt != null }
            .sortedBy { it.haCreateSentAt }.toMutableList()

        for (r in remote) {
            remoteUids += r.uid
            var mine = items.byHaUid(r.uid)
            if (mine == null) {
                val match = awaiting.firstOrNull { it.summary.trim().equals(r.summary.trim(), ignoreCase = true) }
                if (match != null) {
                    awaiting.remove(match)
                    mine = match.copy(haUid = r.uid, haCreateSentAt = null)
                    items.upsert(mine)
                }
            }
            if (mine == null) {
                items.upsert(fromRemote(r, nextOrder++)); continue
            }
            if (sync.pendingCount(mine.id) > 0) continue
            if (mine.summary != r.summary || mine.status != r.status ||
                (r.description != null && mine.description != r.description)
            ) {
                items.upsert(mine.copy(summary = r.summary, status = r.status, description = r.description ?: mine.description, updatedAt = now))
            }
        }
        // Removed in HA and not edited here since.
        for (item in items.all()) {
            val uid = item.haUid ?: continue
            if (uid in remoteUids || item.haEntityId != client.entityId) continue
            if (sync.pendingCount(item.id) > 0) continue
            items.delete(item.id)
        }
        if (client.isConnected) flush()
    }

    /** HA only knows a summary: guess category and perishability from it. */
    fun fromRemote(r: HaTodoItem, order: Int): TodoItem {
        val c = Categories.classify(r.summary)
        val now = System.currentTimeMillis()
        return TodoItem(
            id = UUID.randomUUID().toString(),
            haEntityId = client.entityId,
            haUid = r.uid,
            summary = r.summary,
            description = r.description,
            category = c.id,
            isPerishable = c.perishableByDefault,
            status = r.status,
            humanOrderIndex = order,
            createdAt = now,
            updatedAt = now,
        )
    }
}
