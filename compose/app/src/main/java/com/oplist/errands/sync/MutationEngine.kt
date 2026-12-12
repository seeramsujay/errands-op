package com.oplist.errands.sync

import com.oplist.errands.core.Categories
import com.oplist.errands.core.Constants
import com.oplist.errands.core.HybridLogicalClock
import com.oplist.errands.data.ItemDao
import com.oplist.errands.data.SyncDao
import com.oplist.errands.model.MutationRecord
import com.oplist.errands.model.TodoItem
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
    private val client: HaClient,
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
                if (item.haUid != null) sync.markSynced(m.id) else record(m, client.addItem(item.summary))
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

    private suspend fun record(m: MutationRecord, res: HaResult) {
        if (res.success) sync.markSynced(m.id)
        else if (client.isConnected) sync.markFailed(m.id, Constants.MAX_MUTATION_RETRIES)
        // Lost the connection mid-call: stays pending without burning a retry.
    }

    /** Merge a full HA snapshot into the local list. */
    suspend fun reconcile(remote: List<HaTodoItem>) {
        val local = items.all().toMutableList()
        val remoteUids = HashSet<String>()
        var nextOrder = (local.maxOfOrNull { it.humanOrderIndex } ?: -1) + 1
        val now = System.currentTimeMillis()

        for (r in remote) {
            remoteUids += r.uid
            var mine = items.byHaUid(r.uid)
            if (mine == null) {
                // An item we added comes back with HA's uid: adopt it by name.
                val match = local.firstOrNull { it.haUid == null && it.summary.trim().equals(r.summary.trim(), ignoreCase = true) }
                if (match != null) {
                    mine = match.copy(haUid = r.uid)
                    local.remove(match)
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
