package com.twobits.pricedrop.data.repository

import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.twobits.billing.SubscriptionRepository
import com.twobits.pricedrop.data.local.PriceDropDatabase
import com.twobits.pricedrop.data.model.ActivityType
import com.twobits.pricedrop.data.model.PriceEvent
import com.twobits.pricedrop.data.model.WatchedProduct
import com.twobits.pricedrop.data.remote.PriceDropApiClient
import com.twobits.pricedrop.di.migratePriceDrop6To7
import com.twobits.pricedrop.di.migratePriceDrop7To8
import com.twobits.pricedrop.domain.aggregation.ProductDiscoveryCoordinator
import com.twobits.pricedrop.domain.product.Availability
import com.twobits.pricedrop.domain.product.ItemCondition
import com.twobits.pricedrop.domain.product.MatchAssessment
import com.twobits.pricedrop.domain.product.MatchClassification
import com.twobits.pricedrop.domain.product.Merchant
import com.twobits.pricedrop.domain.product.Money
import com.twobits.pricedrop.domain.product.ProductCandidate
import com.twobits.pricedrop.domain.product.ProductDiscoveryResult
import com.twobits.pricedrop.domain.product.ProductIdentity
import com.twobits.pricedrop.domain.product.ProductOffer
import com.twobits.pricedrop.domain.product.ProviderRef
import com.twobits.pricedrop.domain.product.ResolvedProduct
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant

/** A price check records this item's price at its store, or a missed check, and nothing else. */
@RunWith(RobolectricTestRunner::class)
@Config(application = android.app.Application::class, sdk = [35])
class WatchlistRecordingTest {
    private lateinit var db: PriceDropDatabase
    private val discovery = mockk<ProductDiscoveryCoordinator>()
    private lateinit var repo: WatchlistRepository

    @Before
    fun setUp() {
        db =
            Room
                .inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), PriceDropDatabase::class.java)
                .allowMainThreadQueries()
                .build()
        repo =
            WatchlistRepository(
                watchedProductDao = db.watchedProductDao(),
                priceEventDao = db.priceEventDao(),
                couponDao = db.couponDao(),
                activityDao = db.activityDao(),
                offerDao = db.offerDao(),
                api = mockk<PriceDropApiClient>(relaxed = true),
                discoveryCoordinator = discovery,
                observationRepository = PriceObservationRepository(db.priceObservationDao()),
                subscriptionRepository = mockk<SubscriptionRepository>(relaxed = true),
            )
    }

    @After
    fun tearDown() = db.close()

    @Test
    fun `no match records a missed check and leaves history alone`() =
        runTest {
            val id = db.watchedProductDao().insert(WatchedProduct(title = "WD Red Plus 4TB", canonicalProductId = "pd_watched"))
            discoveryReturns(resolved("pd_other", MatchClassification.POSSIBLE_VARIANT, offer("Target", 223.37)))

            repo.refreshPrice(id, force = true)

            assertTrue(db.priceEventDao().getForProduct(id).isEmpty())
            val activity = db.activityDao().observeForProduct(id).first()
            assertEquals(1, activity.count { it.type == ActivityType.CHECK_MISSED.value })
            assertEquals(0.0, db.watchedProductDao().getById(id)!!.currentPrice, 0.001)
        }

    @Test
    fun `a cheaper store on the next check is not a price drop`() =
        runTest {
            val id = db.watchedProductDao().insert(WatchedProduct(title = "WD Red Plus 4TB", canonicalProductId = "pd_watched"))
            discoveryReturns(resolved("pd_watched", MatchClassification.EXACT, offer("Best Buy", 194.99)))
            repo.refreshPrice(id, force = true)

            discoveryReturns(resolved("pd_watched", MatchClassification.EXACT, offer("Marketplace seller", 144.0), offer("Best Buy", 194.99)))
            repo.refreshPrice(id, force = true)

            val product = db.watchedProductDao().getById(id)!!
            assertEquals("best-buy", product.pinnedStore)
            assertEquals(194.99, product.currentPrice, 0.001)
            assertEquals(listOf(194.99, 194.99), db.priceEventDao().getForProduct(id).map { it.price })
        }

    @Test
    fun `an equivalent model's offer at the tracked store is saved and recorded`() =
        runTest {
            val id =
                db.watchedProductDao().insert(
                    WatchedProduct(title = "WD Red Plus 4TB", canonicalProductId = "pd_watched", pinnedStore = "best-buy"),
                )
            discoveryReturns(
                resolved("pd_watched", MatchClassification.EXACT, offer("Walmart", 180.0)),
                resolved("pd_equivalent", MatchClassification.HIGH_CONFIDENCE, offer("Best Buy", 194.99)),
            )

            repo.refreshPrice(id, force = true)

            assertEquals(194.99, db.watchedProductDao().getById(id)!!.currentPrice, 0.001)
            assertEquals(
                setOf("Walmart", "Best Buy"),
                db
                    .offerDao()
                    .getForProduct(id)
                    .map { it.retailer }
                    .toSet(),
            )
        }

    @Test
    fun `imported history lower than every check does not set the tracked low`() =
        runTest {
            val id = db.watchedProductDao().insert(WatchedProduct(title = "Echo Dot", asin = "B0TEST"))
            db.priceEventDao().insert(
                PriceEvent(productId = id, price = 20.0, recordedAt = 1L, provenance = PriceEvent.PROVENANCE_EXTERNAL),
            )

            repo.recordPrice(id, 49.99, "amazon.com")

            val product = db.watchedProductDao().getById(id)!!
            assertEquals(49.99, product.trackedLow, 0.001)
            assertEquals(2, db.priceEventDao().getForProduct(id).size)
        }

    @Test
    fun `migration to version 7 marks imported points external`() {
        val helper =
            FrameworkSQLiteOpenHelperFactory().create(
                SupportSQLiteOpenHelper.Configuration
                    .builder(ApplicationProvider.getApplicationContext())
                    .name(null)
                    .callback(
                        object : SupportSQLiteOpenHelper.Callback(6) {
                            override fun onCreate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                                db.execSQL("CREATE TABLE watched_products (id INTEGER PRIMARY KEY, title TEXT NOT NULL)")
                                db.execSQL(
                                    "CREATE TABLE price_events (id INTEGER PRIMARY KEY, productId INTEGER NOT NULL, " +
                                        "price REAL NOT NULL, recordedAt INTEGER NOT NULL)",
                                )
                                db.execSQL(
                                    "CREATE TABLE price_observations (id INTEGER PRIMARY KEY, productId INTEGER NOT NULL, " +
                                        "observedAt INTEGER NOT NULL, provenance TEXT NOT NULL)",
                                )
                            }

                            override fun onUpgrade(
                                db: androidx.sqlite.db.SupportSQLiteDatabase,
                                oldVersion: Int,
                                newVersion: Int,
                            ) = Unit
                        },
                    ).build(),
            )
        val sql = helper.writableDatabase
        sql.execSQL("INSERT INTO watched_products (id, title) VALUES (1, 'Echo Dot')")
        sql.execSQL("INSERT INTO price_events (productId, price, recordedAt) VALUES (1, 20.0, 100), (1, 49.99, 200)")
        sql.execSQL("INSERT INTO price_observations (productId, observedAt, provenance) VALUES (1, 100, 'external_history')")

        migratePriceDrop6To7(sql)

        val rows = mutableListOf<String>()
        sql.query("SELECT provenance FROM price_events ORDER BY recordedAt").use { c -> while (c.moveToNext()) rows += c.getString(0) }
        assertEquals(listOf("external_history", "local_observation"), rows)
        sql.query("SELECT pinnedStore FROM watched_products").use { c ->
            c.moveToFirst()
            assertEquals("", c.getString(0))
        }
        helper.close()
    }

    @Test
    fun `migration to version 8 adds shipping-known and model-number columns`() {
        val helper =
            FrameworkSQLiteOpenHelperFactory().create(
                SupportSQLiteOpenHelper.Configuration
                    .builder(ApplicationProvider.getApplicationContext())
                    .name(null)
                    .callback(
                        object : SupportSQLiteOpenHelper.Callback(7) {
                            override fun onCreate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                                db.execSQL("CREATE TABLE watched_products (id INTEGER PRIMARY KEY, title TEXT NOT NULL)")
                                db.execSQL("CREATE TABLE offers (id INTEGER PRIMARY KEY, productId INTEGER NOT NULL, shipping REAL NOT NULL)")
                            }

                            override fun onUpgrade(
                                db: androidx.sqlite.db.SupportSQLiteDatabase,
                                oldVersion: Int,
                                newVersion: Int,
                            ) = Unit
                        },
                    ).build(),
            )
        val sql = helper.writableDatabase
        sql.execSQL("INSERT INTO watched_products (id, title) VALUES (1, 'Drive')")
        sql.execSQL("INSERT INTO offers (productId, shipping) VALUES (1, 0.0)")

        migratePriceDrop7To8(sql)

        sql.query("SELECT shippingKnown FROM offers").use { c ->
            c.moveToFirst()
            assertEquals(0, c.getInt(0))
        }
        sql.query("SELECT equivalentPartNumbers FROM watched_products").use { c ->
            c.moveToFirst()
            assertEquals("", c.getString(0))
        }
        helper.close()
    }

    private fun discoveryReturns(vararg products: ResolvedProduct) {
        coEvery { discovery.discover(any()) } returns
            ProductDiscoveryResult(query = "q", target = ProductIdentity(), products = products.toList(), providerDiagnostics = emptyList())
    }

    private fun resolved(
        id: String,
        classification: MatchClassification,
        vararg offers: ProductOffer,
    ) = ResolvedProduct(
        canonicalProductId = id,
        candidate = ProductCandidate(provider = PROVIDER, title = id, sourceUrl = "https://example.com/$id"),
        assessment = MatchAssessment(if (classification == MatchClassification.EXACT) 1.0 else 0.5, classification, emptyList(), emptyList()),
        offers = offers.sortedBy { it.totalPrice.amountMinor },
    )

    private fun offer(
        store: String,
        price: Double,
    ): ProductOffer {
        val money = Money(Math.round(price * 100), "USD")
        return ProductOffer(
            merchant = Merchant(store.lowercase().replace(' ', '-'), store),
            listingId = "$store-$price",
            itemPrice = money,
            totalPrice = money,
            availability = Availability.IN_STOCK,
            condition = ItemCondition.NEW,
            productUrl = "https://example.com/${store.replace(' ', '-')}",
            observedAt = Instant.now(),
            provider = PROVIDER,
        )
    }

    private companion object {
        val PROVIDER = ProviderRef("searchapi", "byok")
    }
}
