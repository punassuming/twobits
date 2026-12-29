package com.shelfsnap.app.data.remote

import com.shelfsnap.app.data.remote.search.SearchProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SearchOutageMessageTest {
    @Test
    fun everySearchTimingOutNamesTheServiceAndWhatToDo() {
        val attempts = List(12) { SearchProvider.SERPER to "timeout" }

        assertEquals(
            "Serper.dev didn't answer all 12 searches in time (each waits 20 s). " +
                "No other search service is on. Try again, or turn on another one in Settings → Services.",
            searchOutageMessage(attempts),
        )
    }

    @Test
    fun refusedSearchesGiveTheReason() {
        val attempts = listOf(SearchProvider.SEARCHAPI to "SearchAPI.io search failed: HTTP 401", SearchProvider.JINA to "timeout")

        assertEquals(
            "SearchAPI.io and Jina AI Search turned down all 2 searches (SearchAPI.io search failed: HTTP 401). " +
                "Try again, or check these services in Settings → Services.",
            searchOutageMessage(attempts),
        )
    }

    @Test
    fun anyAnsweredSearchIsNotAnOutage() {
        assertNull(searchOutageMessage(listOf(SearchProvider.SERPER to "timeout", SearchProvider.SERPER to null)))
        assertNull(searchOutageMessage(emptyList()))
    }
}
