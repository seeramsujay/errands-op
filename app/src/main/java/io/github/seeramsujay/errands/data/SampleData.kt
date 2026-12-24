package io.github.seeramsujay.errands.data

import io.github.seeramsujay.errands.model.ItemStorePreference
import io.github.seeramsujay.errands.model.Store
import io.github.seeramsujay.errands.model.StoreLayoutEdge
import io.github.seeramsujay.errands.model.TodoItem

/** Optional demo (Settings → Playground). Never loaded automatically. */
object SampleData {
    const val HOME_LAT = 12.9698
    const val HOME_LON = 77.5986

    val stores = listOf(
        Store("store_dmart", "DMart Hypermarket", "DMart", 12.9716, 77.5946, 50.0, 9 * 3600, 22 * 3600, 900,
            listOf("groceries", "dairy", "frozen", "produce", "snacks")),
        Store("store_star_bazaar", "Star Bazaar", "Star", 12.9780, 77.6010, 50.0, 10 * 3600, 21 * 3600, 600,
            listOf("groceries", "dairy", "frozen", "bakery", "organic")),
        Store("store_apollo", "Apollo Pharmacy", "Apollo", 12.9650, 77.5890, 40.0, 8 * 3600, 23 * 3600, 300,
            listOf("pharmacy", "health", "personal_care")),
        Store("store_hardware", "Precision Hardware Mart", "Local", 12.9850, 77.6100, 45.0, 9 * 3600 + 1800, 20 * 3600, 420,
            listOf("hardware", "tools", "cables")),
        Store("store_admin_office", "Passport & RTO Office", "Govt", 12.9590, 77.5750, 60.0, 10 * 3600, 17 * 3600, 1800,
            listOf("admin_errand", "documents")),
    )

    fun items(entity: String, now: Long) = listOf(
        TodoItem("item_1", entity, null, "Passport attestation", "Office closes at 5 pm sharp", "admin_errand", false, humanOrderIndex = 0, createdAt = now, updatedAt = now),
        TodoItem("item_2", entity, null, "Brake wire & hex key", "1.8 mm stainless cable", "hardware", false, humanOrderIndex = 1, createdAt = now, updatedAt = now),
        TodoItem("item_3", entity, null, "Almond milk & Greek yogurt", null, "dairy", true, humanOrderIndex = 2, createdAt = now, updatedAt = now),
        TodoItem("item_4", entity, null, "Chocolate gelato", "Keep it cold!", "frozen", true, humanOrderIndex = 3, createdAt = now, updatedAt = now),
        TodoItem("item_5", entity, null, "Multivitamins & paracetamol", "Monthly refill", "pharmacy", false, humanOrderIndex = 4, createdAt = now, updatedAt = now),
    )

    val preferences = listOf(
        ItemStorePreference("pref_1", "groceries", "store_dmart", 12, 0.85),
        ItemStorePreference("pref_2", "dairy", "store_star_bazaar", 8, 0.75),
        ItemStorePreference("pref_3", "pharmacy", "store_apollo", 15, 0.95),
        ItemStorePreference("pref_4", "hardware", "store_hardware", 9, 0.90),
        ItemStorePreference("pref_5", "admin_errand", "store_admin_office", 5, 1.0),
    )

    val edges = listOf(
        StoreLayoutEdge("store_dmart", "produce", "dairy", 0.82, 5),
        StoreLayoutEdge("store_dmart", "dairy", "frozen", 0.91, 6),
        StoreLayoutEdge("store_dmart", "groceries", "frozen", 0.74, 4),
    )
}
