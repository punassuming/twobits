package com.shelfsnap.app.data.remote.search

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RedirectResolverTest {
    private val goto = "https://www.google.com/goto?url=CAESVQHrOzAV"

    @Test
    fun serperReplyInOrderGivesAddresses() {
        val reply =
            parseSerperResolveReply(
                """{"organic":[{"link":"$goto","resolved":"https://www.mercari.com/us/item/m1/"},{"link":"$goto"}],"credits":0}""",
                listOf(3, 7),
            )
        assertEquals(mapOf(3 to "https://www.mercari.com/us/item/m1/"), reply.addresses)
        assertNull(reply.retryAfterSeconds)
    }

    @Test
    fun serperReplyAcceptsOtherShapesAndRetryAfter() {
        val bare = parseSerperResolveReply("""["https://offerup.com/item/detail/1", "$goto"]""", listOf(0, 1))
        assertEquals(mapOf(0 to "https://offerup.com/item/detail/1"), bare.addresses)
        val pending = parseSerperResolveReply("""{"links":[{"url":"$goto"}],"retryAfter":25}""", listOf(4))
        assertTrue(pending.addresses.isEmpty())
        assertEquals(25, pending.retryAfterSeconds)
    }

    @Test
    fun serperReplyOfTheWrongLengthIsIgnored() {
        val reply = parseSerperResolveReply("""{"organic":[{"resolved":"https://www.ebay.com/itm/1"}]}""", listOf(0, 1))
        assertTrue(reply.addresses.isEmpty())
    }

    @Test
    fun searchApiReplyKeepsOnlyResolvedRows() {
        val reply =
            parseSearchApiResolveReply(
                """{"results":[{"id":"2","link":"https://www.mercari.com/us/item/m2/"},""" +
                    """{"id":"5","link_token":"T5"},{"id":"6","link_token":"T6","error":"gone"}],"retry_after":7}""",
            )
        assertEquals(mapOf(2 to "https://www.mercari.com/us/item/m2/"), reply.addresses)
        assertEquals(7, reply.retryAfterSeconds)
    }

    @Test
    fun searchApiTokensAreMatchedByLink() {
        val json =
            """{"organic_results":[{"title":"A","link":"https://www.mercari.com/us/item/m1/"},""" +
                """{"title":"B","link":"$goto","link_token":"TOK"}]}"""
        val results = parseSearchApiResponse(json, 10, soldIntent = false)
        assertEquals(mapOf(1 to "TOK"), searchApiLinkTokens(json, results))
    }

    @Test
    fun aShortRetryAfterGetsOneMoreTry() =
        runTest {
            var calls = 0
            val found =
                resolveRedirectLinks(mapOf(0 to goto, 1 to goto)) { links ->
                    calls++
                    if (calls == 1) {
                        ResolveReply(mapOf(0 to "https://a.example/1"), retryAfterSeconds = 1)
                    } else {
                        ResolveReply(links.associate { it.first to "https://a.example/${it.first}" })
                    }
                }
            assertEquals(2, calls)
            assertEquals(mapOf(0 to "https://a.example/1", 1 to "https://a.example/1"), found)
        }

    @Test
    fun aLongRetryAfterIsNotWaitedOn() =
        runTest {
            var calls = 0
            val found =
                resolveRedirectLinks(mapOf(0 to goto)) {
                    calls++
                    ResolveReply(emptyMap(), retryAfterSeconds = 30)
                }
            assertEquals(1, calls)
            assertTrue(found.isEmpty())
        }

    @Test
    fun aFailingResolverLeavesLinksAsTheyWere() =
        runTest {
            val found = resolveRedirectLinks(mapOf(0 to goto)) { throw java.io.IOException("down") }
            assertTrue(found.isEmpty())
        }
}
