package com.comardom.alcyone.board

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PanoramaTest {
    private val ids = listOf("A", "B")

    @Test
    fun onlyTheDepartingCardMovesDuringExitAndThePreviewStaysVisible() {
        val cards = listOf("A", "B", "C", "D")
        for (side in PanoramaSide.entries) {
            for (scale in listOf(0.4, 0.65, 1.0)) {
                for (direction in listOf(-1L, 1L)) {
                    val state = PanoramaSnapshot(side = side, scale = scale).reconcile(cards)
                    val before = panoramaPages(state, cards, 400.0)
                    val after = panoramaPages(state.jumpTo(direction, cards), cards, 400.0)
                    val transitions = panoramaTransitions(before, after)
                    val leaving = transitions.single { it.leaving }
                    assertTrue((leaving.leftAt(0f) - leaving.leftAt(0.5f)) * direction > 0)
                    assertTrue(leaving.leftAt(1f) >= 400.0 || leaving.leftAt(1f) + leaving.page.width <= 0.0001)
                    val retained = transitions.filter { move ->
                        !move.leaving && before.any { it.slot == move.page.slot }
                    }
                    assertEquals(before.size - 1, retained.size)
                    for (move in retained) {
                        val original = before.single { it.slot == move.page.slot }
                        assertEquals(original.left, move.leftAt(1f), 0.0001)
                        for (step in 0..20) {
                            val x = move.leftAt(step / 10f)
                            assertTrue(x < 400.0 && x + original.width > 0.0)
                        }
                    }
                    val incoming = transitions.single { !it.leaving && it !in retained }
                    val entry = incoming.leftAt(1f)
                    assertTrue(entry >= 399.9999 || entry + incoming.page.width <= 0.0001)
                    for (page in after) {
                        val move = transitions.single { it.page.slot == page.slot }
                        assertEquals(page.left, move.leftAt(2f), 0.0001)
                    }
                }
            }
        }
    }

    @Test
    fun selectingTheRepeatedPreviewKeepsThatOccurrenceFromStartToFinish() {
        val start = PanoramaSnapshot(scale = 0.4).reconcile(ids)
        val before = panoramaPages(start, ids, 400.0)
        val after = panoramaPages(start.jumpTo(2, ids), ids, 400.0)
        val moves = panoramaTransitions(before, after)
        assertEquals(listOf(0L, 1L), moves.filter { it.leaving }.map { it.page.slot })
        val repeated = moves.single { it.page.slot == 2L }
        assertEquals("A", repeated.page.id)
        assertEquals(304.0, repeated.leftAt(1f), 0.0001)
        assertEquals(152.0, repeated.leftAt(1.5f), 0.0001)
        assertEquals(0.0, repeated.leftAt(2f), 0.0001)
    }

    @Test
    fun normalScaleLeavesFivePercentPreviewOnEitherSide() {
        val state = PanoramaSnapshot().reconcile(ids)
        val left = panoramaPages(state, ids, 400.0)
        assertEquals(listOf("A", "B"), left.map { it.id })
        assertEquals(0.0, left[0].left, 0.0)
        assertEquals(380.0, left[0].width, 0.0001)
        assertEquals(20.0, 400.0 - left[1].left, 0.0001)
        val right = panoramaPages(state.copy(side = PanoramaSide.Right), ids, 400.0)
        assertEquals(listOf("B", "A"), right.map { it.id })
        assertEquals(-360.0, right[0].left, 0.0001)
        assertEquals(20.0, right[1].left, 0.0001)
        assertEquals(400.0, right[1].left + right[1].width, 0.0001)
    }

    @Test
    fun minimumScaleRepeatsPagesAndSelectsActualOccurrence() {
        val state = PanoramaSnapshot(scale = 0.4).reconcile(ids)
        val pages = panoramaPages(state, ids, 400.0)
        assertEquals(listOf("A", "B", "A"), pages.map { it.id })
        assertEquals(152.0, pages[0].width, 0.0001)
        assertEquals(96.0, 400.0 - pages.last().left, 0.0001)
        val selected = state.jumpTo(pages.last().slot, ids)
        assertEquals("A", selected.currentId)
        assertNotEquals(state.slot, selected.slot)
        assertEquals(pages.last().slot, panoramaPages(selected, ids, 400.0).first().slot)
        assertEquals(selected, selected.reconcile(ids))
        val right = panoramaPages(state.copy(side = PanoramaSide.Right), ids, 400.0)
        assertEquals(listOf("A", "B", "A"), right.map { it.id })
        assertEquals(listOf(-2L, -1L, 0L), right.map { it.slot })
    }

    @Test
    fun loopingHandlesNegativeSlotsAndConsecutiveSwipes() {
        val three = listOf("A", "B", "C")
        val start = PanoramaSnapshot().reconcile(three)
        val previous = start.jumpTo(-1, three)
        assertEquals("C", previous.currentId)
        assertEquals(previous, previous.reconcile(three))
        val next = previous.jumpTo(previous.slot + 1, three)
        assertEquals(start, next)
        assertEquals("A", start.jumpTo(3L, three).currentId)
    }

    @Test
    fun reorderKeepsCurrentIdentityAndRetainsHiddenPages() {
        val all = listOf("A", "B", "C", "D")
        val state = PanoramaSnapshot().reconcile(all).jumpTo(1, all)
        val reordered = state.reorderCurrent(1, listOf("A", "B", "D"))
        assertEquals("B", reordered.currentId)
        assertEquals(listOf("A", "D", "B"), reordered.activeOrder(listOf("A", "B", "D")))
        assertTrue("C" in reordered.order)
        assertEquals("B", reordered.reconcile(all).currentId)
        assertEquals("A", reordered.reconcile(listOf("A")).currentId)
    }

    @Test
    fun dialScaleStaysInRangeAndPreservesPage() {
        val state = PanoramaSnapshot().reconcile(ids).jumpTo(1, ids)
        val tiny = state.zoom(-3.0)
        assertEquals(0.4, tiny.scale, 0.0)
        assertEquals(state.currentId, tiny.currentId)
        assertEquals(1.0, tiny.zoom(3.0).scale, 0.0)
        assertTrue(tiny.zoom(0.1).scale > 0.4)
    }

    @Test
    fun calendarAndFirstVisibleAgendaShareOnePage() {
        val (calendar, agenda) = defaultComponents()
        val extra = agenda.copy(id = "tasks")
        val independent = agenda.copy(id = "other", configuration = ComponentConfiguration.Agenda(null))
        assertEquals(mapOf(agenda.id to calendar.id), panoramaHosts(listOf(calendar, agenda, extra, independent)))
        assertEquals(mapOf(extra.id to calendar.id), panoramaHosts(listOf(calendar, agenda.copy(hidden = true), extra)))
        assertTrue(panoramaHosts(listOf(calendar.copy(hidden = true), agenda)).isEmpty())
    }
}
