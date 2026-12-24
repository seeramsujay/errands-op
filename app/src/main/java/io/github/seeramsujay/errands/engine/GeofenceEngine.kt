package io.github.seeramsujay.errands.engine

import io.github.seeramsujay.errands.core.Constants
import io.github.seeramsujay.errands.core.GeoPoint
import io.github.seeramsujay.errands.core.Haversine
import io.github.seeramsujay.errands.core.KalmanGpsFilter
import io.github.seeramsujay.errands.model.Store
import io.github.seeramsujay.errands.model.StoreVisit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

enum class GeofencePhase { OUTSIDE, PENDING_ENTRY, INSIDE, PENDING_EXIT }

data class GeofenceStatus(
    val phase: GeofencePhase = GeofencePhase.OUTSIDE,
    val store: Store? = null,
    val visit: StoreVisit? = null,
    /** Seconds of the entry dwell completed so far. */
    val dwellSeconds: Int = 0,
) {
    val isInside get() = phase == GeofencePhase.INSIDE || phase == GeofencePhase.PENDING_EXIT
}

/** Persistence the geofence needs; implemented by the repository, faked in tests. */
interface GeofenceHost {
    suspend fun stores(): List<Store>
    suspend fun store(id: String): Store?
    suspend fun activeVisit(): StoreVisit?
    suspend fun saveVisit(visit: StoreVisit)
    /** Visit closed: persist and learn from its check-offs. */
    suspend fun finishVisit(visit: StoreVisit)
}

/**
 * Dual-ring hysteresis geofence. Inner ring = the store's radius, needs a
 * continuous dwell to enter; outer ring = 2× that, needs a continuous stay
 * outside to exit. Timing uses fix timestamps plus [tick], driven by a 1 Hz
 * ticker in the app and by explicit times in tests.
 */
class GeofenceEngine(
    private val host: GeofenceHost,
    private val scope: CoroutineScope? = null,
    private val clock: () -> Long = System::currentTimeMillis,
    private val filter: KalmanGpsFilter = KalmanGpsFilter(),
) {
    private val _status = MutableStateFlow(GeofenceStatus())
    val status: StateFlow<GeofenceStatus> = _status.asStateFlow()

    private val mutex = Mutex()
    private var pendingSince: Long? = null
    private var ticker: Job? = null

    companion object {
        fun inner(s: Store) = s.geofenceRadiusMeters
        fun outer(s: Store) = s.geofenceRadiusMeters * Constants.OUTER_TO_INNER
    }

    /** Resume (or close) a visit left open when the app was last stopped. */
    suspend fun restore(maxAgeMs: Long = 3 * 3600_000L) = mutex.withLock {
        val visit = host.activeVisit() ?: return@withLock
        val store = host.store(visit.storeId)
        if (store == null || clock() - visit.entryTimestamp > maxAgeMs) {
            host.finishVisit(visit.copy(exitTimestamp = visit.entryTimestamp + 30 * 60_000L))
            return@withLock
        }
        _status.value = GeofenceStatus(GeofencePhase.INSIDE, store, visit)
    }

    suspend fun onFix(raw: GeoPoint) = mutex.withLock {
        val p = filter.process(raw) ?: return@withLock
        val t = raw.timeMs
        fun dist(s: Store) = Haversine.distance(p.lat, p.lon, s.latitude, s.longitude)
        val st = _status.value
        when (st.phase) {
            GeofencePhase.OUTSIDE -> maybeStartEntry(::dist, t)
            GeofencePhase.PENDING_ENTRY -> {
                val store = st.store!!
                if (dist(store) > inner(store)) {
                    stopPending()
                    _status.value = GeofenceStatus()
                    maybeStartEntry(::dist, t)
                } else tickLocked(t)
            }
            GeofencePhase.INSIDE -> {
                if (dist(st.store!!) > outer(st.store)) startPending(st.copy(phase = GeofencePhase.PENDING_EXIT), t)
            }
            GeofencePhase.PENDING_EXIT -> {
                if (dist(st.store!!) <= outer(st.store)) {
                    stopPending()
                    _status.value = st.copy(phase = GeofencePhase.INSIDE)
                } else tickLocked(t)
            }
        }
    }

    private suspend fun maybeStartEntry(dist: (Store) -> Double, t: Long) {
        val nearest = host.stores()
            .map { it to dist(it) }
            .filter { (s, d) -> d <= inner(s) }
            .minByOrNull { it.second }?.first ?: return
        startPending(GeofenceStatus(GeofencePhase.PENDING_ENTRY, nearest), t)
    }

    suspend fun tick(now: Long = clock()) = mutex.withLock { tickLocked(now) }

    private suspend fun tickLocked(now: Long) {
        val since = pendingSince ?: return
        val elapsed = ((now - since) / 1000).toInt()
        val st = _status.value
        when (st.phase) {
            GeofencePhase.PENDING_ENTRY -> {
                if (elapsed >= Constants.ENTRY_DWELL_SECONDS) {
                    stopPending()
                    confirmEntry(st.store!!, since)
                } else _status.value = st.copy(dwellSeconds = elapsed.coerceIn(0, Constants.ENTRY_DWELL_SECONDS))
            }
            GeofencePhase.PENDING_EXIT -> if (elapsed >= Constants.EXIT_GRACE_SECONDS) {
                stopPending()
                confirmExit(since)
            }
            else -> Unit
        }
    }

    private fun startPending(status: GeofenceStatus, since: Long) {
        stopPending()
        pendingSince = since
        _status.value = status
        ticker = scope?.launch {
            while (isActive) {
                delay(1000)
                tick()
            }
        }
    }

    private fun stopPending() {
        ticker?.cancel(); ticker = null
        pendingSince = null
    }

    private suspend fun confirmEntry(store: Store, at: Long) {
        val visit = StoreVisit(java.util.UUID.randomUUID().toString(), store.id, at)
        host.saveVisit(visit)
        _status.value = GeofenceStatus(GeofencePhase.INSIDE, store, visit)
    }

    private suspend fun confirmExit(at: Long) {
        val visit = _status.value.visit
        _status.value = GeofenceStatus()
        if (visit != null) host.finishVisit(visit.copy(exitTimestamp = at))
    }

    /** Skip the dwell (manual "I'm here"). */
    suspend fun forceEnter(store: Store) = mutex.withLock {
        val st = _status.value
        if (st.visit != null) {
            if (st.store?.id == store.id) return@withLock
            stopPending(); confirmExit(clock())
        }
        stopPending()
        confirmEntry(store, clock())
    }

    suspend fun forceExit() = mutex.withLock {
        stopPending()
        if (_status.value.visit == null) _status.value = GeofenceStatus() else confirmExit(clock())
    }
}
