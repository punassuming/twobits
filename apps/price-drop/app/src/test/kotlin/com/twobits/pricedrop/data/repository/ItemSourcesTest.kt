package com.twobits.pricedrop.data.repository

import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.twobits.billing.SubscriptionRepository
import com.twobits.pricedrop.data.local.PriceDropDatabase
import com.twobits.pricedrop.data.model.SourceState
import com.twobits.pricedrop.data.model.WatchedProduct
import com.twobits.pricedrop.data.remote.PriceDropApiClient
import com.twobits.pricedrop.data.research.PAGE_SOURCE
import com.twobits.pricedrop.data.research.PagePriceReader
import com.twobits.pricedrop.data.research.RESEARCH_SOURCE
import com.twobits.pricedrop.di.migratePriceDrop8To9
import com.twobits.pricedrop.di.migratePriceDrop9To10
import com.twobits.pricedrop.domain.aggregation.ProductDiscoveryCoordinator
import com.twobits.webresearch.LoadedPage
import com.twobits.webresearch.ResearchTab
import com.twobits.webresearch.ResearchTabState
import io.mockk.mockk
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** An item's sources (Dec 30 plan): pinned pages are checked, found ones wait, dismissed ones stay gone. */
@RunWith(RobolectricTestRunner::class)
@Config(application = android.app.Application::class, sdk = [35])
class ItemSourcesTest {
    private lateinit var db: PriceDropDatabase
    private lateinit var repo: WatchlistRepository
    private val pageReader =
        object : PagePriceReader {
            override suspend fun read(
                url: String,
                onOpen: () -> Unit,
            ): LoadedPage? = null
        }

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
                discoveryCoordinator = mockk<ProductDiscoveryCoordinator>(relaxed = true),
                observationRepository = PriceObservationRepository(db.priceObservationDao()),
                subscriptionRepository = mockk<SubscriptionRepository>(relaxed = true),
                pageReader = pageReader,
            )
    }

    @After
    fun tearDown() = db.close()

    private fun priced(
        url: String,
        price: Double,
    ) = ResearchTab(url, url.substringAfter("www.").substringBefore('/'), state = ResearchTabState.PRICED, price = price)

    @Test
    fun `tracking picked sources pins the ticked pages, keeps the rest as found, and starts at the cheapest`() =
        runTest {
            val added =
                repo.trackItem(
                    WatchedProduct(title = "AirPods Pro 3", model = "MFHP4LL/A"),
                    pinned = listOf(PickedSource("https://www.target.com/p/2", 199.99), PickedSource("https://www.amazon.com/dp/3", 219.0)),
                    found = listOf(PickedSource("https://www.walmart.com/ip/4", 229.0), PickedSource("https://www.target.com/p/2", 199.99)),
                )

            val id = (added as AddResult.Added).id
            val product = db.watchedProductDao().getById(id)!!
            assertEquals(PAGE_SOURCE, product.source)
            assertEquals("https://www.target.com/p/2", product.productUrl)
            assertEquals(199.99, product.currentPrice, 0.001)
            val offers = db.offerDao().getForProduct(id)
            assertEquals(setOf("https://www.target.com/p/2", "https://www.amazon.com/dp/3"), offers.filter { it.state == SourceState.PINNED }.map { it.url }.toSet())
            // A ticked page isn't saved a second time as found.
            assertEquals(listOf("https://www.walmart.com/ip/4"), offers.filter { it.state == SourceState.FOUND }.map { it.url })
            assertEquals(setOf("https://www.target.com/p/2", "https://www.amazon.com/dp/3"), repo.watchedPages(id))
            assertEquals(1, db.priceEventDao().getForProduct(id).size)
        }

    @Test
    fun `a page found for the first time is new, and one found again keeps being seen`() =
        runTest {
            val id = db.watchedProductDao().insert(WatchedProduct(title = "AirPods Pro 3"))
            repo.recordResearchPrices(id, listOf(priced("https://www.bestbuy.com/site/1", 199.99)))
            assertFalse(
                db
                    .offerDao()
                    .getForProduct(id)
                    .single()
                    .seen,
            )

            repo.markSourcesSeen(id)
            repo.recordResearchPrices(id, listOf(priced("https://www.bestbuy.com/site/1", 189.99), priced("https://www.target.com/p/2", 199.99)))

            val byUrl = db.offerDao().getForProduct(id).associateBy { it.url }
            assertTrue(byUrl.getValue("https://www.bestbuy.com/site/1").seen)
            assertEquals(189.99, byUrl.getValue("https://www.bestbuy.com/site/1").effectivePrice, 0.001)
            assertFalse(byUrl.getValue("https://www.target.com/p/2").seen)
            assertTrue(byUrl.values.all { it.state == SourceState.FOUND })
        }

    @Test
    fun `a dismissed source is never saved again by research`() =
        runTest {
            val id = db.watchedProductDao().insert(WatchedProduct(title = "AirPods Pro 3"))
            repo.recordResearchPrices(id, listOf(priced("https://www.bestbuy.com/site/1", 199.99)))

            repo.dismissSource(id, "https://www.bestbuy.com/site/1")
            repo.recordResearchPrices(id, listOf(priced("https://www.bestbuy.com/site/1", 149.99)))

            val offer = db.offerDao().getForProduct(id).single()
            assertEquals(SourceState.DISMISSED, offer.state)
            assertEquals(199.99, offer.effectivePrice, 0.001)
            assertEquals(listOf("https://www.bestbuy.com/site/1"), db.offerDao().getDismissedUrls(id))
        }

    @Test
    fun `dismissing a watched page stops reading it`() =
        runTest {
            val id = db.watchedProductDao().insert(WatchedProduct(title = "AirPods Pro 3"))
            repo.watchPage(id, "https://www.target.com/p/2", 199.99)
            repo.watchPage(id, "https://www.amazon.com/dp/3", 219.0)

            repo.dismissSource(id, "https://www.target.com/p/2")

            assertEquals(setOf("https://www.amazon.com/dp/3"), repo.watchedPages(id))
            assertEquals(
                SourceState.DISMISSED,
                db
                    .offerDao()
                    .getForProduct(id)
                    .single { it.url == "https://www.target.com/p/2" }
                    .state,
            )
        }

    @Test
    fun `migration to version 9 makes watched pages pinned and research prices found`() {
        val helper =
            FrameworkSQLiteOpenHelperFactory().create(
                SupportSQLiteOpenHelper.Configuration
                    .builder(ApplicationProvider.getApplicationContext())
                    .name(null)
                    .callback(
                        object : SupportSQLiteOpenHelper.Callback(8) {
                            override fun onCreate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                                db.execSQL("CREATE TABLE offers (id INTEGER PRIMARY KEY, productId INTEGER NOT NULL, source TEXT NOT NULL)")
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
        sql.execSQL("INSERT INTO offers (productId, source) VALUES (1, '$PAGE_SOURCE'), (1, '$RESEARCH_SOURCE'), (1, 'serper')")

        migratePriceDrop8To9(sql)

        sql.query("SELECT source, state, condition, seen FROM offers ORDER BY id").use { c ->
            val rows = mutableListOf<List<Any>>()
            while (c.moveToNext()) rows += listOf(c.getString(0), c.getString(1), c.getString(2), c.getInt(3))
            assertEquals(
                listOf(
                    listOf(PAGE_SOURCE, SourceState.PINNED, "new", 1),
                    listOf(RESEARCH_SOURCE, SourceState.FOUND, "new", 1),
                    listOf("serper", "", "new", 1),
                ),
                rows,
            )
        }
        helper.close()
    }

    @Test
    fun `research saves used finds as used sources and records the lowest used price as its own chart line`() =
        runTest {
            val id = db.watchedProductDao().insert(WatchedProduct(title = "AirPods Pro 3"))
            repo.recordResearchPrices(
                id,
                listOf(
                    priced("https://www.bestbuy.com/site/1", 199.99),
                    priced("https://www.ebay.com/itm/2", 149.0).copy(condition = "used"),
                    priced("https://swappa.com/listing/view/3", 139.0).copy(condition = "used"),
                ),
            )
            val offers = db.offerDao().getForProduct(id)
            assertEquals("new", offers.single { it.url.contains("bestbuy") }.condition)
            assertEquals(setOf("used"), offers.filter { !it.url.contains("bestbuy") }.map { it.condition }.toSet())
            val usedLine =
                db
                    .priceObservationDao()
                    .observeForProduct(id)
                    .first()
                    .filter { it.merchantId == "Used, lowest" }
            assertEquals(listOf(13900L), usedLine.map { it.totalPriceMinor })
            // Research never moves the item's own price.
            assertEquals(0.0, db.watchedProductDao().getById(id)!!.currentPrice, 0.0)
        }

    @Test
    fun `migration to version 10 adds the used deal settings, off`() {
        val helper =
            FrameworkSQLiteOpenHelperFactory().create(
                SupportSQLiteOpenHelper.Configuration
                    .builder(ApplicationProvider.getApplicationContext())
                    .name(null)
                    .callback(
                        object : SupportSQLiteOpenHelper.Callback(9) {
                            override fun onCreate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                                db.execSQL("CREATE TABLE watched_products (id INTEGER PRIMARY KEY, title TEXT NOT NULL)")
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
        sql.execSQL("INSERT INTO watched_products (title) VALUES ('AirPods Pro 3')")

        migratePriceDrop9To10(sql)

        sql.query("SELECT usedAlerts, usedTargetPrice, usedCheckedAt FROM watched_products").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals(listOf(0, 0.0, 0L), listOf(c.getInt(0), c.getDouble(1), c.getLong(2)))
        }
        helper.close()
    }
}
