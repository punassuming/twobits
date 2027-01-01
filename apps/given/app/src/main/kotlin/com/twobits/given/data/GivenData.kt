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
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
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

/** What a declutter session decided for one thing: keep it, sell it, give it, or not yet. */
object Decision {
    const val NONE = ""
    const val KEEP = "keep"
    const val SELL = "sell"
    const val GIVE = "give"
}

/** One thing looked at in a declutter session, with both prices from the same read. */
@Entity(tableName = "declutter_items")
data class DeclutterItem(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** The session's name, e.g. "hall closet". */
    val session: String,
    val name: String,
    val category: String,
    val condition: String,
    /** What it would sell for used. */
    val sellsFor: Double = 0.0,
    /** Its thrift-store price, the gift value for taxes. */
    val giftValue: Double = 0.0,
    val valueBasis: String = "",
    /** Where [sellsFor] came from once checked against sold listings: "6 sold listings on eBay, middle $24". */
    val sellsBasis: String = "",
    val photo: String = "",
    val decision: String = Decision.NONE,
    /** Set once a kept or sold thing has been handed to Hoardr or Shelf Snap, or a given one added to a drop-off. */
    val done: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
)

/** Version 2 adds declutter sessions. */
val MIGRATION_1_2 =
    object : Migration(1, 2) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `declutter_items` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `session` TEXT NOT NULL, " +
                    "`name` TEXT NOT NULL, `category` TEXT NOT NULL, `condition` TEXT NOT NULL, `sellsFor` REAL NOT NULL, `giftValue` REAL NOT NULL, " +
                    "`valueBasis` TEXT NOT NULL, `photo` TEXT NOT NULL, `decision` TEXT NOT NULL, `done` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL)",
            )
        }
    }

@Dao
interface GivenDao {
    @Query("SELECT * FROM declutter_items WHERE done = 0 ORDER BY id")
    fun observeDeclutter(): Flow<List<DeclutterItem>>

    @Query("SELECT * FROM declutter_items WHERE id = :id")
    suspend fun declutterItem(id: Long): DeclutterItem?

    @Query("SELECT * FROM declutter_items WHERE done = 0 ORDER BY id")
    suspend fun declutter(): List<DeclutterItem>

    @Insert
    suspend fun insertDeclutter(item: DeclutterItem): Long

    @Update
    suspend fun updateDeclutter(item: DeclutterItem)

    @Delete
    suspend fun deleteDeclutter(item: DeclutterItem)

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

val MIGRATION_2_3 =
    object : Migration(2, 3) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE `declutter_items` ADD COLUMN `sellsBasis` TEXT NOT NULL DEFAULT ''")
        }
    }

@Database(entities = [DropOff::class, GivenItem::class, CashGift::class, DeclutterItem::class], version = 3, exportSchema = false)
abstract class GivenDatabase : RoomDatabase() {
    abstract fun dao(): GivenDao
}
