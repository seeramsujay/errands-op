package io.github.seeramsujay.errands

import io.github.seeramsujay.errands.core.UrlPolicy
import io.github.seeramsujay.errands.data.Backup
import io.github.seeramsujay.errands.data.BackupItem
import io.github.seeramsujay.errands.data.BackupStore
import io.github.seeramsujay.errands.data.ItemDao
import io.github.seeramsujay.errands.data.SyncDao
import io.github.seeramsujay.errands.model.MatrixCacheEntry
import io.github.seeramsujay.errands.model.MutationRecord
import io.github.seeramsujay.errands.model.Store
import io.github.seeramsujay.errands.model.TodoItem
import io.github.seeramsujay.errands.sync.HaRemote
import io.github.seeramsujay.errands.sync.HaResult
import io.github.seeramsujay.errands.sync.HaTodoItem
import io.github.seeramsujay.errands.sync.MutationEngine
import io.github.seeramsujay.errands.sync.SyncField
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private class FakeItems : ItemDao {
    val rows = linkedMapOf<String, TodoItem>()
    private val flow = MutableStateFlow<List<TodoItem>>(emptyList())
    private fun emit() { flow.value = rows.values.toList() }
    override fun observeAll(): Flow<List<TodoItem>> = flow
    override suspend fun all() = rows.values.sortedBy { it.humanOrderIndex }
    override suspend fun get(id: String) = rows[id]
    override suspend fun byHaUid(uid: String) = rows.values.firstOrNull { it.haUid == uid }
    override suspend fun upsert(item: TodoItem) { rows[item.id] = item; emit() }
    override suspend fun upsertAll(items: List<TodoItem>) { items.forEach { rows[it.id] = it }; emit() }
    override suspend fun delete(id: String) { rows.remove(id); emit() }
    override suspend fun maxOrder() = rows.values.maxOfOrNull { it.humanOrderIndex } ?: -1
    override suspend fun setOrder(id: String, index: Int, now: Long) { rows[id]?.let { rows[id] = it.copy(humanOrderIndex = index, updatedAt = now) } }
    override suspend fun deleteCompletedLocal() { rows.values.removeAll { it.isCompleted && it.haUid == null } }
    override suspend fun completed() = rows.values.filter { it.isCompleted }
}

private class FakeSync : SyncDao {
    val rows = linkedMapOf<String, MutationRecord>()
    private val flow = MutableStateFlow(0)
    override suspend fun enqueue(m: MutationRecord) { rows[m.id] = m }
    override suspend fun pendingFields(itemId: String) = rows.values.filter { it.itemId == itemId && it.status == "pending" }.map { it.field }
    override suspend fun discardPending(itemId: String) { rows.values.removeAll { it.itemId == itemId && it.status == "pending" } }
    override suspend fun discardPending(itemId: String, field: String) { rows.values.removeAll { it.itemId == itemId && it.field == field && it.status == "pending" } }
    override suspend fun pending() = rows.values.filter { it.status == "pending" }.sortedBy { it.hlcTimestamp }
    override suspend fun pendingCount(itemId: String) = rows.values.count { it.itemId == itemId && it.status == "pending" }
    override fun observePendingCount(): Flow<Int> = flow
    override suspend fun markSynced(id: String) { rows.remove(id) }
    override suspend fun markFailed(id: String, maxRetries: Int) {
        rows[id]?.let { val n = it.retryCount + 1; rows[id] = it.copy(retryCount = n, status = if (n >= maxRetries) "failed" else "pending") }
    }
    override fun observeFailedCount(): Flow<Int> = flow.map { rows.values.count { it.status == "failed" } }
    override suspend fun retryFailed() {}
    override suspend fun cached(origin: String, dest: String): MatrixCacheEntry? = null
    override suspend fun cache(e: MatrixCacheEntry) {}
}

/** In-memory Home Assistant list. */
private class FakeHa(var connected: Boolean = true) : HaRemote {
    val remote = mutableListOf<HaTodoItem>()
    var nextUid = 1
    override val isConnected get() = connected
    override val entityId = "todo.shopping_list"
    override suspend fun addItem(summary: String): HaResult {
        if (!connected) return HaResult(false)
        remote += HaTodoItem("uid-${nextUid++}", summary); return HaResult(true)
    }
    override suspend fun updateItem(uid: String, rename: String?, status: String?, description: String?) = HaResult(true)
    override suspend fun removeItem(uid: String): HaResult { remote.removeAll { it.uid == uid }; return HaResult(true) }
}

class AdoptionTest {
    private fun item(id: String, summary: String, order: Int) =
        TodoItem(id = id, haEntityId = "todo.shopping_list", summary = summary, humanOrderIndex = order, createdAt = 0, updatedAt = 0)

    @Test fun ownCreateIsAdoptedNotDuplicated() = runBlocking {
        val items = FakeItems(); val sync = FakeSync(); val ha = FakeHa()
        val engine = MutationEngine(items, sync, ha)
        items.upsert(item("a", "Milk", 0))
        engine.queue("a", SyncField.CREATE, null) // flushes: add_item sent
        assertNotNull(items.get("a")!!.haCreateSentAt)
        engine.reconcile(ha.remote.toList())
        assertEquals(1, items.rows.size)
        assertEquals("uid-1", items.get("a")!!.haUid)
        assertNull(items.get("a")!!.haCreateSentAt)
    }

    @Test fun offlineItemDoesNotSwallowSameNamedRemoteItem() = runBlocking {
        val items = FakeItems(); val sync = FakeSync(); val ha = FakeHa(connected = false)
        val engine = MutationEngine(items, sync, ha)
        items.upsert(item("mine", "Milk", 0))
        engine.queue("mine", SyncField.CREATE, null) // queued, nothing sent
        // Meanwhile someone else adds their own "milk" in Home Assistant.
        ha.remote += HaTodoItem("theirs", "milk")
        ha.connected = true
        engine.reconcile(ha.remote.toList()) // reconcile, then flush sends our create
        val theirs = items.byHaUid("theirs")
        assertNotNull(theirs)
        assertTrue("their item must be a separate row", theirs!!.id != "mine")
        engine.reconcile(ha.remote.toList())
        assertEquals(2, items.rows.size)
        assertEquals(setOf("theirs", "uid-1"), items.rows.values.mapNotNull { it.haUid }.toSet())
    }

    @Test fun twoSameNamedCreatesAdoptOldestFirst() = runBlocking {
        val items = FakeItems(); val sync = FakeSync(); val ha = FakeHa()
        val engine = MutationEngine(items, sync, ha)
        items.upsert(item("first", "Eggs", 0)); engine.queue("first", SyncField.CREATE, null)
        Thread.sleep(2)
        items.upsert(item("second", "Eggs", 1)); engine.queue("second", SyncField.CREATE, null)
        engine.reconcile(ha.remote.toList())
        assertEquals(2, items.rows.size)
        assertEquals("uid-1", items.get("first")!!.haUid)
        assertEquals("uid-2", items.get("second")!!.haUid)
    }

    @Test fun failedCreateClearsInFlightMarker() = runBlocking {
        val items = FakeItems(); val sync = FakeSync()
        val ha = object : HaRemote by FakeHa() {
            override suspend fun addItem(summary: String) = HaResult(false, "boom")
        }
        val engine = MutationEngine(items, sync, ha)
        items.upsert(item("a", "Milk", 0))
        engine.queue("a", SyncField.CREATE, null)
        assertNull(items.get("a")!!.haCreateSentAt)
        engine.reconcile(listOf(HaTodoItem("x", "Milk")))
        assertNull("unsent item must not adopt", items.get("a")!!.haUid)
    }
}

class UrlPolicyTest {
    @Test fun lanHostsMayUseCleartext() {
        listOf(
            "http://192.168.1.20:8123", "http://10.0.0.5:8123", "http://172.20.1.1", "http://127.0.0.1:5000",
            "http://homeassistant.local:8123", "http://ha.lan", "http://homeassistant:8123", "http://[fd00::1]:8123",
            "http://100.101.102.103:8123", "ws://localhost:8123/api/websocket", "192.168.0.2:8123",
        ).forEach { assertNull(it, UrlPolicy.cleartextProblem(it)) }
    }

    @Test fun publicHostsNeedTls() {
        listOf("http://router.project-osrm.org", "http://8.8.8.8", "http://172.32.0.1", "ws://ha.example.com/api/websocket", "http://[2001:db8::1]")
            .forEach { assertNotNull(it, UrlPolicy.cleartextProblem(it)) }
        assertNull(UrlPolicy.cleartextProblem("https://ha.example.com"))
        assertNull(UrlPolicy.cleartextProblem("wss://ha.example.com/api/websocket"))
    }
}

class BackupTest {
    @Test fun roundTrips() {
        val b = Backup(
            exportedAt = 1,
            items = listOf(BackupItem.of(TodoItem(id = "a", haEntityId = "todo.x", summary = "Milk", humanOrderIndex = 0, createdAt = 1, updatedAt = 2))),
            stores = listOf(BackupStore.of(Store(id = "s", name = "Corner", latitude = 1.0, longitude = 2.0, supportedCategories = listOf("dairy")))),
            preferences = emptyList(), layoutEdges = emptyList(), settings = mapOf("home_lat" to "1.0"),
        )
        val back = Backup.decode(b.encode())
        assertEquals(b, back)
        assertEquals("Milk", back.items.single().toModel().summary)
        assertFalse(b.encode().contains("token"))
    }
}
