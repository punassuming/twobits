package com.twobits.appkit

import com.twobits.appkit.ai.AiAvailability
import com.twobits.appkit.ai.AiRouter
import com.twobits.appkit.ai.AiSource
import com.twobits.appkit.ai.NoAiSourceException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class AiRouterTest {
    private val read = AiJob("item-read", "Read photos", "", usesImages = true)
    private val draft = AiJob("type-agent", "Draft item types", "")
    private val transcribe = AiJob("transcribe", "Transcribe", "", onDevice = false)
    private val none = AiAvailability(hasPro = false, hasOwnKey = false, onDeviceReady = false, onDeviceReadsPhotos = false)

    @Test
    fun `automatic takes Pro, then the person's key, then the phone`() {
        assertEquals(AiSource.PRO, AiRouter.resolve(read, AiSource.AUTO, none.copy(hasPro = true, hasOwnKey = true)))
        assertEquals(AiSource.OWN_KEY, AiRouter.resolve(read, AiSource.AUTO, none.copy(hasOwnKey = true, onDeviceReadsPhotos = true)))
        assertEquals(AiSource.ON_DEVICE, AiRouter.resolve(read, AiSource.AUTO, none.copy(onDeviceReady = true, onDeviceReadsPhotos = true)))
    }

    @Test
    fun `a photo job needs a model that reads photos, and a job the phone can't do never goes there`() {
        assertThrows(NoAiSourceException::class.java) { AiRouter.resolve(read, AiSource.AUTO, none.copy(onDeviceReady = true)) }
        assertEquals(AiSource.ON_DEVICE, AiRouter.resolve(draft, AiSource.AUTO, none.copy(onDeviceReady = true)))
        assertThrows(NoAiSourceException::class.java) { AiRouter.resolve(transcribe, AiSource.AUTO, none.copy(onDeviceReady = true)) }
    }

    @Test
    fun `a picked source is used as picked, or fails saying why`() {
        assertEquals(AiSource.OWN_KEY, AiRouter.resolve(draft, AiSource.OWN_KEY, none.copy(hasPro = true, hasOwnKey = true)))
        val error = assertThrows(IllegalStateException::class.java) { AiRouter.resolve(draft, AiSource.PRO, none.copy(hasOwnKey = true)) }
        assertEquals("Draft item types is set to Pro, and Pro isn't active.", error.message)
    }
}
