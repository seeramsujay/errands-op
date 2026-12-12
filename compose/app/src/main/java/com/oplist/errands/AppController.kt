package com.oplist.errands

import android.content.Context
import androidx.room.withTransaction
import com.oplist.errands.core.Categories
import com.oplist.errands.core.Constants
import com.oplist.errands.core.GeoPoint
import com.oplist.errands.core.HybridLogicalClock
import com.oplist.errands.data.AppDatabase
import com.oplist.errands.data.SampleData
import com.oplist.errands.engine.GeofenceEngine
import com.oplist.errands.engine.GeofenceHost
import com.oplist.errands.engine.GeofenceStatus
import com.oplist.errands.engine.LayoutLearning
import com.oplist.errands.engine.LocationService
import com.oplist.errands.engine.LocationStart
import com.oplist.errands.engine.OsrmMatrix
import com.oplist.errands.engine.SolverRequest
import com.oplist.errands.engine.VrpSolver
import com.oplist.errands.model.ActiveRoute
import com.oplist.errands.model.ItemStatus
import com.oplist.errands.model.ItemStorePreference
import com.oplist.errands.model.RouteStop
import com.oplist.errands.model.Setting
import com.oplist.errands.model.Store
import com.oplist.errands.model.StoreLayoutEdge
import com.oplist.errands.model.StoreVisit
import com.oplist.errands.model.TodoItem
import com.oplist.errands.model.VisitCheckoff
import com.oplist.errands.sync.HaClient
import com.oplist.errands.sync.HaState
import com.oplist.errands.sync.HaTodoItem
import com.oplist.errands.sync.MutationEngine
import com.oplist.errands.sync.SyncField
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.util.UUID

enum class ThemeMode { SYSTEM, LIGHT, DARK }

data class AppSettings(
    val haUrl: String = "",
    val haEntity: String = Constants.DEFAULT_HA_ENTITY,
    val hasHaToken: Boolean = false,
    val homeLat: Double = Constants.DEFAULT_HOME_LAT,
    val homeLon: Double = Constants.DEFAULT_HOME_LON,
    val homeIsSet: Boolean = false,
    val routingServer: String = "",
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val dynamicColor: Boolean = true,
    val pureBlack: Boolean = false,
)

data class UserFix(val lat: Double, val lon: Double, val accuracy: Double, val timeMs: Long)

private object Keys {
    const val SEEDED = "seeded"
    const val HA_URL = "ha_url"
    const val HA_TOKEN = "ha_token"
    const val HA_ENTITY = "ha_entity"
    const val HOME_LAT = "home_lat"
    const val HOME_LON = "home_lon"
    const val OSRM = "osrm_endpoint"
    const val NODE_ID = "hlc_node_id"
    const val THEME = "theme_mode"
    const val DYNAMIC = "dynamic_color"
    const val BLACK = "pure_black"
}

/**
 * The app's single source of truth: wires the database, Home Assistant sync,
 * route solver, geofence and layout learning together and exposes state as
 * flows for the UI. Lives as long as the process.
 */
class AppController(context: Context) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val db = AppDatabase.create(context)
    private val location = LocationService(context)

    val ha = HaClient(scope)
    private val mutations = MutationEngine(db.items(), db.sync(), ha)
    @Volatile private var routingServer: String? = null
    private val solver = VrpSolver(OsrmMatrix(db.sync(), { routingServer }))

    private val host = object : GeofenceHost {
        override suspend fun stores() = db.stores().all()
        override suspend fun store(id: String) = db.stores().get(id)
        override suspend fun activeVisit() = db.learning().activeVisit()
        override suspend fun saveVisit(visit: StoreVisit) = db.learning().insertVisit(visit)
        override suspend fun finishVisit(visit: StoreVisit) {
            db.learning().updateVisit(visit)
            val changed = LayoutLearning.foldVisit(
                visit.storeId, db.learning().checkoffs(visit.id), db.learning().edges(visit.storeId),
            )
            if (changed.isNotEmpty()) db.learning().upsertEdges(changed)
        }
    }
    val geofence = GeofenceEngine(host, scope)

    // ---- Observable state -------------------------------------------------

    val items: StateFlow<List<TodoItem>> = db.items().observeAll().stateIn(scope, SharingStarted.Eagerly, emptyList())
    val stores: StateFlow<List<Store>> = db.stores().observeAll().stateIn(scope, SharingStarted.Eagerly, emptyList())
    val preferences: StateFlow<List<ItemStorePreference>> =
        db.learning().observePreferences().stateIn(scope, SharingStarted.Eagerly, emptyList())

    val route: StateFlow<ActiveRoute?> = combine(
        db.routes().observeRoute(), db.routes().observeStops(), items, stores,
    ) { record, stops, items, stores ->
        record ?: return@combine null
        val itemById = items.associateBy { it.id }
        val storeById = stores.associateBy { it.id }
        ActiveRoute(record, stops.filter { it.routeId == record.id }.map { s ->
            RouteStop(s, storeById[s.storeId], s.itemIds.mapNotNull(itemById::get))
        })
    }.stateIn(scope, SharingStarted.Eagerly, null)

    val settings: StateFlow<AppSettings> = db.settings().observeAll().map { rows ->
        val m = rows.associate { it.key to it.value }
        val lat = m[Keys.HOME_LAT]?.toDoubleOrNull()
        val lon = m[Keys.HOME_LON]?.toDoubleOrNull()
        AppSettings(
            haUrl = m[Keys.HA_URL].orEmpty(),
            haEntity = m[Keys.HA_ENTITY] ?: Constants.DEFAULT_HA_ENTITY,
            hasHaToken = !m[Keys.HA_TOKEN].isNullOrEmpty(),
            homeLat = lat ?: Constants.DEFAULT_HOME_LAT,
            homeLon = lon ?: Constants.DEFAULT_HOME_LON,
            homeIsSet = lat != null && lon != null,
            routingServer = m[Keys.OSRM].orEmpty(),
            themeMode = runCatching { ThemeMode.valueOf(m[Keys.THEME]!!) }.getOrDefault(ThemeMode.SYSTEM),
            dynamicColor = m[Keys.DYNAMIC] != "0",
            pureBlack = m[Keys.BLACK] == "1",
        )
    }.stateIn(scope, SharingStarted.Eagerly, AppSettings())

    val haState: StateFlow<HaState> get() = ha.state
    val geofenceStatus: StateFlow<GeofenceStatus> get() = geofence.status
    val failedSyncCount = db.sync().observeFailedCount().stateIn(scope, SharingStarted.Eagerly, 0)
    val pendingSyncCount = db.sync().observePendingCount().stateIn(scope, SharingStarted.Eagerly, 0)

    private val _fix = MutableStateFlow<UserFix?>(null)
    val userFix: StateFlow<UserFix?> = _fix.asStateFlow()
    private val _gps = MutableStateFlow(false)
    val gpsTracking: StateFlow<Boolean> = _gps.asStateFlow()
    private val _solving = MutableStateFlow(false)
    val isSolving: StateFlow<Boolean> = _solving.asStateFlow()

    private val _ready = MutableStateFlow(false)
    val ready: StateFlow<Boolean> = _ready.asStateFlow()

    /** One-off messages for a snackbar. */
    val messages = Channel<String>(Channel.BUFFERED)

    fun storeEdges(storeId: String): Flow<List<StoreLayoutEdge>> = db.learning().observeEdges(storeId)
    fun storeVisitCount(storeId: String): Flow<Int> = db.learning().observeVisitCount(storeId)

    // HA work is serialised so snapshots never reconcile concurrently.
    private val syncQueue = Channel<suspend () -> Unit>(Channel.UNLIMITED)

    init {
        scope.launch {
            for (task in syncQueue) runCatching { task() }.onFailure { android.util.Log.w("Errands", "sync", it) }
        }
        scope.launch { ha.state.collect { if (it == HaState.CONNECTED) syncQueue.send { mutations.flush() } } }
        scope.launch { ha.items.collect { snapshot -> syncQueue.send { mutations.reconcile(snapshot) } } }
        scope.launch { initialize() }
    }

    private suspend fun initialize() {
        val s = db.settings()
        if (s.get(Keys.SEEDED) == null) seed()
        mutations.hlc.nodeId = s.get(Keys.NODE_ID) ?: HybridLogicalClock.newNodeId().also { put(Keys.NODE_ID, it) }
        routingServer = s.get(Keys.OSRM)
        ha.configure(s.get(Keys.HA_URL).orEmpty(), s.get(Keys.HA_TOKEN).orEmpty(), s.get(Keys.HA_ENTITY).orEmpty())
        geofence.restore()
        _ready.value = true
        if (ha.isConfigured) ha.connect()
    }

    private suspend fun seed() {
        val now = System.currentTimeMillis()
        db.withTransaction {
            SampleData.stores.forEach { db.stores().upsert(it) }
            db.items().upsertAll(SampleData.items(ha.entityId, now))
            SampleData.preferences.forEach { db.learning().upsertPreference(it) }
            db.learning().upsertEdges(SampleData.edges)
            put(Keys.SEEDED, "1")
        }
    }

    private suspend fun put(key: String, value: String?) {
        if (value == null) db.settings().remove(key) else db.settings().put(Setting(key, value))
    }

    private fun launch(block: suspend () -> Unit) = scope.launch { block() }

    // ---- List operations (human in the loop) ------------------------------

    fun addItem(summary: String, description: String?, category: String, perishable: Boolean) = launch {
        val now = System.currentTimeMillis()
        val item = TodoItem(
            id = UUID.randomUUID().toString(),
            haEntityId = ha.entityId,
            summary = summary.trim(),
            description = description?.trim()?.ifEmpty { null },
            category = category,
            isPerishable = perishable,
            humanOrderIndex = db.items().maxOrder() + 1,
            createdAt = now, updatedAt = now,
        )
        db.items().upsert(item)
        mutations.queue(item.id, SyncField.CREATE, null)
    }

    fun editItem(id: String, summary: String, description: String?, category: String, perishable: Boolean) = launch {
        val item = db.items().get(id) ?: return@launch
        val desc = description?.trim()?.ifEmpty { null }
        val newSummary = summary.trim()
        db.items().upsert(item.copy(summary = newSummary, description = desc, category = category, isPerishable = perishable, updatedAt = System.currentTimeMillis()))
        if (newSummary != item.summary) mutations.queue(id, SyncField.SUMMARY, newSummary)
        if (desc != item.description) mutations.queue(id, SyncField.DESCRIPTION, desc)
    }

    fun togglePin(id: String) = launch {
        val item = db.items().get(id) ?: return@launch
        db.items().upsert(item.copy(isPinned = !item.isPinned, updatedAt = System.currentTimeMillis()))
    }

    /** Inside a store, check-offs also train its walk order and store preference. */
    fun toggleCompleted(id: String) = launch {
        val item = db.items().get(id) ?: return@launch
        val done = !item.isCompleted
        val status = if (done) ItemStatus.COMPLETED else ItemStatus.NEEDS_ACTION
        db.items().upsert(item.copy(status = status, updatedAt = System.currentTimeMillis()))
        val gs = geofence.status.value
        val visit = gs.visit
        if (visit != null) {
            if (done) {
                db.learning().insertCheckoff(VisitCheckoff(UUID.randomUUID().toString(), visit.id, item.id, item.category, System.currentTimeMillis()))
                gs.store?.let { incrementPreference(item.category, it.id) }
            } else db.learning().deleteCheckoff(visit.id, item.id)
        }
        mutations.queue(id, SyncField.STATUS, status)
    }

    private suspend fun incrementPreference(category: String, storeId: String) {
        val existing = db.learning().preference(category, storeId)
        if (existing == null) {
            db.learning().upsertPreference(ItemStorePreference("pref_${category}_$storeId", category, storeId, 1, 0.5))
        } else {
            val count = existing.selectionCount + 1
            db.learning().upsertPreference(existing.copy(selectionCount = count, confidenceScore = (count / (count + 2.0)).coerceIn(0.1, 0.99)))
        }
    }

    fun deleteItem(id: String) = launch {
        val item = db.items().get(id) ?: return@launch
        db.items().delete(id)
        mutations.queue(id, SyncField.DELETED, item.haUid)
    }

    /** Undo for a delete: put it back, re-creating it in HA if the removal already went out. */
    fun restoreItem(item: TodoItem) = launch {
        val stillQueued = SyncField.DELETED in db.sync().pendingFields(item.id)
        if (stillQueued || item.haUid == null) {
            db.sync().discardPending(item.id)
            db.items().upsert(item)
            if (item.haUid == null) mutations.queue(item.id, SyncField.CREATE, null)
        } else {
            val copy = item.copy(haUid = null, updatedAt = System.currentTimeMillis())
            db.items().upsert(copy)
            mutations.queue(copy.id, SyncField.CREATE, null)
        }
    }

    fun clearCompleted() = launch {
        val done = db.items().completed()
        done.forEach { item ->
            db.items().delete(item.id)
            mutations.queue(item.id, SyncField.DELETED, item.haUid)
        }
        if (done.isNotEmpty()) messages.send("Cleared ${done.size} done item${if (done.size == 1) "" else "s"}")
    }

    /**
     * Drag & drop within [visibleIds] (the possibly filtered list on screen).
     * Hidden items keep their slots; visible ones are permuted among theirs.
     */
    fun reorder(visibleIds: List<String>, from: Int, to: Int) = launch {
        if (from !in visibleIds.indices || to !in visibleIds.indices) return@launch
        val reordered = visibleIds.toMutableList().apply { add(to, removeAt(from)) }
        val visible = visibleIds.toSet()
        val it = reordered.iterator()
        val all = db.items().all().map { item -> if (item.id in visible) it.next() else item.id }
        val now = System.currentTimeMillis()
        db.withTransaction { all.forEachIndexed { i, id -> db.items().setOrder(id, i, now) } }
    }

    // ---- Stores -----------------------------------------------------------

    fun saveStore(store: Store) = launch { db.stores().upsert(store) }

    fun deleteStore(id: String) = launch {
        if (geofence.status.value.store?.id == id) geofence.forceExit()
        db.withTransaction {
            db.learning().deletePreferencesFor(id)
            db.learning().deleteEdgesFor(id)
            db.learning().deleteCheckoffsFor(id)
            db.learning().deleteVisitsFor(id)
            db.routes().clear() // a route through a deleted store is stale
            db.items().clearOptimized()
            db.stores().delete(id)
        }
    }

    // ---- Route ("I'm going out") ------------------------------------------

    suspend fun solveRoute(): ActiveRoute {
        _solving.value = true
        try {
            val s = settings.value
            val fix = _fix.value
            val route = withContext(Dispatchers.Default) {
                solver.solve(
                    SolverRequest(
                        originLat = fix?.lat ?: s.homeLat,
                        originLon = fix?.lon ?: s.homeLon,
                        departure = Instant.now(),
                        items = db.items().all(),
                        stores = db.stores().all(),
                        preferences = db.learning().preferences(),
                    )
                )
            }
            db.withTransaction {
                db.routes().replace(route.record, route.stops.map { it.record })
                db.items().clearOptimized()
                route.stops.forEach { stop -> stop.items.forEach { db.items().setOptimized(it.id, stop.sequence) } }
            }
            return route
        } finally {
            _solving.value = false
        }
    }

    fun clearRoute() = launch {
        db.withTransaction { db.routes().clear(); db.items().clearOptimized() }
    }

    /**
     * Pending items to pick at [store] in learned aisle order. Items the route
     * assigned here come first; without a route, everything the store stocks.
     */
    suspend fun inStoreItems(store: Store, all: List<TodoItem>): List<TodoItem> {
        val routed = route.value?.stops?.firstOrNull { it.record.storeId == store.id }?.record?.itemIds?.toSet().orEmpty()
        val candidates = all.filter { i ->
            if (routed.isNotEmpty()) i.id in routed
            else Categories.GENERIC in store.supportedCategories || i.category in store.supportedCategories
        }
        if (candidates.size <= 1) return candidates
        val categories = candidates.map { it.category }.distinct()
        val order = LayoutLearning.walkOrder(categories, db.learning().edges(store.id))
        val rank = order.withIndex().associate { it.value to it.index }
        return candidates.withIndex()
            .sortedWith(compareBy({ rank.getValue(it.value.category) }, { it.index }))
            .map { it.value }
    }

    // ---- Location & geofence ----------------------------------------------

    fun startGps(): LocationStart {
        val result = location.start { fix -> updateLocation(fix.lat, fix.lon, fix.accuracy, fix.timeMs) }
        _gps.value = result == LocationStart.STARTED
        return result
    }

    fun stopGps() { location.stop(); _gps.value = false }

    fun updateLocation(lat: Double, lon: Double, accuracy: Double = 5.0, timeMs: Long = System.currentTimeMillis()) {
        _fix.value = UserFix(lat, lon, accuracy, timeMs)
        launch { geofence.onFix(GeoPoint(lat, lon, accuracy, timeMs)) }
    }

    fun enterStore(store: Store) = launch { geofence.forceEnter(store) }
    fun leaveStore() = launch { geofence.forceExit() }
    fun simulateDriveTo(store: Store) = updateLocation(store.latitude, store.longitude)

    // ---- Settings ---------------------------------------------------------

    fun saveHa(url: String, token: String, entity: String) = launch {
        put(Keys.HA_URL, url.trim())
        if (token.isNotBlank()) put(Keys.HA_TOKEN, token.trim()) // blank = keep saved token
        put(Keys.HA_ENTITY, entity.trim().ifEmpty { Constants.DEFAULT_HA_ENTITY })
        ha.configure(url, db.settings().get(Keys.HA_TOKEN).orEmpty(), entity)
        ha.connect()
    }

    fun disconnectHa() = ha.disconnect()

    fun forgetHa() = launch {
        put(Keys.HA_URL, null); put(Keys.HA_TOKEN, null)
        ha.configure("", "", ha.entityId)
    }

    fun retryFailedSync() = launch { db.sync().retryFailed(); syncQueue.send { mutations.flush() } }

    fun setHome(lat: Double, lon: Double) = launch {
        put(Keys.HOME_LAT, lat.toString()); put(Keys.HOME_LON, lon.toString())
    }

    fun setRoutingServer(url: String) = launch {
        val v = url.trim().ifEmpty { null }
        routingServer = v
        put(Keys.OSRM, v)
    }

    fun setThemeMode(mode: ThemeMode) = launch { put(Keys.THEME, mode.name) }
    fun setDynamicColor(on: Boolean) = launch { put(Keys.DYNAMIC, if (on) "1" else "0") }
    fun setPureBlack(on: Boolean) = launch { put(Keys.BLACK, if (on) "1" else "0") }

    /** Pretend an item was added in Home Assistant (works offline). */
    fun simulateHaAdd(summary: String) = launch {
        val remote = HaTodoItem("sim_${System.currentTimeMillis()}", summary.trim())
        db.items().upsert(mutations.fromRemote(remote, db.items().maxOrder() + 1))
    }

    /** Wipe everything but settings and restore the sample data. */
    fun resetSampleData() = launch {
        geofence.forceExit()
        withContext(Dispatchers.IO) {
            val keep = db.settings().let { s ->
                listOf(Keys.HA_URL, Keys.HA_TOKEN, Keys.HA_ENTITY, Keys.HOME_LAT, Keys.HOME_LON, Keys.OSRM, Keys.NODE_ID, Keys.THEME, Keys.DYNAMIC, Keys.BLACK)
                    .mapNotNull { k -> s.get(k)?.let { Setting(k, it) } }
            }
            db.clearAllTables()
            keep.forEach { db.settings().put(it) }
        }
        seed()
        messages.send("Sample data restored")
    }
}
