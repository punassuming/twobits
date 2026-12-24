package com.twobits.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EvidenceStoreTest {
    @Test
    fun relinkKeepsIdAndVerdictAndFreesTheOldAddress() {
        val store = EvidenceStore()
        store.add(NewEvidence("seed", "Remote", "https://www.google.com/goto?url=CAES1"))
        store.setVerdict("e1", Verdict.MATCH, "same")

        assertTrue(store.relink("e1", "https://www.craigslist.org/view/d/remote/1", "craigslist"))

        val record = store.get("e1")!!
        assertEquals("https://www.craigslist.org/view/d/remote/1", record.url)
        assertEquals("craigslist", record.platform)
        assertEquals(Verdict.MATCH, store.verdict("e1")?.verdict)
        // The new address is taken; the old one is free again.
        assertEquals("e1", store.add(NewEvidence("x", "Remote", "https://www.craigslist.org/view/d/remote/1")).id)
        assertEquals("e2", store.add(NewEvidence("x", "Other", "https://www.google.com/goto?url=CAES1")).id)
    }

    @Test
    fun relinkRefusesAnAddressAnotherRecordHas() {
        val store = EvidenceStore()
        store.add(NewEvidence("seed", "A", "https://a.example/1"))
        store.add(NewEvidence("seed", "B", "https://www.google.com/goto?url=CAES2"))
        assertFalse(store.relink("e2", "https://a.example/1", null))
        assertFalse(store.relink("e9", "https://b.example/1", null))
    }
}
