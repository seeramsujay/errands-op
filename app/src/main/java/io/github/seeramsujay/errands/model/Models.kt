package io.github.seeramsujay.errands.model

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import io.github.seeramsujay.errands.core.Categories
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

object ItemStatus {
    const val NEEDS_ACTION = "needs_action"
    const val COMPLETED = "completed"
}

/** A to-do item, optionally mirrored to a Home Assistant to-do entity. */
@Entity(tableName = "items", indices = [Index("haUid"), Index("status")])
data class TodoItem(
    @PrimaryKey val id: String,
    val haEntityId: String,
    val haUid: String? = null,
    val summary: String,
    val description: String? = null,
    val category: String = Categories.GENERIC,
    val isPerishable: Boolean = false,
    val status: String = ItemStatus.NEEDS_ACTION,
    /** The user's manual order; the solver never touches it. */
    val humanOrderIndex: Int,
    /** Hard sequence lock. */
    val isPinned: Boolean = false,
    /**
     * When our add_item was sent to Home Assistant. HA doesn't return the new
     * uid, so only items with a sent create may adopt an unknown remote uid.
     */
    val haCreateSentAt: Long? = null,
    val createdAt: Long,
    val updatedAt: Long,
) {
    val isCompleted get() = status == ItemStatus.COMPLETED
}

data class TimeWindow(val open: Instant, val close: Instant)

@Entity(tableName = "stores")
data class Store(
    @PrimaryKey val id: String,
    val name: String,
    val brand: String? = null,
    val latitude: Double,
    val longitude: Double,
    val geofenceRadiusMeters: Double = 50.0,
    /** Seconds after midnight; null (or equal open/close) means always open. */
    val openingTimeSec: Int? = 9 * 3600,
    val closingTimeSec: Int? = 21 * 3600,
    /** Typical time spent inside, including the queue. */
    val avgCheckoutDelaySec: Int = 600,
    val supportedCategories: List<String> = listOf(Categories.GENERIC),
) {
    val isAlwaysOpen get() = openingTimeSec == null || closingTimeSec == null || openingTimeSec == closingTimeSec

    /**
     * The opening period containing [time], or failing that the next one that
     * starts later the same calendar day. Handles stores closing after
     * midnight. Null when the store doesn't open again that day.
     */
    fun windowAtOrAfter(time: Instant, zone: ZoneId = ZoneId.systemDefault()): TimeWindow? {
        if (isAlwaysOpen) return TimeWindow(time, time.plusSeconds(365L * 86400))
        val open = openingTimeSec!!
        val close = closingTimeSec!!
        val overnight = close < open
        val today = time.atZone(zone).toLocalDate()
        fun windowFor(offset: Long): TimeWindow {
            val day = today.plusDays(offset)
            val closeDay = if (overnight) day.plusDays(1) else day
            return TimeWindow(at(day, open, zone), at(closeDay, close, zone))
        }
        for (offset in if (overnight) longArrayOf(-1, 0) else longArrayOf(0)) {
            val w = windowFor(offset)
            if (!time.isBefore(w.open) && !time.isAfter(w.close)) return w
        }
        val w = windowFor(0)
        return if (time.isBefore(w.open)) w else null
    }

    fun isOpenAt(time: Instant, zone: ZoneId = ZoneId.systemDefault()): Boolean {
        val w = windowAtOrAfter(time, zone) ?: return false
        return !time.isBefore(w.open)
    }

    val formattedHours: String
        get() = if (isAlwaysOpen) "Open 24 hours" else "${hhmm(openingTimeSec!!)} – ${hhmm(closingTimeSec!!)}"

    companion object {
        fun hhmm(sec: Int) = "%02d:%02d".format(sec / 3600 % 24, sec % 3600 / 60)
        private fun at(day: LocalDate, sec: Int, zone: ZoneId): Instant =
            ZonedDateTime.of(day.atStartOfDay(), zone).plusSeconds(sec.toLong()).toInstant()
    }
}

/** How often a category was bought at a store; drives store choice. */
@Entity(tableName = "preferences", indices = [Index(value = ["itemCategory", "storeId"], unique = true)])
data class ItemStorePreference(
    @PrimaryKey val id: String,
    val itemCategory: String,
    val storeId: String,
    val selectionCount: Int = 1,
    val confidenceScore: Double = 0.5,
)

@Entity(tableName = "visits")
data class StoreVisit(
    @PrimaryKey val id: String,
    val storeId: String,
    val entryTimestamp: Long,
    val exitTimestamp: Long? = null,
)

/** A check-off inside a store. The category is copied so history survives item deletion. */
@Entity(tableName = "checkoffs", indices = [Index("visitId")])
data class VisitCheckoff(
    @PrimaryKey val id: String,
    val visitId: String,
    val itemId: String,
    val itemCategory: String,
    val checkoffTimestamp: Long,
)

/** Accumulated "A is picked before B" evidence; both directions may exist. */
@Entity(tableName = "layout_edges", primaryKeys = ["storeId", "fromCategory", "toCategory"])
data class StoreLayoutEdge(
    val storeId: String,
    val fromCategory: String,
    val toCategory: String,
    /** Mean decay weight of all observations. */
    val forwardWeight: Double = 0.0,
    val sampleSize: Int = 0,
) {
    val evidence get() = forwardWeight * (if (sampleSize > 0) sampleSize else 1)
}

@Entity(tableName = "mutations", indices = [Index(value = ["status", "itemId"])])
data class MutationRecord(
    @PrimaryKey val id: String,
    val itemId: String,
    val field: String,
    val value: String? = null,
    val hlcTimestamp: String,
    val status: String = "pending",
    val retryCount: Int = 0,
    val createdAt: Long,
)

@Entity(tableName = "matrix_cache", primaryKeys = ["origin", "dest"])
data class MatrixCacheEntry(
    val origin: String,
    val dest: String,
    val distanceMeters: Double,
    val durationSeconds: Double,
    val cachedAt: Long,
)

@Entity(tableName = "settings")
data class Setting(@PrimaryKey val key: String, val value: String)

object SolverStatus {
    const val OPTIMAL = "OPTIMAL"
    const val FEASIBLE = "FEASIBLE"
    const val RELAXED = "RELAXED_CONSTRAINTS"
    const val INFEASIBLE = "INFEASIBLE"
}

@Entity(tableName = "routes")
data class RouteRecord(
    @PrimaryKey val id: String,
    val generatedAt: Long,
    val totalDistanceMeters: Double,
    val totalDurationSeconds: Double,
    val solverStatus: String,
    val warnings: List<String>,
)

@Entity(tableName = "route_stops", indices = [Index("routeId")])
data class RouteStopRecord(
    @PrimaryKey val id: String,
    val routeId: String,
    val stopSequence: Int,
    val storeId: String,
    val estimatedArrival: Long,
    val estimatedDeparture: Long,
    val itemIds: List<String>,
    val hasPerishable: Boolean,
    val isUserPinned: Boolean,
    val violatesClosingTime: Boolean,
    val waitSeconds: Int,
    val warningMessage: String?,
)

/** A planned stop with its store and items resolved. */
data class RouteStop(
    val record: RouteStopRecord,
    val store: Store?,
    val items: List<TodoItem>,
) {
    val sequence get() = record.stopSequence
    val arrival: Instant get() = Instant.ofEpochMilli(record.estimatedArrival)
    val departure: Instant get() = Instant.ofEpochMilli(record.estimatedDeparture)
}

data class ActiveRoute(
    val record: RouteRecord,
    val stops: List<RouteStop>,
) {
    val warnings get() = record.warnings
    val status get() = record.solverStatus
    fun stopForItem(itemId: String) = stops.firstOrNull { s -> s.items.any { it.id == itemId } }
}
