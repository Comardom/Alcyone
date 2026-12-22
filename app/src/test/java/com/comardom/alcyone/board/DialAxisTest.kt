package com.comardom.alcyone.board

import com.comardom.alcyone.ui.home.editorScale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DialAxisTest {
    @Test fun wheelStopsAtEachLimitAndReversesImmediately() {
        fun checkStop(axis: DialAxis, start: Double, limit: Double, zoom: (Double, Double) -> Double) {
            val drag = if (start < limit) 3.0 else -3.0
            val atLimit = zoom(start, drag)
            assertEquals(limit, atLimit, 0.0)
            val used = axis.travel(start, atLimit)
            assertTrue(used / drag in 0.001..0.999)
            assertEquals(atLimit, axis.scale(start, used), 1e-9)
            assertEquals(0.0, axis.travel(atLimit, zoom(atLimit, drag)), 0.0)
            val reverse = -drag * .001
            assertEquals(reverse, axis.travel(atLimit, zoom(atLimit, reverse)), 1e-9)
        }

        for ((start, limit) in listOf(.6 to .4, .4 to .05, .4 to 1.0, 1.0 to 20.0)) {
            val dial = DialZoom(start, null)
            checkStop(DialAxis.Free, start, limit) { s, d -> dial.apply(Viewport(scale = s), d).scale }
        }
        for (limit in listOf(.4, 1.0)) {
            checkStop(DialAxis.Panorama, .8, limit) { s, d -> PanoramaSnapshot(scale = s).zoom(d).scale }
        }
        for (limit in listOf(.6, 1.0)) {
            checkStop(DialAxis.Editor, .8, limit) { s, d -> editorScale(s, d) }
        }
    }
}
