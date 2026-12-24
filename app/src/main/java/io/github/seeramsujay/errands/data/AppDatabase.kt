package io.github.seeramsujay.errands.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.TypeConverter
import androidx.room.TypeConverters
import androidx.room.Update
import androidx.room.Upsert
import io.github.seeramsujay.errands.model.ItemStorePreference
import io.github.seeramsujay.errands.model.MatrixCacheEntry
import io.github.seeramsujay.errands.model.MutationRecord
import io.github.seeramsujay.errands.model.RouteRecord
import io.github.seeramsujay.errands.model.RouteStopRecord
import io.github.seeramsujay.errands.model.Setting
import io.github.seeramsujay.errands.model.Store
import io.github.seeramsujay.errands.model.StoreLayoutEdge
import io.github.seeramsujay.errands.model.StoreVisit
import io.github.seeramsujay.errands.model.TodoItem
import io.github.seeramsujay.errands.model.VisitCheckoff
import kotlinx.coroutines.flow.Flow

class Converters {
    @TypeConverter
    fun fromList(list: List<String>): String = list.joinToString("\u001F")

    @TypeConverter
    fun toList(raw: String): List<String> = if (raw.isEmpty()) emptyList() else raw.split("\u001F")
}

@Dao
interface ItemDao {
    @Query("SELECT * FROM items ORDER BY humanOrderIndex ASC")
    fun observeAll(): Flow<List<TodoItem>>

    @Query("SELECT * FROM items ORDER BY humanOrderIndex ASC")
    suspend fun all(): List<TodoItem>

    @Query("SELECT * FROM items WHERE id = :id")
    suspend fun get(id: String): TodoItem?

    @Query("SELECT * FROM items WHERE haUid = :uid LIMIT 1")
    suspend fun byHaUid(uid: String): TodoItem?

    @Upsert
    suspend fun upsert(item: TodoItem)

    @Upsert
    suspend fun upsertAll(items: List<TodoItem>)

    @Query("DELETE FROM items WHERE id = :id")
    suspend fun delete(id: String)

    @Query("SELECT COALESCE(MAX(humanOrderIndex), -1) FROM items")
    suspend fun maxOrder(): Int

    @Query("UPDATE items SET humanOrderIndex = :index, updatedAt = :now WHERE id = :id")
    suspend fun setOrder(id: String, index: Int, now: Long)

    @Query("DELETE FROM items WHERE status = 'completed' AND haUid IS NULL")
    suspend fun deleteCompletedLocal()

    @Query("SELECT * FROM items WHERE status = 'completed'")
    suspend fun completed(): List<TodoItem>
}

@Dao
interface StoreDao {
    @Query("SELECT * FROM stores ORDER BY name COLLATE NOCASE ASC")
    fun observeAll(): Flow<List<Store>>

    @Query("SELECT * FROM stores ORDER BY name COLLATE NOCASE ASC")
    suspend fun all(): List<Store>

    @Query("SELECT * FROM stores WHERE id = :id")
    suspend fun get(id: String): Store?

    @Upsert
    suspend fun upsert(store: Store)

    @Query("DELETE FROM stores WHERE id = :id")
    suspend fun delete(id: String)
}

@Dao
interface LearningDao {
    @Query("SELECT * FROM preferences")
    fun observePreferences(): Flow<List<ItemStorePreference>>

    @Query("SELECT * FROM preferences")
    suspend fun preferences(): List<ItemStorePreference>

    @Query("SELECT * FROM preferences WHERE itemCategory = :category AND storeId = :storeId")
    suspend fun preference(category: String, storeId: String): ItemStorePreference?

    @Upsert
    suspend fun upsertPreference(p: ItemStorePreference)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertVisit(v: StoreVisit)

    @Update
    suspend fun updateVisit(v: StoreVisit)

    @Query("SELECT * FROM visits WHERE exitTimestamp IS NULL ORDER BY entryTimestamp DESC LIMIT 1")
    suspend fun activeVisit(): StoreVisit?

    @Query("SELECT COUNT(*) FROM visits WHERE storeId = :storeId AND exitTimestamp IS NOT NULL")
    fun observeVisitCount(storeId: String): Flow<Int>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertCheckoff(c: VisitCheckoff)

    @Query("DELETE FROM checkoffs WHERE visitId = :visitId AND itemId = :itemId")
    suspend fun deleteCheckoff(visitId: String, itemId: String)

    @Query("SELECT * FROM checkoffs WHERE visitId = :visitId ORDER BY checkoffTimestamp ASC")
    suspend fun checkoffs(visitId: String): List<VisitCheckoff>

    @Query("SELECT * FROM layout_edges WHERE storeId = :storeId")
    suspend fun edges(storeId: String): List<StoreLayoutEdge>

    @Query("SELECT * FROM layout_edges")
    suspend fun allEdges(): List<StoreLayoutEdge>

    @Query("SELECT * FROM layout_edges WHERE storeId = :storeId")
    fun observeEdges(storeId: String): Flow<List<StoreLayoutEdge>>

    @Upsert
    suspend fun upsertEdges(edges: List<StoreLayoutEdge>)

    @Query("DELETE FROM preferences WHERE storeId = :storeId")
    suspend fun deletePreferencesFor(storeId: String)

    @Query("DELETE FROM layout_edges WHERE storeId = :storeId")
    suspend fun deleteEdgesFor(storeId: String)

    @Query("DELETE FROM checkoffs WHERE visitId IN (SELECT id FROM visits WHERE storeId = :storeId)")
    suspend fun deleteCheckoffsFor(storeId: String)

    @Query("DELETE FROM visits WHERE storeId = :storeId")
    suspend fun deleteVisitsFor(storeId: String)
}

@Dao
interface RouteDao {
    @Query("SELECT * FROM routes LIMIT 1")
    fun observeRoute(): Flow<RouteRecord?>

    @Query("SELECT * FROM route_stops ORDER BY stopSequence ASC")
    fun observeStops(): Flow<List<RouteStopRecord>>

    @Query("DELETE FROM routes")
    suspend fun clearRoutes()

    @Query("DELETE FROM route_stops")
    suspend fun clearStops()

    @Insert
    suspend fun insertRoute(r: RouteRecord)

    @Insert
    suspend fun insertStops(stops: List<RouteStopRecord>)

    @Transaction
    suspend fun replace(route: RouteRecord, stops: List<RouteStopRecord>) {
        clearStops(); clearRoutes()
        insertRoute(route); insertStops(stops)
    }

    @Transaction
    suspend fun clear() { clearStops(); clearRoutes() }
}

@Dao
interface SyncDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun enqueue(m: MutationRecord)

    @Query("SELECT field FROM mutations WHERE itemId = :itemId AND status = 'pending'")
    suspend fun pendingFields(itemId: String): List<String>

    @Query("DELETE FROM mutations WHERE itemId = :itemId AND status = 'pending'")
    suspend fun discardPending(itemId: String)

    @Query("DELETE FROM mutations WHERE itemId = :itemId AND field = :field AND status = 'pending'")
    suspend fun discardPending(itemId: String, field: String)

    @Query("SELECT * FROM mutations WHERE status = 'pending' ORDER BY hlcTimestamp ASC")
    suspend fun pending(): List<MutationRecord>

    @Query("SELECT COUNT(*) FROM mutations WHERE itemId = :itemId AND status = 'pending'")
    suspend fun pendingCount(itemId: String): Int

    @Query("SELECT COUNT(*) FROM mutations WHERE status = 'pending'")
    fun observePendingCount(): Flow<Int>

    @Query("DELETE FROM mutations WHERE id = :id")
    suspend fun markSynced(id: String)

    @Query(
        """UPDATE mutations SET retryCount = retryCount + 1,
           status = CASE WHEN retryCount + 1 >= :maxRetries THEN 'failed' ELSE 'pending' END
           WHERE id = :id"""
    )
    suspend fun markFailed(id: String, maxRetries: Int)

    @Query("SELECT COUNT(*) FROM mutations WHERE status = 'failed'")
    fun observeFailedCount(): Flow<Int>

    @Query("UPDATE mutations SET status = 'pending', retryCount = 0 WHERE status = 'failed'")
    suspend fun retryFailed()

    @Query("SELECT * FROM matrix_cache WHERE origin = :origin AND dest = :dest")
    suspend fun cached(origin: String, dest: String): MatrixCacheEntry?

    @Upsert
    suspend fun cache(e: MatrixCacheEntry)
}

@Dao
interface SettingsDao {
    @Query("SELECT * FROM settings")
    fun observeAll(): Flow<List<Setting>>

    @Query("SELECT value FROM settings WHERE `key` = :key")
    suspend fun get(key: String): String?

    @Upsert
    suspend fun put(s: Setting)

    @Query("DELETE FROM settings WHERE `key` = :key")
    suspend fun remove(key: String)
}

@Database(
    entities = [
        TodoItem::class, Store::class, ItemStorePreference::class, StoreVisit::class,
        VisitCheckoff::class, StoreLayoutEdge::class, MutationRecord::class,
        MatrixCacheEntry::class, Setting::class, RouteRecord::class, RouteStopRecord::class,
    ],
    version = 1,
    exportSchema = true,
)
@TypeConverters(Converters::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun items(): ItemDao
    abstract fun stores(): StoreDao
    abstract fun learning(): LearningDao
    abstract fun routes(): RouteDao
    abstract fun sync(): SyncDao
    abstract fun settings(): SettingsDao

    companion object {
        fun create(context: Context): AppDatabase =
            Room.databaseBuilder(context, AppDatabase::class.java, "errands.db").build()
    }
}
