package com.comardom.alcyone.board

import org.junit.Assert.assertEquals
import org.junit.Test

class DialBoundsTest {
    private val calendar = GridRect(0, 0, 70, 60)
    private val agenda = GridRect(0, 60, 70, 20)
    private val link = mapOf("agenda" to "calendar")
    private fun positions(lower: GridRect) = mapOf("calendar" to calendar, "agenda" to lower)

    @Test fun bothCardsAndSeamFocusOnThePair() {
        val bounds = dialBounds(positions(agenda), link)
        for (y in listOf(20.0, 60.0, 70.0)) {
            val view = Viewport(WorldPoint(35.0, y), 0.5)
            val target = focusAt(view, bounds, true, unitDp = 4.0)
            assertEquals(WorldPoint(35.0, 40.0), DialZoom(0.5, target).apply(view, 1.0).center)
        }
    }

    @Test fun independentWhenUnlinkedOrMoved() {
        assertEquals(2, dialBounds(positions(agenda), emptyMap()).size)
        assertEquals(2, dialBounds(positions(agenda.copy(y = 61)), link).size)
        assertEquals(2, dialBounds(positions(agenda.copy(x = 1)), link).size)
    }
}
