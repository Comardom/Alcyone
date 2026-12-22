package com.comardom.alcyone.render

import org.junit.Assert.*
import org.junit.Test

class PlateTest {
    private val cell = Plate(80f, 300f, 100f, 96f, 14f)
    private fun frame(t: Float) = cell.turn(t, 1080f, 2400f).project()

    @Test fun startsAtTouchedCell() {
        assertEquals(Section(30f, 252f, 100f, 96f, 30f, 0f, false), frame(0f))
    }

    @Test fun edgeOnShowsOnlyThickness() {
        val side = frame(.5f)
        assertEquals(0f, side.width, .001f)
        assertEquals(cell.depth, side.wallWidth, .001f)
    }

    @Test fun wallStaysJoinedToVisibleFace() {
        for (i in 0..100) {
            val f = frame(i / 100f)
            if (f.back) assertEquals(f.left + f.width, f.wallLeft, .001f)
            else assertEquals(f.wallLeft + f.wallWidth, f.left, .001f)
        }
    }

    @Test fun endsAtTargetBoundsWithoutMirroring() {
        val end = frame(1f)
        assertTrue(end.back)
        assertEquals(0f, end.left, .001f)
        assertEquals(0f, end.top, .001f)
        assertEquals(1080f, end.width, .001f)
        assertEquals(2400f, end.height, .001f)
    }

    @Test fun dimensionsGrowLinearlyWithTravel() {
        for (step in 0..100) {
            val t = step / 100f
            val pose = cell.turn(t, 500f, 696f)
            assertEquals(100f + step * 4, pose.width, .001f)
            assertEquals(96f + step * 6, pose.height, .001f)
        }
    }

    @Test fun labelFitsBothTallAndWidePanelsWithoutStretching() {
        for ((w, h) in listOf(320f to 900f, 1080f to 390f)) {
            val pose = cell.turn(.35f, w, h)
            val scale = pose.inscribedScale(cell)
            assertTrue(scale > 1f)
            assertTrue(cell.width * scale <= pose.width + .001f)
            assertTrue(cell.height * scale <= pose.height + .001f)
            assertEquals(minOf(pose.width / cell.width, pose.height / cell.height), scale, .001f)
        }
    }

    @Test fun openingAndClosingSpendMostOfTheirTravelInTheMiddle() {
        assertEquals(0f, flipTravel(0f), 0f)
        assertEquals(.5f, flipTravel(.5f), 0f)
        assertEquals(1f, flipTravel(1f), 0f)
        assertEquals(.103515625f, flipTravel(.25f), .00001f)
        assertEquals(.79296875f, flipTravel(.75f) - flipTravel(.25f), .00001f)
        var previous = 0f
        for (i in 0..1000) {
            val time = i / 1000f
            val distance = flipTravel(time)
            assertTrue(distance in previous..1f)
            assertEquals(1f - distance, flipTravel(1f - time), .00001f)
            previous = distance
        }
    }

    @Test fun reverseAndScrubUseTheSamePoseAsForwardPlayback() {
        val direct = cell.turn(flipTravel(.25f), 500f, 696f)
        val reverse = cell.turn(1f - flipTravel(.75f), 500f, 696f)
        assertEquals(direct, reverse)
        assertEquals(80f + 170f * flipTravel(.25f), direct.x, .001f)
        assertEquals(100f + 400f * flipTravel(.25f), direct.width, .001f)
    }

    @Test fun pausedAndReversedSlowMotionOnlyPlaysRemainingDistance() {
        assertEquals(16200, flipDurationMs(false, 20, 0f))
        assertEquals(8100, flipDurationMs(false, 20, .5f))
        assertEquals(2700, flipDurationMs(true, 20, .25f))
        assertEquals(0, flipDurationMs(true, 1, 0f))
        assertEquals(0, flipDurationMs(false, 5, 1f))
    }
}
