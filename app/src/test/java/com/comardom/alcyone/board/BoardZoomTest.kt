package com.comardom.alcyone.board

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BoardZoomTest {
    @Test
    fun fixtureCardsLeaveSpaceAroundCalendar() {
        for (columns in listOf(7, 85, 98, 103)) {
            val calendar = GridRect(-columns / 2L, -49, columns, 98)
            val left = testCardBounds(calendar, 1)
            val below = testCardBounds(calendar, 0)
            assertEquals(calendar.x - 1, left.x + left.width)
            assertEquals(calendar.y + calendar.height + 1, below.y)
            val cards = listOf(calendar) + (0..4).map { testCardBounds(calendar, it) }
            cards.forEachIndexed { index, card ->
                assertEquals(calendar.width, card.width)
                assertEquals(calendar.height, card.height)
                assertTrue(cards.drop(index + 1).none(card::overlaps))
            }
        }
    }

    @Test
    fun shrinkingAndGrowingStopAtDifferentBoundaries() {
        val far = Viewport(scale = 20.0)
        val atTileBoundary = DialZoom(far.scale, null).apply(far, -3.0)
        assertEquals(0.4, atTileBoundary.scale, 0.0)
        val tiny = DialZoom(atTileBoundary.scale, null).apply(atTileBoundary, -3.0)
        assertEquals(0.05, tiny.scale, 0.0)
        val atNormal = DialZoom(tiny.scale, null).apply(tiny, 3.0)
        assertEquals(1.0, atNormal.scale, 0.0)
        assertEquals(20.0, DialZoom(atNormal.scale, null).apply(atNormal, 3.0).scale, 0.0)
        assertTrue(DialZoom(far.scale, null).apply(atTileBoundary, 0.02).scale > 0.4)
    }

    @Test
    fun focusingAtNormalScaleDoesNotChangeAnchorWhenShrinking() {
        val target = GridRect(-3, -2, 8, 6)
        val start = Viewport(scale = 0.5)
        val normal = DialZoom(start.scale, target).apply(start, 1.0)
        assertEquals(target.center, normal.center)
        val anchor = Viewport(WorldPoint(2.25, 4.5), 2.0)
        assertEquals(anchor.center, DialZoom(anchor.scale, target).apply(anchor, -1.0).center)
    }

    @Test
    fun sharedEdgeUsesCenterDistanceThenDialDirection() {
        val left = GridRect(-10, -5, 10, 10)
        val right = GridRect(0, -5, 10, 10)
        assertEquals(right, focusAt(Viewport(), listOf(left, right), towardRight = true, unitDp = 4.0))
        assertEquals(left, focusAt(Viewport(), listOf(left, right), towardRight = false, unitDp = 4.0))
    }

    @Test
    fun pinchKeepsPointUnderMovingFingerCentroid() {
        val before = Viewport(WorldPoint(-30.5, 12.0), 1.0)
        val previous = WorldPoint(80.0, -40.0)
        val current = WorldPoint(95.0, -30.0)
        val anchor = before.screenToWorld(previous.x, previous.y, 4.0)
        val after = pinchViewport(before, before.scale, previous, current, 2.0, 4.0)
        assertEquals(2.0, after.scale, 0.0)
        assertEquals(anchor, after.screenToWorld(current.x, current.y, 4.0))
    }

    @Test
    fun pinchSharesSegmentBoundariesAndReversesWithoutExtraTravel() {
        val anchor = WorldPoint.Origin
        val start = Viewport(scale = 1.0)
        val stopped = pinchViewport(start, start.scale, anchor, anchor, 0.1, 4.0)
        assertEquals(0.4, stopped.scale, 0.0)
        val reverse = pinchViewport(stopped, start.scale, anchor, anchor, 1.5, 4.0)
        assertEquals(0.6, reverse.scale, 0.0001)
        val tile = pinchViewport(stopped, stopped.scale, anchor, anchor, 0.1, 4.0)
        assertEquals(0.05, tile.scale, 0.0)
        val normal = pinchViewport(tile, tile.scale, anchor, anchor, 40.0, 4.0)
        assertEquals(1.0, normal.scale, 0.0)
        val over = pinchViewport(normal, normal.scale, anchor, anchor, 2.0, 4.0)
        assertEquals(2.0, over.scale, 0.0)
    }

    @Test
    fun secondFingerCanPanWithoutMovingHeldPointOnScreen() {
        val before = Viewport(WorldPoint(0.0, 0.0), 0.5)
        val card = GridRect(-20, -10, 40, 20)
        val touchScreen = WorldPoint(-15.0, 6.0)
        val grab = before.screenToWorld(touchScreen.x, touchScreen.y, 4.0)
        val after = before.panBy(80.0, -35.0, 4.0)
        val touchWorld = after.screenToWorld(touchScreen.x, touchScreen.y, 4.0)
        val newTopLeft = heldCardPosition(card, grab, touchWorld)
        val oldScreen = before.worldToScreen(WorldPoint(card.x.toDouble(), card.y.toDouble()), 4.0)
        assertEquals(oldScreen, after.worldToScreen(newTopLeft, 4.0))
        assertEquals(0.5, after.scale, 0.0)
        assertEquals(80.0, after.worldToScreen(WorldPoint.Origin, 4.0).x, 0.0)
    }
}
