package com.comardom.alcyone.ui.home

import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BoardFanTest {
    @Test fun sevenActionsHaveDisjointTargetsAboveTheBar() {
        for (width in listOf(316f, 320f, 360f, 412f, 800f)) {
            for (height in listOf(196f, 220f, 640f)) {
                val centres = (0..6).map { fanCentre(it, width, height) }
                for ((i, centre) in centres.withIndex()) {
                    assertTrue(abs(centre.x) + 31 <= width / 2)
                    assertTrue(centre.y - 34 >= -height)
                    assertTrue(centre.y + 34 <= -8)
                    for (other in centres.take(i)) {
                        val delta = centre - other
                        assertTrue("overlap at ${width}x$height: $centre $other",
                            abs(delta.x) >= 62f || abs(delta.y) >= 68f)
                    }
                }
            }
        }
    }

    @Test fun primaryArcIsSymmetricAboutTheMiddleButton() {
        val arc = (0..4).map { fanCentre(it, 384f, 704f) }
        for (i in 0..2) {
            assertEquals(-arc[i].x, arc[4 - i].x, .001f)
            assertEquals(arc[i].y, arc[4 - i].y, .001f)
        }
        assertTrue(arc[2].y < arc[1].y && arc[1].y < arc[0].y)
    }
}
