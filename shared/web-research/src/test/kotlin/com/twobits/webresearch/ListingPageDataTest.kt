package com.twobits.webresearch

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

class ListingPageDataTest {
    private fun page(
        jsonld: List<String> = emptyList(),
        meta: Map<String, String> = emptyMap(),
        title: String = "Page",
        text: String = "Listing text",
        shown: String? = null,
    ): String =
        JsonObject()
            .apply {
                addProperty("title", title)
                add("jsonld", JsonArray().apply { jsonld.forEach { add(it) } })
                add("meta", JsonObject().apply { meta.forEach { (k, v) -> addProperty(k, v) } })
                addProperty("text", text)
                shown?.let { add("shown", JsonObject().apply { addProperty("price", it) }) }
            }.toString()

    @Test
    fun priceShownOnThePageCountsWhenItsDataHasNone() {
        // Rich's Dec 30 run: Best Buy's AirPods Pro 3 page showed $199.99 with no price in its data.
        val ld = """{"@context":"https://schema.org","@type":"Product","name":"Apple - AirPods Pro 3"}"""
        val data = parseListingPage(page(jsonld = listOf(ld), text = "Apple - AirPods Pro 3\nModel: MFHP4LL/A\n4.8 (13,825)\n$199\n99\nSave $50", shown = "199.99"))
        assertEquals(199.99, data.price!!, 0.001)
        assertEquals("USD", data.currency)
        assertEquals(PriceSource.SHOWN, data.priceFrom)
    }

    @Test
    fun theItemsOwnCodesComeFromItsListingData() {
        val ld =
            """{"@type":"Product","name":"Sony WH-1000XM6","gtin12":"027242934507","mpn":"WH1000XM6/B","sku":6505727,
              "model":{"@type":"ProductModel","name":"WH-1000XM6"},"offers":{"@type":"Offer","price":"429.99","priceCurrency":"USD"}}"""
        val data = parseListingPage(page(jsonld = listOf(ld)))
        assertEquals("027242934507", data.gtin)
        assertEquals("WH1000XM6/B", data.mpn)
        assertEquals("WH-1000XM6", data.model)
        assertEquals("6505727", data.sku)
    }

    @Test
    fun theKindOfProductComesFromItsCategoryOrBreadcrumbs() {
        val product = """{"@type":"Product","name":"Case","category":"Electronics > Audio > Headphone Cases"}"""
        assertEquals("Headphone Cases", parseListingPage(page(jsonld = listOf(product))).category)
        val crumbs =
            """{"@type":"BreadcrumbList","itemListElement":[{"@type":"ListItem","position":1,"name":"Audio"},
              {"@type":"ListItem","position":2,"item":{"name":"Headphones"}},{"@type":"ListItem","position":3,"name":"Sony WH-1000XM6"}]}"""
        val ld = """{"@type":"Product","name":"Sony WH-1000XM6"}"""
        assertEquals("Headphones", parseListingPage(page(jsonld = listOf(ld, crumbs))).category)
    }

    @Test
    fun pageDataPriceWinsOverTheShownPrice() {
        val ld = """{"@type":"Product","name":"Remote","offers":{"@type":"Offer","price":"18.00","priceCurrency":"USD"}}"""
        val data = parseListingPage(page(jsonld = listOf(ld), shown = "50.00"))
        assertEquals(18.0, data.price!!, 0.001)
        assertEquals(PriceSource.LISTING_DATA, data.priceFrom)
        assertTrue(describeListingPage(page(jsonld = listOf(ld), shown = "50.00")).contains("price \$18.00 from ${PriceSource.LISTING_DATA}"))
    }

    @Test
    fun whereTheOffersDisagreeAShownPriceCountsOnlyWhenItIsOneOfThem() {
        // Codex on #269: a $9 to $40 range must not become a $9 listing because "$9" is prominent.
        val range = """{"@type":"Product","name":"Tee","offers":{"@type":"AggregateOffer","lowPrice":"9.00","highPrice":"40.00","priceCurrency":"USD"}}"""
        assertNull(parseListingPage(page(jsonld = listOf(range), shown = "12.00")).price)
        // New and open-box offers at two prices: the price the page shows is the new one.
        val newAndOpenBox =
            """{"@type":"Product","name":"AirPods Pro 3","offers":[""" +
                """{"@type":"Offer","price":"199.99","priceCurrency":"USD","itemCondition":"https://schema.org/NewCondition"},""" +
                """{"@type":"Offer","price":"169.99","priceCurrency":"USD","itemCondition":"https://schema.org/UsedCondition"}]}"""
        val data = parseListingPage(page(jsonld = listOf(newAndOpenBox), shown = "199.99"))
        assertEquals(199.99, data.price!!, 0.001)
        assertEquals(PriceSource.SHOWN, data.priceFrom)
        assertNull(parseListingPage(page(jsonld = listOf(newAndOpenBox), shown = "50.00")).price)
    }

    @Test
    fun aShownPriceKeepsThePagesOwnCurrency() {
        // Codex on #269: a Canadian page's "$199.99" isn't US dollars.
        val data = parseListingPage(page(meta = mapOf("product:price:currency" to "CAD"), shown = "199.99"))
        assertEquals(199.99, data.price!!, 0.001)
        assertEquals("CAD", data.currency)
    }

    @Test
    fun aShownPriceThatIsNoNumberIsLeftOut() {
        val data = parseListingPage(page(shown = "free"))
        assertNull(data.price)
        assertNull(data.priceFrom)
    }

    @Test
    fun aMalformedShownValueDoesNotLoseTheRestOfThePage() {
        val json =
            JsonObject()
                .apply {
                    addProperty("title", "Remote")
                    add("meta", JsonObject().apply { addProperty("og:price:amount", "12.50") })
                    addProperty("text", "Remote")
                    addProperty("shown", "199.99")
                }.toString()
        val data = parseListingPage(json)
        assertEquals(12.5, data.price!!, 0.001)
        assertEquals(PriceSource.META_TAGS, data.priceFrom)
    }

    @Test
    fun productOfferGivesPriceConditionAndStatus() {
        val ld =
            """{"@context":"https://schema.org","@type":"Product","name":"Sony RMF-TX520U Voice Remote",""" +
                """"offers":{"@type":"Offer","price":"18.00","priceCurrency":"USD","itemCondition":"https://schema.org/UsedCondition",""" +
                """"availability":"https://schema.org/InStock"}}"""
        val data = parseListingPage(page(jsonld = listOf(ld)))
        assertEquals("Sony RMF-TX520U Voice Remote", data.title)
        assertEquals(18.0, data.price!!, 0.001)
        assertEquals("Used", data.condition)
        assertEquals("available", data.availability)
    }

    @Test
    fun graphsArraysAndSoldOffersAreRead() {
        val ld =
            """{"@graph":[{"@type":"BreadcrumbList"},{"@type":["Product"],"name":"Remote",""" +
                """"offers":[{"@type":"Offer","price":1299.5,"availability":"http://schema.org/SoldOut"}]}]}"""
        val data = parseListingPage(page(jsonld = listOf("""{"@type":"WebSite"}""", ld)))
        assertEquals(1299.5, data.price!!, 0.001)
        assertEquals("no longer available", data.availability)
        val shown = data.toReaderText(2_000)
        assertTrue(shown.contains("Status: no longer available"))
        assertTrue(!shown.contains("sold", ignoreCase = true))
    }

    @Test
    fun aPriceRangeIsNotTheListingsPrice() {
        val ld = """{"@type":"Product","name":"Remote","offers":{"@type":"AggregateOffer","lowPrice":"9","highPrice":"40"}}"""
        assertNull(parseListingPage(page(jsonld = listOf(ld))).price)
        val same = """{"@type":"Product","name":"Remote","offers":{"@type":"AggregateOffer","lowPrice":"15","highPrice":"15"}}"""
        assertEquals(15.0, parseListingPage(page(jsonld = listOf(same))).price!!, 0.001)
    }

    @Test
    fun metaTagsAreTheFallback() {
        val data = parseListingPage(page(meta = mapOf("og:title" to "Sony remote", "product:price:amount" to "$22.00", "product:price:currency" to "USD")))
        assertEquals("Sony remote", data.title)
        assertEquals(22.0, data.price!!, 0.001)
    }

    @Test
    fun oddPriceSpecificationsNeverThrow() {
        val list = """{"@type":"Product","name":"Remote","offers":{"@type":"Offer","priceSpecification":[{"price":"16"}]}}"""
        assertEquals(16.0, parseListingPage(page(jsonld = listOf(list))).price!!, 0.001)
        val nullSpec = """{"@type":"Product","name":"Remote","offers":{"@type":"Offer","priceSpecification":null}}"""
        assertNull(parseListingPage(page(jsonld = listOf(nullSpec))).price)
        val text = """{"@type":"Product","name":"Remote","offers":{"@type":"Offer","priceSpecification":"call"}}"""
        assertEquals("Remote", parseListingPage(page(jsonld = listOf(text))).title)
        // meta that isn't an object
        assertEquals("", parseListingPage("""{"meta":[1,2],"jsonld":"x"}""").text)
    }

    @Test
    fun aRelatedProductsPriceIsNeverBorrowed() {
        val main = """{"@type":"Product","name":"Sony RMF-TX520U","offers":{"@type":"Offer","availability":"https://schema.org/InStock"}}"""
        val related = """{"@type":"Product","name":"Remote cover","offers":{"@type":"Offer","price":"6.99","priceCurrency":"USD"}}"""
        val data = parseListingPage(page(jsonld = listOf(main, related)))
        assertEquals("Sony RMF-TX520U", data.title)
        assertNull(data.price)
    }

    @Test
    fun aPriceSpecificationKeepsItsCurrency() {
        val yen = """{"@type":"Product","name":"Remote","offers":{"@type":"Offer","priceSpecification":{"price":1800,"priceCurrency":"JPY"}}}"""
        val data = parseListingPage(page(jsonld = listOf(yen)))
        assertEquals(1800.0, data.price!!, 0.001)
        assertEquals("JPY", data.currency)
        assertNull(pageDataPrice(data.toReaderText(2_000)))
    }

    @Test
    fun twitterDataCountsOnlyWhenLabelledAsAPrice() {
        assertNull(parseListingPage(page(meta = mapOf("twitter:label1" to "Storage", "twitter:data1" to "128 GB"))).price)
        assertNull(parseListingPage(page(meta = mapOf("twitter:label1" to "Price", "twitter:data1" to "128 GB"))).price)
        val priced = parseListingPage(page(meta = mapOf("twitter:label1" to "Price", "twitter:data1" to "$24.00")))
        assertEquals(24.0, priced.price!!, 0.001)
    }

    @Test
    fun offersAtDifferentPricesGiveNoPrice() {
        val two = """{"@type":"Product","name":"Remote","offers":[{"@type":"Offer","price":10,"availability":"https://schema.org/InStock"},{"@type":"Offer","price":50}]}"""
        val data = parseListingPage(page(jsonld = listOf(two)))
        assertNull(data.price)
        assertEquals("available", data.availability)
        val same = """{"@type":"Product","name":"Remote","offers":[{"@type":"Offer","price":12},{"@type":"Offer","price":"12.00"}]}"""
        assertEquals(12.0, parseListingPage(page(jsonld = listOf(same))).price!!, 0.001)
    }

    @Test
    fun metaTagsDontStandInForOffersThatDisagree() {
        val two = """{"@type":"Product","name":"Remote","offers":[{"@type":"Offer","price":10},{"@type":"Offer","price":50}]}"""
        assertNull(parseListingPage(page(jsonld = listOf(two), meta = mapOf("itemprop:price" to "10", "og:price:amount" to "10"))).price)
        val range = """{"@type":"Product","name":"Remote","offers":{"@type":"AggregateOffer","lowPrice":"9","highPrice":"40"}}"""
        assertNull(parseListingPage(page(jsonld = listOf(range), meta = mapOf("product:price:amount" to "9"))).price)
        // An unpriced main product still takes the page's own price tag.
        val unpriced = """{"@type":"Product","name":"Remote"}"""
        assertEquals(14.0, parseListingPage(page(jsonld = listOf(unpriced), meta = mapOf("og:price:amount" to "14"))).price!!, 0.001)
    }

    @Test
    fun priceSpecificationsAtDifferentPricesGiveNoPrice() {
        val two = """{"@type":"Product","name":"Remote","offers":{"@type":"Offer","priceSpecification":[{"price":80,"priceCurrency":"USD"},{"price":20,"priceCurrency":"USD"}]}}"""
        assertNull(parseListingPage(page(jsonld = listOf(two))).price)
    }

    @Test
    fun brokenOrEmptyPagesGiveNothing() {
        assertNull(parseListingPage("not json").price)
        assertNull(parseListingPage(page(jsonld = listOf("{broken"))).price)
        assertEquals("", parseListingPage("""{"error":"x"}""").text)
    }

    @Test
    fun evaluateJavascriptsQuotedResultIsUnwrapped() {
        val inner = page(meta = mapOf("og:price:amount" to "12"))
        val quoted = JsonPrimitive(inner).toString()
        assertEquals(12.0, parseListingPage(quoted).price!!, 0.001)
    }

    @Test
    fun readerTextCarriesThePriceLineAndRoundTrips() {
        val data = ListingPageData(title = "Remote", price = 18.0, currency = "USD", condition = "Used", availability = "available", text = "Works great")
        val text = data.toReaderText(2_000)
        assertTrue(text.startsWith("Title: Remote\nPrice: \$18.00 "))
        assertTrue(text.contains("Condition: Used"))
        assertTrue(text.contains("Status: available"))
        assertEquals(18.0, pageDataPrice(text)!!, 0.001)
        // Another currency is shown but never taken as a dollar price.
        val euros = ListingPageData(price = 18.0, currency = "EUR").toReaderText(2_000)
        assertNull(pageDataPrice(euros))
        assertNull(pageDataPrice("Price: \$18 from a snippet"))
    }

    @Test
    fun readerTextIgnoresTheDefaultLocale() {
        val before = Locale.getDefault()
        try {
            Locale.setDefault(Locale.GERMANY)
            val text = ListingPageData(price = 18.5, currency = "USD").toReaderText(2_000)
            assertTrue(text.contains("Price: \$18.50 "))
            assertEquals(18.5, pageDataPrice(text)!!, 0.001)
        } finally {
            Locale.setDefault(before)
        }
    }

    @Test
    fun siteGroupsSubdomains() {
        assertEquals("mercari.com", siteOf("https://www.mercari.com/us/item/m1/"))
        assertEquals("mercari.com", siteOf("https://m.mercari.com/x"))
        assertEquals("offerup.com", siteOf("https://offerup.com/item/detail/1"))
    }

    @Test
    fun aPageWithNoListingDataGivesThePriceUnderItsTitle() {
        // Dec 25 evening: Facebook listings carry no JSON-LD or price tags, so the hidden reader
        // logged "no listing price", though the page shows the price under the title.
        val text = "Marketplace\nSony Rm-YD103 smart TV remote control\n$10\nListed 2 weeks ago in Phoenix, AZ\nToday's picks\n$25\nSony soundbar"
        val data = parseListingPage(page(title = "Sony Rm-YD103 smart TV remote control", text = text))
        assertEquals(10.0, data.price!!, 0.001)
        assertEquals("USD", data.currency)
    }

    @Test
    fun noPriceIsTakenFromTextThatIsntRightUnderTheTitle() {
        // The title missing, the price further down, or a "cut" whose old price is lower: no price.
        val rise = "Sony Rm-YD103 smart TV remote control\n$20$15\nNear you"
        assertNull(parseListingPage(page(title = "Sony Rm-YD103 smart TV remote control | Facebook", text = rise)).price)
        val noTitle = "Log in to see more\n$10"
        assertNull(parseListingPage(page(title = "Sony Rm-YD103 smart TV remote control", text = noTitle)).price)
        val later = "Sony Rm-YD103 smart TV remote control\nListed today\nin Phoenix\nSimilar items\n$30"
        assertNull(parseListingPage(page(title = "Sony Rm-YD103 smart TV remote control", text = later)).price)
    }

    @Test
    fun aFacebookPriceCutGivesTheNewPrice() {
        // Rich's Dec 26 run: "$8" with "$10" struck through under the title, and a page title that
        // says more than the heading, so neither the old lone-price rule nor the title matched.
        val text =
            "facebook\nLog in\nMarketplace\nHome Audio & Video Systems\nSearch Marketplace\n" +
                "Sony Rm-YD103 smart TV remote control\n$8$10\nListed last Sunday in Gulfport, MS\nShips for $8.07"
        val title = "Sony Rm-YD103 smart TV remote control - Home Audio & Video Systems - Gulfport, Mississippi | Facebook Marketplace"
        assertEquals(8.0, parseListingPage(page(title = title, text = text)).price!!, 0.001)
        assertEquals(8.0, parseListingPage(page(title = title, text = text.replace("$8$10", "$8 $10"))).price!!, 0.001)
    }

    @Test
    fun theLineAboveFacebooksListedLineIsThePriceWhenTheTitleDoesntMatch() {
        val text = "facebook\nLog in\nSony Led Smart Tv Remote Control Rmt-tx100u Netflix Black\n$13.75\nListed last Sunday in Citrus Heights, CA"
        assertEquals(13.75, parseListingPage(page(title = "Facebook Marketplace", text = text)).price!!, 0.001)
    }

    @Test
    fun aListingThatShowsItsTitleIsntASignInWall() {
        val text = "facebook\nLog in\nSony Rm-YD103 smart TV remote control\nShips for $8.07\nSend seller a message"
        val title = "Sony Rm-YD103 smart TV remote control - Home Audio | Facebook Marketplace"
        assertEquals(ResearchTabState.NO_PRICE, trayStateForRead(200, ListingPageData(title = title, text = text), null).first)
        assertEquals(ResearchTabState.NEEDS_YOU, trayStateForRead(200, ListingPageData(title = title, text = "Log in to Facebook"), null).first)
    }

    @Test
    fun aSearchPagesLinksComeBackOnceEachWithTheirWords() {
        // A store's own search page lists its products as links (Dec 30 plan: store search pages).
        val links =
            JsonArray().apply {
                listOf(
                    "https://www.bestbuy.com/site/apple-airpods-pro-3/6376.p" to "Apple - AirPods Pro 3",
                    "https://www.bestbuy.com/site/apple-airpods-pro-3/6376.p" to "Apple - AirPods Pro 3",
                    "javascript:void(0)" to "Compare",
                    "https://www.bestbuy.com/site/apple-airpods-4/6447.p" to "Apple - AirPods 4",
                ).forEach { (href, text) ->
                    add(
                        JsonObject().apply {
                            addProperty("href", href)
                            addProperty("text", text)
                        },
                    )
                }
            }
        val json = JsonObject().apply { add("links", links) }.toString()

        val data = parseListingPage(json)

        assertEquals(
            listOf(
                PageLink("https://www.bestbuy.com/site/apple-airpods-pro-3/6376.p", "Apple - AirPods Pro 3"),
                PageLink("https://www.bestbuy.com/site/apple-airpods-4/6447.p", "Apple - AirPods 4"),
            ),
            data.links,
        )
        assertTrue(parseListingPage(page()).links.isEmpty())
    }
}
