package com.comardom.alcyone.ui

import androidx.compose.ui.unit.Density
import org.junit.Assert.*
import org.junit.Test

class DialGlassTest {
    @Test fun ringStaysCentredInsideBar() {
        for (d in listOf(1f, 2.625f, 3.5f)) {
            with(Density(d)) {
                for (width in listOf(1080f, 1440f)) {
                    val disk = dialCircle(width)
                    assertEquals(width / 2, disk.center.x, .001f)
                    assertEquals(4f * d, disk.top - DialProtrusion.toPx(), .001f)
                    assertEquals(56f * d, disk.width, .001f)
                    assertTrue(disk.bottom < (DialStripHeight + DialProtrusion).toPx())
                }
            }
        }
    }
}
