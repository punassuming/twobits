package com.twobits.securestore

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class SharedCredentialSyncTest {
    private class FakeBridge(
        override val keptIds: Set<SharedCredentialId>,
        val keys: MutableMap<SharedCredentialId, String> = mutableMapOf(),
    ) : CredentialBridge {
        override suspend fun get(id: SharedCredentialId) = keys[id]

        override suspend fun set(
            id: SharedCredentialId,
            value: String,
        ) {
            keys[id] = value
        }

        override suspend fun clear(id: SharedCredentialId) {
            keys.remove(id)
        }
    }

    @Test
    fun `missing kept keys are copied, present ones are left alone`() =
        runBlocking {
            val bridge =
                FakeBridge(
                    keptIds = setOf(SharedCredentialId.OPENAI, SharedCredentialId.SERPER),
                    keys = mutableMapOf(SharedCredentialId.OPENAI to "mine"),
                )
            val asked = mutableListOf<SharedCredentialId>()
            SharedCredentialSync.pullMissing(bridge) { id ->
                asked += id
                "sibling-$id"
            }
            assertEquals("mine", bridge.keys[SharedCredentialId.OPENAI])
            assertEquals("sibling-SERPER", bridge.keys[SharedCredentialId.SERPER])
            assertEquals(listOf(SharedCredentialId.SERPER), asked)
        }

    @Test
    fun `siblings are asked only for keys this app keeps`() =
        runBlocking {
            val bridge = FakeBridge(keptIds = setOf(SharedCredentialId.GEMINI))
            val asked = mutableListOf<SharedCredentialId>()
            SharedCredentialSync.pullMissing(bridge) { id ->
                asked += id
                null
            }
            assertEquals(listOf(SharedCredentialId.GEMINI), asked)
            assertEquals(emptyMap<SharedCredentialId, String>(), bridge.keys)
        }
}
