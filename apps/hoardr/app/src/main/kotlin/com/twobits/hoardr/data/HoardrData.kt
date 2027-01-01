package com.twobits.hoardr.data

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Delete
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Update
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

/** An item type as stored: its definition as JSON, so a type is data the person can edit. */
@Entity(tableName = "item_types")
data class ItemTypeRow(
    @PrimaryKey val id: String,
    val json: String,
    val builtIn: Boolean = false,
    val position: Int = 0,
)

/** One thing you own: its type, name, the type's fields, condition, where it is and its value. */
@Entity(tableName = "items", indices = [Index("typeId")])
data class HoardItem(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val typeId: String,
    val name: String,
    /** The type's fields, key to value, as JSON. */
    val fieldsJson: String = "{}",
    /** A [com.twobits.items.ItemCondition] wire id, or blank. */
    val condition: String = "",
    val quantity: Int = 1,
    val location: String = "",
    val notes: String = "",
    /** Photo file paths, as JSON. */
    val photosJson: String = "[]",
    val valueLow: Double? = null,
    val valueHigh: Double? = null,
    /** The estimate you see and the totals add up, in dollars. */
    val value: Double? = null,
    val valueBasis: String = "",
    val valueCheckedAt: Long = 0L,
    val createdAt: Long = System.currentTimeMillis(),
    /** The listings the value came from, as JSON (see com.twobits.appkit.value.MarketListing). */
    val valueSourcesJson: String = "[]",
    /** Tell me when the value passes this, in dollars; null for no alert. */
    val alertAbove: Double? = null,
    /** The box this item is packed in (an item of the Boxes type), or null. */
    val boxId: Long? = null,
)

/** One value an item had, for its value history (design: "up $35 since June"). */
@Entity(tableName = "value_points", indices = [Index("itemId")])
data class ValuePoint(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val itemId: Long,
    val at: Long,
    val value: Double,
)

/** Database version 1 to 2: value sources, value alerts, boxes, and value history. */
val MIGRATION_1_2 =
    object : Migration(1, 2) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE items ADD COLUMN valueSourcesJson TEXT NOT NULL DEFAULT '[]'")
            db.execSQL("ALTER TABLE items ADD COLUMN alertAbove REAL")
            db.execSQL("ALTER TABLE items ADD COLUMN boxId INTEGER")
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS value_points (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                    "itemId INTEGER NOT NULL, at INTEGER NOT NULL, value REAL NOT NULL)",
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS index_value_points_itemId ON value_points (itemId)")
        }
    }

@Dao
interface HoardrDao {
    @Query("SELECT * FROM item_types ORDER BY position, id")
    fun observeTypes(): Flow<List<ItemTypeRow>>

    @Query("SELECT * FROM item_types ORDER BY position, id")
    suspend fun types(): List<ItemTypeRow>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertType(row: ItemTypeRow)

    @Query("DELETE FROM item_types WHERE id = :id")
    suspend fun deleteType(id: String)

    @Query("SELECT * FROM items ORDER BY createdAt DESC")
    fun observeItems(): Flow<List<HoardItem>>

    @Query("SELECT * FROM items WHERE id = :id")
    fun observeItem(id: Long): Flow<HoardItem?>

    @Query("SELECT * FROM items WHERE id = :id")
    suspend fun item(id: Long): HoardItem?

    @Query("SELECT COUNT(*) FROM items WHERE typeId = :typeId")
    suspend fun countOfType(typeId: String): Int

    @Query("SELECT COUNT(*) FROM items WHERE photosJson LIKE '%' || :path || '%'")
    suspend fun countUsingPhoto(path: String): Int

    @Insert
    suspend fun insertItems(items: List<HoardItem>): List<Long>

    @Update
    suspend fun updateItem(item: HoardItem)

    @Delete
    suspend fun deleteItem(item: HoardItem)

    @Query("SELECT * FROM items")
    suspend fun items(): List<HoardItem>

    @Query("SELECT * FROM items WHERE boxId = :boxId ORDER BY name")
    fun observeInBox(boxId: Long): Flow<List<HoardItem>>

    @Query("UPDATE items SET boxId = NULL WHERE boxId = :boxId")
    suspend fun emptyBox(boxId: Long)

    @Query("SELECT * FROM items WHERE alertAbove IS NOT NULL")
    suspend fun itemsWithAlerts(): List<HoardItem>

    @Insert
    suspend fun insertValuePoint(point: ValuePoint)

    @Query("SELECT * FROM value_points WHERE itemId = :itemId ORDER BY at")
    fun observeValuePoints(itemId: Long): Flow<List<ValuePoint>>

    @Query("DELETE FROM value_points WHERE itemId = :itemId")
    suspend fun deleteValuePoints(itemId: Long)
}

@Database(entities = [ItemTypeRow::class, HoardItem::class, ValuePoint::class], version = 2, exportSchema = false)
abstract class HoardrDatabase : RoomDatabase() {
    abstract fun dao(): HoardrDao
}
