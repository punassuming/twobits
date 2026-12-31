package com.twobits.pricedrop.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.twobits.pricedrop.data.model.Offer
import com.twobits.pricedrop.data.research.RESEARCH_SOURCE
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

    /**
     * Clears the offers store searches found, keeping the pages you chose to watch and the prices
     * research read from store pages, which a check doesn't read again.
     */
    @Query("DELETE FROM offers WHERE productId = :productId AND source != :pageSource AND source != '" + RESEARCH_SOURCE + "'")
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

    /**
     * Records one watched page's latest read. Changes nothing when the page was removed meanwhile,
     * so a check that was reading it can't bring it back (Codex on #264).
     */
    @Query(
        "UPDATE offers SET basePrice = :price, effectivePrice = :price, availability = :availability, lastCheckedAt = :checkedAt " +
            "WHERE productId = :productId AND source = :pageSource AND url = :url",
    )
    suspend fun updatePage(
        productId: Long,
        pageSource: String,
        url: String,
        price: Double,
        availability: String,
        checkedAt: Long,
    )

    /** Moves a watched page to another address, keeping its price and history. */
    @Query("UPDATE offers SET url = :newUrl WHERE productId = :productId AND source = :pageSource AND url = :url")
    suspend fun movePage(
        productId: Long,
        pageSource: String,
        url: String,
        newUrl: String,
    )

    /** Like [updatePage] for a read that showed no price: the page keeps its last price for reference. */
    @Query("UPDATE offers SET availability = :availability, lastCheckedAt = :checkedAt WHERE productId = :productId AND source = :pageSource AND url = :url")
    suspend fun markPageMissed(
        productId: Long,
        pageSource: String,
        url: String,
        availability: String,
        checkedAt: Long,
    )

    @Query("DELETE FROM offers WHERE productId = :productId AND source = :pageSource")
    suspend fun deletePages(
        productId: Long,
        pageSource: String,
    )

    /** The pages you dismissed for this product: research and searches don't offer them again. */
    @Query("SELECT url FROM offers WHERE productId = :productId AND state = 'dismissed'")
    suspend fun getDismissedUrls(productId: Long): List<String>

    /** Every row for [url] except a watched page, before it's saved again as dismissed. */
    @Query("DELETE FROM offers WHERE productId = :productId AND url = :url AND source != :pageSource")
    suspend fun deleteUnwatchedAt(
        productId: Long,
        url: String,
        pageSource: String,
    )

    /** Marks this product's found sources as seen, once the Sources tab has shown them. */
    @Query("UPDATE offers SET seen = 1 WHERE productId = :productId AND seen = 0")
    suspend fun markSeen(productId: Long)
}
