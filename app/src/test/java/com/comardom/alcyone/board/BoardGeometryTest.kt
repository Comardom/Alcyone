package com.comardom.alcyone.board

import org.junit.Assert.assertEquals
import org.junit.Test

class BoardGeometryTest {
    @Test
    fun worldAndScreenCoordinatesRoundTripAcrossOrigin() {
        val viewport = Viewport(WorldPoint(-20.25, 14.5))
        val point = WorldPoint(31.5, -100.25)
        val screen = viewport.worldToScreen(point, cellSize = 11.0)

        assertEquals(point, viewport.screenToWorld(screen.x, screen.y, cellSize = 11.0))
    }

    @Test
    fun draggingMovesContentInFingerDirectionAndKeepsFractionalCells() {
        val point = WorldPoint(-10.0, 4.0)
        val start = Viewport()
        val moved = start.panBy(3.0, -7.0, cellSize = 8.0)
        val before = start.worldToScreen(point, cellSize = 8.0)
        val after = moved.worldToScreen(point, cellSize = 8.0)

        assertEquals(WorldPoint(-0.375, 0.875), moved.center)
        assertEquals(3.0, after.x - before.x, 0.0001)
        assertEquals(-7.0, after.y - before.y, 0.0001)
    }
}
