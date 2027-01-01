package com.shelfsnap.app.util

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PhotoCropTest {
    private val eps = 1e-4f

    @Test
    fun `dragging a corner shrinks the crop but never below the minimum`() {
        val crop = CropRect.FULL.dragged(CropHandle.TOP_LEFT, 0.2f, 0.1f, square = false, aspect = 1.5f)
        assertEquals(CropRect(0.2f, 0.1f, 1f, 1f), crop)
        val squashed = crop.dragged(CropHandle.BOTTOM_RIGHT, -2f, -2f, square = false, aspect = 1.5f)
        assertEquals(CropRect.MIN_SIZE, squashed.width, eps)
        assertEquals(CropRect.MIN_SIZE, squashed.height, eps)
    }

    @Test
    fun `moving keeps the crop inside the photo`() {
        val crop = CropRect(0.2f, 0.2f, 0.6f, 0.6f).dragged(CropHandle.MOVE, 0.9f, -0.9f, square = false, aspect = 1f)
        assertEquals(0.6f, crop.left, eps)
        assertEquals(0f, crop.top, eps)
        assertEquals(1f, crop.right, eps)
        assertEquals(0.4f, crop.bottom, eps)
    }

    @Test
    fun `square crops are square in pixels and keep the far corner`() {
        // A 4000 x 3000 photo: aspect 4/3.
        val aspect = 4f / 3f
        val crop = CropRect.FULL.dragged(CropHandle.TOP_LEFT, 0.1f, 0.05f, square = true, aspect = aspect)
        assertEquals(1f, crop.right, eps)
        assertEquals(1f, crop.bottom, eps)
        val (_, _, w, h) = crop.toPixels(4000, 3000).toList()
        assertTrue("$w x $h", kotlin.math.abs(w - h) <= 2)
    }

    @Test
    fun `centred square fits landscape and portrait photos`() {
        val landscape = centredSquare(2f)
        assertEquals(0.25f, landscape.left, eps)
        assertEquals(0.75f, landscape.right, eps)
        assertEquals(1f, landscape.height, eps)
        val portrait = centredSquare(0.5f)
        assertEquals(0.25f, portrait.top, eps)
        assertEquals(1f, portrait.width, eps)
    }

    @Test
    fun `pixels stay inside the photo`() {
        assertArrayEquals(intArrayOf(0, 0, 4000, 3000), CropRect.FULL.toPixels(4000, 3000))
        assertArrayEquals(intArrayOf(1000, 750, 2000, 1500), CropRect(0.25f, 0.25f, 0.75f, 0.75f).toPixels(4000, 3000))
    }

    @Test
    fun `crop file names lead back to the original`() {
        val original = "/pics/IMG_20261231_101500_123.jpg"
        val crop = croppedPathFor(original, 42L)
        assertEquals("/pics/IMG_20261231_101500_123_crop_42.jpg", crop)
        assertEquals(original, originalPathOf(crop))
        assertEquals(original, originalPathOf(original))
        // A crop of a crop is named after the original, not stacked.
        assertEquals("/pics/IMG_20261231_101500_123_crop_99.jpg", croppedPathFor(crop, 99L))
        assertTrue(isCroppedPath(crop))
        assertFalse(isCroppedPath(original))
        assertTrue(CropRect.FULL.isFull)
    }
}
