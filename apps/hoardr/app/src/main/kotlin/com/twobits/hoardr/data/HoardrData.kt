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
)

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
}

@Database(entities = [ItemTypeRow::class, HoardItem::class], version = 1, exportSchema = false)
abstract class HoardrDatabase : RoomDatabase() {
    abstract fun dao(): HoardrDao
}
