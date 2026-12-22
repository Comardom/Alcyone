package com.comardom.alcyone.board

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class VerticalLayoutTest {
    @Test
    fun fractionalResizeConsumesGapsAndReversesWithoutKeepingPreviewContacts() {
        val cards = mapOf(
            "A" to GridRect(0, 0, 8, 5),
            "B" to GridRect(0, 5, 8, 4),
            "C" to GridRect(0, 11, 8, 5),
        )
        fun preview(delta: Double) = resizeOffsets(cards, mapOf("A" to delta))
        assertEquals(0.25, preview(0.25).getValue("B"), 0.0)
        assertEquals(0.0, preview(2.0).getValue("C"), 0.0)
        assertEquals(0.5, preview(2.5).getValue("C"), 0.0)
        assertEquals(0.0, preview(1.5).getValue("C"), 0.0)
        assertEquals(-0.75, preview(-0.75).getValue("B"), 0.0)
        assertEquals(0.0, preview(-0.75).getValue("C"), 0.0)
        assertEquals(mapOf("A" to 0.0, "B" to 0.0, "C" to 0.0), preview(0.0))
        assertEquals(11L, cards.getValue("C").y)
    }

    @Test
    fun shrinkingPreviewStopsAtTheOtherColumnAndMatchesCommittedLayout() {
        val cards = mapOf(
            "A" to GridRect(0, 0, 6, 8), "D" to GridRect(6, 0, 6, 6),
            "B" to GridRect(0, 8, 12, 4), "C" to GridRect(0, 12, 12, 4),
        )
        val halfway = resizeOffsets(cards, mapOf("A" to -1.5))
        assertEquals(-1.5, halfway.getValue("C"), 0.0)
        val end = resizeOffsets(cards, mapOf("A" to -3.0))
        assertEquals(-2.0, end.getValue("C"), 0.0)
        val saved = restoreLayout(cards + ("A" to cards.getValue("A").copy(height = 5)), cards)
        for ((id, rect) in cards) {
            assertEquals(saved.getValue(id).y.toDouble(), rect.y + end.getValue(id), 0.0)
        }
    }

    @Test
    fun consumedGapStaysClosedAfterShrinking() {
        val cards = mapOf("A" to GridRect(0, 0, 8, 5), "B" to GridRect(0, 5, 8, 4), "C" to GridRect(0, 11, 8, 5))
        val expanded = resizeCard(cards, "A", 9)
        assertEquals(9L, expanded.getValue("B").y)
        assertEquals(13L, expanded.getValue("C").y)
        val shrunk = resizeCard(expanded, "A", 5)
        assertEquals(5L, shrunk.getValue("B").y)
        assertEquals(9L, shrunk.getValue("C").y)
    }

    @Test
    fun lowerCardStopsAtOtherUpperNeighbor() {
        val cards = mapOf(
            "A" to GridRect(0, 0, 6, 8), "D" to GridRect(6, 0, 6, 8),
            "B" to GridRect(0, 8, 4, 4), "C" to GridRect(4, 8, 8, 4),
        )
        val grown = resizeCard(cards, "D", 13)
        assertEquals(8L, grown.getValue("B").y)
        assertEquals(13L, grown.getValue("C").y)
        val shrunk = resizeCard(grown, "D", 5)
        assertEquals(8L, shrunk.getValue("C").y)
    }

    @Test
    fun insertionUsesOneCellAboveThenFiveBelow() {
        val cards = mapOf(
            "farUpper" to GridRect(0, -23, 8, 20),
            "upper" to GridRect(0, -2, 8, 2), "lower" to GridRect(0, 0, 8, 5),
            "farLower" to GridRect(0, 11, 8, 5), "moving" to GridRect(12, 0, 8, 6),
        )
        val seam = requireNotNull(seamAt(cards - "moving", WorldPoint(4.0, 0.0), 1.0, unitDp = 4.0))
        val result = requireNotNull(insertAtSeam(cards, "moving", seam, 0.0))
        assertEquals(-3L, result.getValue("upper").y)
        assertEquals(-1L, result.getValue("moving").y)
        assertEquals(5L, result.getValue("lower").y)
        assertEquals(cards.getValue("farUpper"), result.getValue("farUpper"))
        assertEquals(cards.getValue("farLower"), result.getValue("farLower"))
    }

    @Test
    fun equalGapsFavorDownAndWideCardMovesNeighboringColumn() {
        val cards = mapOf(
            "upper" to GridRect(0, -4, 6, 4), "lower" to GridRect(0, 0, 6, 4),
            "sideUpper" to GridRect(6, -4, 5, 4), "sideLower" to GridRect(6, 0, 5, 4),
            "moving" to GridRect(14, 0, 10, 5),
        )
        val seam = requireNotNull(seamAt(cards - "moving", WorldPoint(3.0, 0.0), 1.0, unitDp = 4.0))
        val result = requireNotNull(insertAtSeam(cards, "moving", seam, 0.0))
        assertEquals(0L, result.getValue("moving").y)
        assertEquals(5L, result.getValue("lower").y)
        assertEquals(5L, result.getValue("sideLower").y)
        assertFalse(result.getValue("moving").overlaps(result.getValue("sideLower")))
    }

    @Test
    fun hitTestsTheFiniteSeamAndScale() {
        val cards = mapOf("upper" to GridRect(0, -6, 8, 6), "lower" to GridRect(0, 0, 8, 6))
        assertNotNull(seamAt(cards, WorldPoint(9.0, 1.0), 1.0, unitDp = 4.0))
        assertNull(seamAt(cards, WorldPoint(12.0, 0.0), 1.0, unitDp = 4.0))
        assertNull(seamAt(cards, WorldPoint(4.0, 2.5), 2.0, unitDp = 4.0))
    }

    @Test
    fun insertionFitsExistingGapWithoutMovingNeighbors() {
        val cards = mapOf(
            "upper" to GridRect(0, 0, 8, 4), "lower" to GridRect(0, 14, 8, 5),
            "moving" to GridRect(12, 0, 8, 6),
        )
        val seam = requireNotNull(seamAt(cards - "moving", WorldPoint(4.0, 9.0), 1.0, unitDp = 4.0))
        assertEquals(4L, seam.top)
        assertEquals(14L, seam.bottom)
        val result = requireNotNull(insertAtSeam(cards, "moving", seam, 0.0, 7.0))
        assertEquals(cards - "moving", result - "moving")
        assertEquals(GridRect(0, 7, 8, 6), result["moving"])
    }

    @Test
    fun insertionOnlyOpensMissingHeight() {
        val cards = mapOf(
            "upper" to GridRect(0, 0, 8, 4), "lower" to GridRect(0, 6, 8, 4),
            "moving" to GridRect(12, 0, 8, 6),
        )
        val seam = requireNotNull(seamAt(cards - "moving", WorldPoint(4.0, 5.0), 1.0, unitDp = 4.0))
        val result = requireNotNull(insertAtSeam(cards, "moving", seam, 0.0))
        assertEquals(cards["upper"], result["upper"])
        assertEquals(GridRect(0, 4, 8, 6), result["moving"])
        assertEquals(10L, result.getValue("lower").y)
    }

    @Test
    fun interveningCardSplitsGapIntoClearSpans() {
        val cards = mapOf(
            "upper" to GridRect(0, 0, 10, 4), "lower" to GridRect(0, 14, 10, 4),
            "blocker" to GridRect(0, 7, 6, 4),
        )
        val clear = requireNotNull(seamAt(cards, WorldPoint(8.0, 9.0), 1.0, unitDp = 4.0))
        assertEquals(6L, clear.left)
        assertEquals(10L, clear.right)
        val blocked = requireNotNull(seamAt(cards, WorldPoint(2.0, 9.0), 1.0, unitDp = 4.0))
        assertFalse(blocked.upper == "upper" && blocked.lower == "lower")
    }

    @Test
    fun narrowGapStillAlignsIncomingCardHorizontallyBeforeMakingSpace() {
        val upper = GridRect(0, 0, 8, 4)
        val lower = GridRect(0, 5, 8, 4)
        val incoming = GridRect(20, 0, 8, 6)
        val seam = requireNotNull(seamAt(mapOf("upper" to upper, "lower" to lower), WorldPoint(4.0, 4.5), 1.0, unitDp = 4.0))
        val placement = alignInGap(incoming, WorldPoint(1.0, 2.0), listOf(upper, lower), seam, 1.0, unitDp = 4.0)
        assertEquals(0.0, placement.position.x, 0.0)
        assertEquals(2.0, placement.position.y, 0.0)
    }
}
