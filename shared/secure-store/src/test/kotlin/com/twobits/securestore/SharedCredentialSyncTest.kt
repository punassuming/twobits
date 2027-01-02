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
            SharedCredentialSync.pullMissing(bridge, readSibling = { id ->
                asked += id
                "sibling-$id"
            })
            assertEquals("mine", bridge.keys[SharedCredentialId.OPENAI])
            assertEquals("sibling-SERPER", bridge.keys[SharedCredentialId.SERPER])
            assertEquals(listOf(SharedCredentialId.SERPER), asked)
        }

    @Test
    fun `siblings are asked only for keys this app keeps`() =
        runBlocking {
            val bridge = FakeBridge(keptIds = setOf(SharedCredentialId.GEMINI))
            val asked = mutableListOf<SharedCredentialId>()
            SharedCredentialSync.pullMissing(bridge, readSibling = { id ->
                asked += id
                null
            })
            assertEquals(listOf(SharedCredentialId.GEMINI), asked)
            assertEquals(emptyMap<SharedCredentialId, String>(), bridge.keys)
        }

    @Test
    fun `one key that fails doesn't stop the others`() =
        runBlocking {
            val bridge =
                FakeBridge(keptIds = linkedSetOf(SharedCredentialId.OPENAI, SharedCredentialId.GEMINI))
            val failed = mutableListOf<SharedCredentialId>()
            SharedCredentialSync.pullMissing(
                bridge,
                readSibling = { id ->
                    if (id == SharedCredentialId.OPENAI) throw IllegalStateException("keystore") else "g"
                },
                onError = { id, _ -> failed += id },
            )
            assertEquals(listOf(SharedCredentialId.OPENAI), failed)
            assertEquals("g", bridge.keys[SharedCredentialId.GEMINI])
        }
}
