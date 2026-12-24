package io.github.seeramsujay.errands.data

import io.github.seeramsujay.errands.model.ItemStorePreference
import io.github.seeramsujay.errands.model.Store
import io.github.seeramsujay.errands.model.StoreLayoutEdge
import io.github.seeramsujay.errands.model.TodoItem
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Portable copy of everything the app has learned, for moving to a new phone
 * or reinstalling. The Home Assistant token is deliberately not included.
 */
@Serializable
data class Backup(
    val format: Int = 1,
    val exportedAt: Long,
    val items: List<BackupItem>,
    val stores: List<BackupStore>,
    val preferences: List<BackupPreference>,
    val layoutEdges: List<BackupEdge>,
    val settings: Map<String, String>,
) {
    fun encode(): String = json.encodeToString(serializer(), this)

    companion object {
        val json = Json { ignoreUnknownKeys = true; prettyPrint = true; encodeDefaults = true }
        fun decode(text: String): Backup = json.decodeFromString(serializer(), text)
    }
}

@Serializable
data class BackupItem(
    val id: String, val haEntityId: String, val haUid: String? = null, val summary: String,
    val description: String? = null, val category: String, val isPerishable: Boolean, val status: String,
    val humanOrderIndex: Int, val isPinned: Boolean, val createdAt: Long, val updatedAt: Long,
) {
    fun toModel() = TodoItem(id, haEntityId, haUid, summary, description, category, isPerishable, status, humanOrderIndex, isPinned, null, createdAt, updatedAt)
    companion object {
        fun of(i: TodoItem) = BackupItem(i.id, i.haEntityId, i.haUid, i.summary, i.description, i.category, i.isPerishable, i.status, i.humanOrderIndex, i.isPinned, i.createdAt, i.updatedAt)
    }
}

@Serializable
data class BackupStore(
    val id: String, val name: String, val brand: String? = null, val latitude: Double, val longitude: Double,
    val geofenceRadiusMeters: Double, val openingTimeSec: Int? = null, val closingTimeSec: Int? = null,
    val avgCheckoutDelaySec: Int, val supportedCategories: List<String>,
) {
    fun toModel() = Store(id, name, brand, latitude, longitude, geofenceRadiusMeters, openingTimeSec, closingTimeSec, avgCheckoutDelaySec, supportedCategories)
    companion object {
        fun of(s: Store) = BackupStore(s.id, s.name, s.brand, s.latitude, s.longitude, s.geofenceRadiusMeters, s.openingTimeSec, s.closingTimeSec, s.avgCheckoutDelaySec, s.supportedCategories)
    }
}

@Serializable
data class BackupPreference(val id: String, val itemCategory: String, val storeId: String, val selectionCount: Int, val confidenceScore: Double) {
    fun toModel() = ItemStorePreference(id, itemCategory, storeId, selectionCount, confidenceScore)
    companion object {
        fun of(p: ItemStorePreference) = BackupPreference(p.id, p.itemCategory, p.storeId, p.selectionCount, p.confidenceScore)
    }
}

@Serializable
data class BackupEdge(val storeId: String, val fromCategory: String, val toCategory: String, val forwardWeight: Double, val sampleSize: Int) {
    fun toModel() = StoreLayoutEdge(storeId, fromCategory, toCategory, forwardWeight, sampleSize)
    companion object {
        fun of(e: StoreLayoutEdge) = BackupEdge(e.storeId, e.fromCategory, e.toCategory, e.forwardWeight, e.sampleSize)
    }
}
