package com.twobits.given.data

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Delete
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Relation
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

/** One trip to a charity: where, when, and the charity's receipt once it's photographed. */
@Entity(tableName = "drop_offs")
data class DropOff(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val charity: String = "",
    /** The day of the gift, as days since 1970-01-01. */
    val epochDay: Long,
    /** A photo of the charity's receipt, or blank until one is added. */
    val receiptPhoto: String = "",
    /** True once the charity's written acknowledgment is kept (needed for $250 or more). */
    val hasAcknowledgment: Boolean = false,
    val notes: String = "",
    val createdAt: Long = System.currentTimeMillis(),
)

/** One donated item (or a group of the same item), with its condition and the value you confirmed. */
@Entity(
    tableName = "given_items",
    foreignKeys = [ForeignKey(entity = DropOff::class, parentColumns = ["id"], childColumns = ["dropOffId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("dropOffId")],
)
data class GivenItem(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val dropOffId: Long,
    val name: String,
    /** A [com.twobits.items.DonationCategory] wire id. */
    val category: String,
    /** A [com.twobits.items.ItemCondition] wire id. */
    val condition: String,
    val quantity: Int = 1,
    /** The value of one, in dollars, as you confirmed it. */
    val valueEach: Double = 0.0,
    val valueLow: Double? = null,
    val valueHigh: Double? = null,
    /** How the value was found, e.g. "thrift prices for wool coats". */
    val valueBasis: String = "",
    val photo: String = "",
    /** Which bag or box of the drop-off it went in, 0 when none. */
    val bag: Int = 0,
)

/** A cash gift, logged for the record; the 2026 rules treat it apart from donated goods. */
@Entity(tableName = "cash_gifts")
data class CashGift(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val charity: String,
    val epochDay: Long,
    val amount: Double,
    val receiptPhoto: String = "",
    val notes: String = "",
)

data class DropOffWithItems(
    @Embedded val dropOff: DropOff,
    @Relation(parentColumn = "id", entityColumn = "dropOffId") val items: List<GivenItem>,
)

@Dao
interface GivenDao {
    @Transaction
    @Query("SELECT * FROM drop_offs WHERE epochDay BETWEEN :fromDay AND :toDay ORDER BY epochDay DESC, id DESC")
    fun observeDropOffs(
        fromDay: Long,
        toDay: Long,
    ): Flow<List<DropOffWithItems>>

    @Transaction
    @Query("SELECT * FROM drop_offs WHERE id = :id")
    fun observeDropOff(id: Long): Flow<DropOffWithItems?>

    @Transaction
    @Query("SELECT * FROM drop_offs WHERE id = :id")
    suspend fun getDropOff(id: Long): DropOffWithItems?

    @Query("SELECT * FROM cash_gifts WHERE epochDay BETWEEN :fromDay AND :toDay ORDER BY epochDay DESC")
    fun observeCashGifts(
        fromDay: Long,
        toDay: Long,
    ): Flow<List<CashGift>>

    @Query("SELECT DISTINCT charity FROM drop_offs WHERE charity != '' ORDER BY createdAt DESC LIMIT 20")
    suspend fun recentCharities(): List<String>

    @Insert
    suspend fun insertDropOff(dropOff: DropOff): Long

    @Update
    suspend fun updateDropOff(dropOff: DropOff)

    @Delete
    suspend fun deleteDropOff(dropOff: DropOff)

    @Insert
    suspend fun insertItems(items: List<GivenItem>): List<Long>

    @Update
    suspend fun updateItem(item: GivenItem)

    @Delete
    suspend fun deleteItem(item: GivenItem)

    @Insert
    suspend fun insertCashGift(gift: CashGift): Long

    @Delete
    suspend fun deleteCashGift(gift: CashGift)
}

@Database(entities = [DropOff::class, GivenItem::class, CashGift::class], version = 1, exportSchema = false)
abstract class GivenDatabase : RoomDatabase() {
    abstract fun dao(): GivenDao
}
