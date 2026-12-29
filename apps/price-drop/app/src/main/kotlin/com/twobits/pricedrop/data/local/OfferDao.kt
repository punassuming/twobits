package com.twobits.pricedrop.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.twobits.pricedrop.data.model.Offer
import kotlinx.coroutines.flow.Flow

@Dao
interface OfferDao {
    @Query("SELECT * FROM offers WHERE productId = :productId ORDER BY effectivePrice ASC")
    fun observeForProduct(productId: Long): Flow<List<Offer>>

    @Query("SELECT * FROM offers WHERE productId = :productId ORDER BY effectivePrice ASC")
    suspend fun getForProduct(productId: Long): List<Offer>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(offers: List<Offer>)

    /** Replace the offer set for a product atomically on each refresh. */
    @Query("DELETE FROM offers WHERE productId = :productId")
    suspend fun deleteForProduct(productId: Long)

    /** Clears the offers store searches found, keeping the pages you chose to watch. */
    @Query("DELETE FROM offers WHERE productId = :productId AND source != :pageSource")
    suspend fun deleteSearchOffers(
        productId: Long,
        pageSource: String,
    )

    @Query("SELECT * FROM offers WHERE productId = :productId AND source = :pageSource ORDER BY effectivePrice ASC")
    suspend fun getPages(
        productId: Long,
        pageSource: String,
    ): List<Offer>

    @Query("DELETE FROM offers WHERE productId = :productId AND source = :pageSource AND url = :url")
    suspend fun deletePage(
        productId: Long,
        pageSource: String,
        url: String,
    )

    @Query("DELETE FROM offers WHERE productId = :productId AND source = :pageSource")
    suspend fun deletePages(
        productId: Long,
        pageSource: String,
    )
}
