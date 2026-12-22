package com.comardom.alcyone.board

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BoardPlacementTest {
    private val moving = GridRect(-14, 0, 6, 6)
    private val neighbor = GridRect(0, 0, 8, 8)

    @Test
    fun attractionUsesVisibleDistanceAndClampsThreshold() {
        val expected = WorldPoint(-6.0, 0.0)
        for ((scale, inside, outside) in listOf(
            Triple(0.1, -15.9, -16.1),
            Triple(0.5, -8.9, -9.1),
            Triple(2.0, -7.49, -7.51),
        )) {
            assertEquals(expected, placeCard(moving, WorldPoint(inside, 0.0), listOf(neighbor), scale, unitDp = 4.0).position)
            assertEquals(WorldPoint(outside, 0.0), placeCard(moving, WorldPoint(outside, 0.0), listOf(neighbor), scale, unitDp = 4.0).position)
        }
    }

    @Test
    fun overlappingDropIsRejectedAndTouchingIsAllowed() {
        assertFalse(placeCard(moving, WorldPoint(0.0, 0.0), listOf(neighbor), 1.0, unitDp = 4.0).canDrop)
        assertFalse(moving.copy(x = -6).overlaps(neighbor))
        assertTrue(placeCard(moving, WorldPoint(-6.0, 0.0), listOf(neighbor), 1.0, unitDp = 4.0).canDrop)
    }

    @Test
    fun closestSnapIsIgnoredIfItWouldCoverAnotherCard() {
        val blocker = GridRect(-5, 4, 5, 4)
        val result = placeCard(moving, WorldPoint(-6.2, 2.0), listOf(neighbor, blocker), 1.0, unitDp = 4.0)
        assertFalse(result.canDrop)
    }

    @Test
    fun viewportSnapsOnlyNearIntersectingCards() {
        val viewport = Viewport()
        val nearLeft = GridRect(-48, 0, 8, 8)
        val offScreen = nearLeft.copy(y = 150)
        val snap = snapViewport(viewport, listOf(nearLeft), 400.0, 800.0, unitDp = 4.0)
        assertEquals(WorldPoint(2.0, 0.0), snap.viewport.center)
        assertEquals(listOf(ViewportEdge.Left), snap.edges)
        assertEquals(8.0, snap.nearestDistanceDp)
        assertEquals(ViewportSnap(snap.viewport, listOf(ViewportEdge.Left), 0.0), snapViewport(snap.viewport, listOf(nearLeft), 400.0, 800.0, unitDp = 4.0))
        assertEquals(ViewportSnap(viewport, emptyList(), 232.0), snapViewport(viewport, listOf(offScreen), 400.0, 800.0, unitDp = 4.0))
        assertEquals(ViewportSnap(viewport, emptyList(), null), snapViewport(viewport, emptyList(), 400.0, 800.0, unitDp = 4.0))
        assertEquals(ViewportSnap(viewport, emptyList(), 16.0), snapViewport(viewport, listOf(nearLeft.copy(x = -46)), 400.0, 800.0, unitDp = 4.0))
    }

    @Test
    fun lowerSnapEdgeIsTouchBarTopWithoutShiftingScreenOrigin() {
        val viewport = Viewport()
        val nearBar = GridRect(-5, 60, 10, 20)
        val result = snapViewport(viewport, listOf(nearBar), 400.0, 800.0, bottomInsetDp = 88.0, unitDp = 4.0)
        assertEquals(listOf(ViewportEdge.Bottom), result.edges)
        assertEquals(WorldPoint(0.0, 2.0), result.viewport.center)
        assertEquals(312.0, result.viewport.worldToScreen(WorldPoint(0.0, 80.0), 4.0).y, 0.0)
        assertEquals(8.0, result.nearestDistanceDp)
    }

    @Test
    fun physicalBottomAndHiddenSideEdgesDoNotSnap() {
        val viewport = Viewport()
        val atPhysicalBottom = GridRect(-48, 85, 10, 14)
        val result = snapViewport(viewport, listOf(atPhysicalBottom), 400.0, 800.0, bottomInsetDp = 88.0, unitDp = 4.0)
        assertTrue(result.edges.isEmpty())
        assertEquals(viewport, result.viewport)
    }

    @Test
    fun bottomEdgeUsesActualBarHeightAtDifferentZooms() {
        val card = GridRect(-5, 20, 10, 20)
        val viewport = Viewport(scale = 2.0)
        val result = snapViewport(viewport, listOf(card), 400.0, 800.0, bottomInsetDp = 88.0, unitDp = 4.0)
        assertEquals(listOf(ViewportEdge.Bottom), result.edges)
        assertEquals(312.0, result.viewport.worldToScreen(WorldPoint(0.0, 40.0), 4.0).y, 0.0)
        val tallerBar = snapViewport(viewport, listOf(card), 400.0, 800.0, bottomInsetDp = 112.0, unitDp = 4.0)
        assertTrue(tallerBar.edges.isEmpty())
    }

    @Test
    fun verticallySeparatedCardsAlignTheirLeftEdges() {
        val target = GridRect(10, 0, 10, 8)
        val result = placeCard(moving, WorldPoint(10.7, 24.0), listOf(target), 1.0, unitDp = 4.0)
        assertEquals(WorldPoint(10.0, 24.0), result.position)
        assertTrue(result.guides.any { it.vertical && it.coordinate == 10.0 })
    }

    @Test
    fun horizontallySeparatedCardsAlignTheirTopEdges() {
        val target = GridRect(0, 10, 8, 8)
        val result = placeCard(moving, WorldPoint(26.0, 10.2), listOf(target), 1.0, unitDp = 4.0)
        assertEquals(WorldPoint(26.0, 10.0), result.position)
        assertTrue(result.guides.any { !it.vertical && it.coordinate == 10.0 })
    }

    @Test
    fun edgeContactAndPerpendicularAlignmentCanHappenTogether() {
        val target = GridRect(0, 0, 8, 8)
        val result = placeCard(moving, WorldPoint(-6.7, 0.6), listOf(target), 1.0, unitDp = 4.0)
        assertEquals(WorldPoint(-6.0, 1.0), result.position)
        assertTrue(result.guides.any { !it.vertical && it.coordinate == 4.0 })
        assertTrue(result.canDrop)
    }
}
