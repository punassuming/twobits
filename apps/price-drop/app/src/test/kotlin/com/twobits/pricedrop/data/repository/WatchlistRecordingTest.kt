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
import com.twobits.pricedrop.data.research.CouponSite
import com.twobits.pricedrop.data.research.PAGE_SOURCE
import com.twobits.pricedrop.data.research.PagePriceReader
import com.twobits.pricedrop.data.research.RESEARCH_SOURCE
import com.twobits.pricedrop.data.research.ResearchRunLog
import com.twobits.pricedrop.data.research.couponSitePages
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
import com.twobits.pricedrop.domain.product.ProviderDiagnostic
import com.twobits.pricedrop.domain.product.ProviderRef
import com.twobits.pricedrop.domain.product.ProviderStatus
import com.twobits.pricedrop.domain.product.ResolvedProduct
import com.twobits.pricedrop.domain.tracking.TrackedOffer
import com.twobits.webresearch.ListingPageData
import com.twobits.webresearch.LoadedPage
import com.twobits.webresearch.ResearchTab
import com.twobits.webresearch.ResearchTabState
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
    private val pages = mutableMapOf<String, LoadedPage?>()
    private val pageReader =
        object : PagePriceReader {
            override suspend fun read(
                url: String,
                onOpen: () -> Unit,
            ): LoadedPage? = pages[url]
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
                discoveryCoordinator = discovery,
                observationRepository = PriceObservationRepository(db.priceObservationDao()),
                subscriptionRepository = mockk<SubscriptionRepository>(relaxed = true),
                pageReader = pageReader,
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
    fun `research saves the prices it read under Other sellers and checks keep them`() =
        runTest {
            // Rich, Dec 30: research found $199.99 at Best Buy and Target and the watch never showed it.
            val id = db.watchedProductDao().insert(WatchedProduct(title = "AirPods Pro 3"))
            repo.watchPage(id, "https://www.apple.com/p/1", 249.0)
            val finds =
                listOf(
                    ResearchTab("https://www.bestbuy.com/site/1", "bestbuy.com", state = ResearchTabState.PRICED, price = 199.99),
                    ResearchTab("https://www.target.com/p/2", "target.com", state = ResearchTabState.PRICED, price = 199.99),
                    // A watched page is left to the checks.
                    ResearchTab("https://www.apple.com/p/1", "apple.com", state = ResearchTabState.PRICED, price = 249.0),
                )
            val log = ResearchRunLog("research", db.watchedProductDao().getById(id)!!)

            assertEquals(2, repo.recordResearchPrices(id, finds, log))
            // A second run replaces a page's research price rather than adding another.
            repo.recordResearchPrices(id, listOf(finds[0].copy(price = 189.99)))
            // A check clears what store searches found, not what research read.
            db.offerDao().deleteSearchOffers(id, PAGE_SOURCE)

            val research = db.offerDao().getForProduct(id).filter { it.source == RESEARCH_SOURCE }
            assertEquals(listOf("bestbuy.com" to 189.99, "target.com" to 199.99), research.map { it.retailer to it.effectivePrice })
            assertTrue(
                db
                    .activityDao()
                    .observeForProduct(id)
                    .first()
                    .any { it.type == ActivityType.RESEARCHED.value && it.detail.contains("$199.99 at bestbuy.com") },
            )
            assertTrue(log.toJson().contains("\"how\": \"Found sources\""))

            // Watching a page research saved hands it to the checks: its research price goes.
            repo.watchPage(id, "https://www.target.com/p/2", 199.99)
            assertEquals(
                listOf("bestbuy.com"),
                db
                    .offerDao()
                    .getForProduct(id)
                    .filter { it.source == RESEARCH_SOURCE }
                    .map { it.retailer },
            )
        }

    @Test
    fun `research unwraps a saved Google redirect and skips Google's own pages`() =
        runTest {
            // Codex on #267: a link saved before redirects were unwrapped still reaches the store.
            val id =
                db.watchedProductDao().insert(
                    WatchedProduct(title = "AirPods Pro 3", productUrl = "https://www.google.com/url?q=https%3A%2F%2Fwww.target.com%2Fp%2Fa-1&sa=U"),
                )
            coEvery { discovery.discover(any()) } throws IllegalStateException("no search here")

            val urls = repo.researchPages(id)

            assertEquals(listOf("https://www.target.com/p/a-1"), urls)
        }

    @Test
    fun `a watched page saved as a Google redirect moves to its store page`() =
        runTest {
            // Codex on #267: research and the watch must name the page the same way.
            val redirect = "https://www.google.com/url?q=https%3A%2F%2Fwww.target.com%2Fp%2Fa-1&sa=U"
            val id = db.watchedProductDao().insert(WatchedProduct(title = "AirPods Pro 3"))
            repo.watchPage(id, redirect, 229.0)
            coEvery { discovery.discover(any()) } throws IllegalStateException("no search here")

            repo.researchPages(id)

            assertEquals(setOf("https://www.target.com/p/a-1"), repo.watchedPages(id))
            assertEquals("https://www.target.com/p/a-1", db.watchedProductDao().getById(id)!!.productUrl)
        }

    @Test
    fun `a coupon check keeps codes from the coupon sites it could read`() =
        runTest {
            // Rich, Dec 29: search common coupon sites by URL instead of a coupon service.
            val product = WatchedProduct(title = "Dowinx B61A Gaming Chair", productUrl = "https://www.newegg.com/p/1")
            val id = db.watchedProductDao().insert(product)
            repo.addManualCoupon(id, "MYCODE", "")
            val dealnews = couponSitePages(product).first { it.site == CouponSite.DEALNEWS }.url
            pages[dealnews] = LoadedPage(dealnews, ListingPageData(text = "Dowinx B61A Gaming Chair for $103 with code AK13"), 200, null, "")

            repo.fetchCoupons(id, product.title)

            val coupons = db.couponDao().getForProduct(id)
            assertEquals(setOf("MYCODE", "AK13"), coupons.map { it.code }.toSet())
            assertEquals("site:dealnews", coupons.first { it.code == "AK13" }.source)

            // A later check that reads only an error page (Codex on #266), or nothing, keeps what the last one found.
            pages[dealnews] = LoadedPage(dealnews, ListingPageData(text = "Too many requests"), 429, null, "")
            repo.fetchCoupons(id, product.title)
            assertEquals(
                setOf("MYCODE", "AK13"),
                db
                    .couponDao()
                    .getForProduct(id)
                    .map { it.code }
                    .toSet(),
            )
            pages.clear()
            repo.fetchCoupons(id, product.title)
            assertEquals(
                setOf("MYCODE", "AK13"),
                db
                    .couponDao()
                    .getForProduct(id)
                    .map { it.code }
                    .toSet(),
            )

            // Search-result promotions are replaced on each offer refresh; coupon-site codes stay.
            db.couponDao().deleteProviderPromotions(id)
            assertEquals(
                setOf("MYCODE", "AK13"),
                db
                    .couponDao()
                    .getForProduct(id)
                    .map { it.code }
                    .toSet(),
            )
        }

    @Test
    fun `a watch on one page reads that page on each check, whatever the site`() =
        runTest {
            // Rich, Dec 26: any price found can become a recurring check.
            val url = "https://shop.example.com/sony-remote"
            val id = db.watchedProductDao().insert(WatchedProduct(title = "Sony remote", productUrl = url, source = PAGE_SOURCE))
            pages[url] = LoadedPage(url, ListingPageData(title = "Sony remote", price = 12.5, currency = "USD"), 200, null, "")

            repo.refreshPrice(id, force = true)

            assertEquals(12.5, db.watchedProductDao().getById(id)!!.currentPrice, 0.001)
            assertEquals(listOf(12.5), db.priceEventDao().getForProduct(id).map { it.price })
            // The stores weren't searched: the page is the source.
            io.mockk.coVerify(exactly = 0) { discovery.discover(any()) }
        }

    @Test
    fun `a dismissed page is never the price a store search records`() =
        runTest {
            // Codex on #273: hiding a source must also keep its price out of the item's history.
            val id =
                db.watchedProductDao().insert(
                    WatchedProduct(title = "WD Red Plus 4TB", canonicalProductId = "pd_watched", pinnedStore = TrackedOffer.ANY_STORE),
                )
            discoveryReturns(resolved("pd_watched", MatchClassification.EXACT, offer("Target", 99.0), offer("Best Buy", 109.0)))

            repo.dismissSource(id, "https://example.com/Target")
            repo.refreshPrice(id, force = true)

            assertEquals(listOf(109.0), db.priceEventDao().getForProduct(id).map { it.price })
            assertEquals(
                listOf("https://example.com/Best-Buy"),
                db
                    .offerDao()
                    .getForProduct(id)
                    .filter { it.state != "dismissed" }
                    .map { it.url },
            )
        }

    @Test
    fun `a watched page that shows no price records a missed check`() =
        runTest {
            val url = "https://shop.example.com/sony-remote"
            val id = db.watchedProductDao().insert(WatchedProduct(title = "Sony remote", productUrl = url, source = PAGE_SOURCE, currentPrice = 12.5))
            pages[url] = LoadedPage(url, ListingPageData(title = "Sony remote", text = "Out of stock"), 200, null, "")

            repo.refreshPrice(id, force = true)

            assertTrue(db.priceEventDao().getForProduct(id).isEmpty())
            val activity = db.activityDao().observeForProduct(id).first()
            assertEquals(1, activity.count { it.type == ActivityType.CHECK_MISSED.value })
            assertEquals(12.5, db.watchedProductDao().getById(id)!!.currentPrice, 0.001)
        }

    @Test
    fun `watching a page found by research makes it the watch's source`() =
        runTest {
            val id = db.watchedProductDao().insert(WatchedProduct(title = "Sony remote", canonicalProductId = "pd_watched"))
            repo.watchPage(id, "https://www.ebay.com/itm/1", 9.99)

            val product = db.watchedProductDao().getById(id)!!
            assertEquals(PAGE_SOURCE, product.source)
            assertEquals("https://www.ebay.com/itm/1", product.productUrl)
            assertEquals(9.99, product.currentPrice, 0.001)

            repo.stopWatchingPage(id, "https://www.ebay.com/itm/1")
            assertEquals("", db.watchedProductDao().getById(id)!!.source)
        }

    @Test
    fun `a watch can read several pages and follows the cheapest`() =
        runTest {
            // Rich, Dec 29: several links on one watch, each read on every check.
            val a = "https://shop-a.example.com/airpods"
            val b = "https://shop-b.example.com/airpods"
            val id = db.watchedProductDao().insert(WatchedProduct(title = "AirPods Pro 3"))
            repo.watchPage(id, a, 229.0)
            repo.watchPage(id, b, 219.0)

            var product = db.watchedProductDao().getById(id)!!
            assertEquals(setOf(a, b), repo.watchedPages(id))
            assertEquals(b, product.productUrl)
            assertEquals(219.0, product.currentPrice, 0.001)

            pages[a] = LoadedPage(a, ListingPageData(title = "AirPods Pro 3", price = 199.0, currency = "USD"), 200, null, "")
            pages[b] = LoadedPage(b, ListingPageData(title = "AirPods Pro 3", text = "Out of stock"), 200, null, "")
            repo.refreshPrice(id, force = true)

            product = db.watchedProductDao().getById(id)!!
            assertEquals(a, product.productUrl)
            assertEquals(199.0, product.currentPrice, 0.001)
            // Both pages stay watched; the one with no price says so on the next check's note.
            assertEquals(setOf(a, b), repo.watchedPages(id))
            io.mockk.coVerify(exactly = 0) { discovery.discover(any()) }
        }

    @Test
    fun `removing one of several pages keeps the others, and removing the last goes back to store searches`() =
        runTest {
            val a = "https://shop-a.example.com/airpods"
            val b = "https://shop-b.example.com/airpods"
            val id = db.watchedProductDao().insert(WatchedProduct(title = "AirPods Pro 3"))
            repo.watchPage(id, a, 229.0)
            repo.watchPage(id, b, 219.0)

            repo.stopWatchingPage(id, b)
            var product = db.watchedProductDao().getById(id)!!
            assertEquals(PAGE_SOURCE, product.source)
            assertEquals(a, product.productUrl)
            // The price follows the page that's left (Codex on #264).
            assertEquals(229.0, product.currentPrice, 0.001)
            assertEquals(setOf(a), repo.watchedPages(id))

            repo.stopWatchingPage(id, a)
            product = db.watchedProductDao().getById(id)!!
            assertEquals("", product.source)
            assertTrue(repo.watchedPages(id).isEmpty())
        }

    @Test
    fun `a page removed while a check reads it stays removed`() =
        runTest {
            // Codex on #264: the check must not write the page back.
            val a = "https://shop-a.example.com/airpods"
            val b = "https://shop-b.example.com/airpods"
            val id = db.watchedProductDao().insert(WatchedProduct(title = "AirPods Pro 3"))
            repo.watchPage(id, a, 229.0)
            repo.watchPage(id, b, 219.0)
            val removingReader =
                object : PagePriceReader {
                    override suspend fun read(
                        url: String,
                        onOpen: () -> Unit,
                    ): LoadedPage? {
                        // Pages are read cheapest first: b, then a. Remove a while b is read.
                        if (url == b) repo.stopWatchingPage(id, a)
                        return LoadedPage(url, ListingPageData(title = "AirPods Pro 3", price = 199.0, currency = "USD"), 200, null, "")
                    }
                }
            val racing =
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
                    pageReader = removingReader,
                )

            racing.refreshPrice(id, force = true)

            assertEquals(setOf(b), repo.watchedPages(id))
        }

    @Test
    fun `a page watched before this version joins the list when another page is added`() =
        runTest {
            val old = "https://shop.example.com/sony-remote"
            val id = db.watchedProductDao().insert(WatchedProduct(title = "Sony remote", productUrl = old, source = PAGE_SOURCE, currentPrice = 12.5))
            assertEquals(setOf(old), repo.watchedPages(id))

            repo.watchPage(id, "https://other.example.com/sony-remote", 14.0)

            assertEquals(setOf(old, "https://other.example.com/sony-remote"), repo.watchedPages(id))
            assertEquals(old, db.watchedProductDao().getById(id)!!.productUrl)
        }

    @Test
    fun `a watched page the site says is gone records a missed check, not its old price`() =
        runTest {
            // Codex on #260: a 410 page can keep a price in its data.
            val url = "https://shop.example.com/sony-remote"
            val id = db.watchedProductDao().insert(WatchedProduct(title = "Sony remote", productUrl = url, source = PAGE_SOURCE, currentPrice = 12.5))
            pages[url] = LoadedPage(url, ListingPageData(title = "Sony remote", price = 9.0, currency = "USD"), 410, null, "")

            repo.refreshPrice(id, force = true)

            assertTrue(db.priceEventDao().getForProduct(id).isEmpty())
            assertEquals(12.5, db.watchedProductDao().getById(id)!!.currentPrice, 0.001)
        }

    @Test
    fun `picking a store leaves page-watch mode`() =
        runTest {
            // Codex on #260: a page watch would ignore the store picked.
            val id = db.watchedProductDao().insert(WatchedProduct(title = "Sony remote", productUrl = "https://a.com/1", source = PAGE_SOURCE))
            repo.setPinnedStore(id, "target")
            val product = db.watchedProductDao().getById(id)!!
            assertEquals("", product.source)
            assertEquals("target", product.pinnedStore)
        }

    @Test
    fun `research opens the watched page first, then each offer once`() {
        val order =
            researchPageOrder(
                current = "https://a.com/1",
                found = listOf("https://b.com/2", "https://a.com/1", "not a link"),
                saved = listOf("https://c.com/3") + (1..20).map { "https://d.com/$it" },
            )
        assertEquals(listOf("https://a.com/1", "https://b.com/2", "https://c.com/3"), order.take(3))
        assertEquals(WatchlistRepository.MAX_RESEARCH_PAGES, order.size)
    }

    @Test
    fun `Google's pages don't use up research slots`() {
        // Codex on #267: 12 Google pages ahead of a store page left research empty.
        val order =
            researchPageOrder(
                current = "",
                found = (1..12).map { "https://www.google.com/shopping/product/$it" } + "https://www.bestbuy.com/site/1.p",
                saved = emptyList(),
            )
        assertEquals(listOf("https://www.bestbuy.com/site/1.p"), order)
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

    @Test
    fun `search with no service says so`() =
        runTest {
            discoveryReturns()

            assertEquals(SearchProblem.NoService, repo.searchProductsWithStatus("fenix 9 pro").problem)
        }

    @Test
    fun `search through Pro that fails says Pro is unavailable`() =
        runTest {
            coEvery { discovery.discover(any()) } returns
                ProductDiscoveryResult(
                    query = "q",
                    target = ProductIdentity(),
                    products = emptyList(),
                    providerDiagnostics = listOf(ProviderDiagnostic(PRO_GATEWAY_ID, ProviderStatus.ERROR, 10, 0, "HTTP 404")),
                )

            assertEquals(SearchProblem.ProUnavailable, repo.searchProductsWithStatus("fenix 9 pro").problem)
        }

    @Test
    fun `search with only close matches returns them, marked`() =
        runTest {
            coEvery { discovery.discover(any()) } returns
                ProductDiscoveryResult(
                    query = "q",
                    target = ProductIdentity(),
                    products = emptyList(),
                    providerDiagnostics = listOf(ProviderDiagnostic("serper", ProviderStatus.SUCCESS, 10, 1)),
                    looseMatches = listOf(resolved("Garmin fenix 8 Pro", MatchClassification.UNRELATED)),
                )

            val outcome = repo.searchProductsWithStatus("fenix 9 pro")

            assertTrue(outcome.closeMatchesOnly)
            assertEquals(listOf("Garmin fenix 8 Pro"), outcome.hits.map { it.title })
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
