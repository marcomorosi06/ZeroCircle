package com.cuscus.zerocircle.assist

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CropBoxTest {
    private val bounds = Box(0f, 0f, 1000f, 2000f)
    private val crop = Box(200f, 300f, 600f, 900f)

    private fun drag(handle: CropHandle, dx: Float, dy: Float) =
        dragCrop(crop, handle, dx, dy, bounds, 100f)

    @Test
    fun findsCornersSidesAndInside() {
        assertEquals(CropHandle.TOP_LEFT, cropHandleAt(crop, 190f, 290f, 50f))
        assertEquals(CropHandle.BOTTOM_RIGHT, cropHandleAt(crop, 620f, 910f, 50f))
        assertEquals(CropHandle.LEFT, cropHandleAt(crop, 180f, 600f, 50f))
        assertEquals(CropHandle.TOP, cropHandleAt(crop, 400f, 320f, 50f))
        assertEquals(CropHandle.MOVE, cropHandleAt(crop, 400f, 600f, 50f))
        assertNull(cropHandleAt(crop, 800f, 1500f, 50f))
    }

    @Test
    fun smallCropCanStillBeMoved() {
        assertEquals(CropHandle.MOVE, cropHandleAt(Box(0f, 0f, 60f, 60f), 30f, 30f, 50f))
    }

    @Test
    fun cornerResizesTwoSides() {
        assertEquals(Box(150f, 320f, 600f, 900f), drag(CropHandle.TOP_LEFT, -50f, 20f))
    }

    @Test
    fun sideIgnoresTheOtherDirection() {
        assertEquals(Box(200f, 300f, 700f, 900f), drag(CropHandle.RIGHT, 100f, 500f))
    }

    @Test
    fun sidesNeverCross() {
        assertEquals(Box(500f, 300f, 600f, 900f), drag(CropHandle.LEFT, 5000f, 0f))
        assertEquals(Box(200f, 300f, 600f, 400f), drag(CropHandle.BOTTOM, 0f, -5000f))
    }

    @Test
    fun movingStopsAtTheScreenWithoutResizing() {
        assertEquals(Box(600f, 1400f, 1000f, 2000f), drag(CropHandle.MOVE, 9000f, 9000f))
        assertEquals(Box(0f, 0f, 400f, 600f), drag(CropHandle.MOVE, -9000f, -9000f))
    }

    @Test
    fun tinyCropGrowsInsideTheScreen() {
        assertEquals(Box(0f, 0f, 100f, 100f), fitCrop(Box(-20f, 0f, 0f, 10f), bounds, 100f))
    }

    @Test
    fun convertsToImagePixels() {
        assertEquals(PixelArea(100, 150, 200, 300), toPixelArea(crop, 0.5f, 500, 1000))
        assertEquals(PixelArea(0, 0, 500, 1000), toPixelArea(Box(-9f, -9f, 9999f, 9999f), 0.5f, 500, 1000))
        assertNull(toPixelArea(Box(-50f, 0f, -10f, 50f), 1f, 500, 1000))
    }

    @Test
    fun blockedOnlyAtTheLimits() {
        for (handle in CropHandle.entries) {
            assertFalse(isCropBlocked(crop, handle, 10f, 10f, drag(handle, 10f, 10f)))
            assertTrue(isCropBlocked(crop, handle, -9000f, -9000f, drag(handle, -9000f, -9000f)))
        }
    }
}
