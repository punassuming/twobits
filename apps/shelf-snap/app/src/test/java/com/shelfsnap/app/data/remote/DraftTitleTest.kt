package com.shelfsnap.app.data.remote

import org.junit.Assert.assertEquals
import org.junit.Test

class DraftTitleTest {
    private fun parse(json: String) = parseDraftItemJson(json)

    @Test
    fun aTitleThatOnlyRestatesTheCategoryIsBuiltFromWhatTheItemIs() {
        // Dec 25: a Sony voice remote was saved as just "Electronics", so every search was generic.
        val draft = parse("""{"category":"Electronics","brand":"Sony","model":"RMF-TX520U","itemType":"voice TV remote","title":"Electronics"}""")
        assertEquals("Sony voice TV remote RMF-TX520U", draft.title)
    }

    @Test
    fun anEmptyTitleGetsTheItemTypeEvenWithoutAModel() {
        val draft = parse("""{"category":"Electronics","brand":"Sony","model":"","itemType":"voice TV remote","title":""}""")
        assertEquals("Sony voice TV remote", draft.title)
        assertEquals("Sony remote", parse("""{"category":"Electronics","brand":"Sony","itemType":"remote","title":"Sony"}""").title)
    }

    @Test
    fun aRealTitleIsKept() {
        val draft = parse("""{"category":"Electronics","brand":"Sony","model":"RMF-TX520U","itemType":"voice TV remote","title":"Sony Voice TV Remote RMF-TX520U Black"}""")
        assertEquals("Sony Voice TV Remote RMF-TX520U Black", draft.title)
        // An older reply with no item type keeps what it had.
        assertEquals("", parse("""{"category":"Electronics","brand":"Sony","title":""}""").title)
    }
}
