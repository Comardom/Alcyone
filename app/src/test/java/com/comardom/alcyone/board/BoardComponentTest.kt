package com.comardom.alcyone.board

import com.comardom.alcyone.calendar.CalendarDataSource
import java.util.GregorianCalendar
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class BoardComponentTest {
    @Test
    fun sameMonthSharesCalendarDataWhileSelectionsAndMonthsRemainIndependent() {
        val source = CalendarDataSource(GregorianCalendar(2026, 11, 18))
        val first = defaultCalendar(20261215)
        val second = BoardComponent("calendar-2", "下月", configuration = ComponentConfiguration.Calendar(CalendarMonth(2027, 1), 20270102))
        val a = first.configuration as ComponentConfiguration.Calendar
        val b = second.configuration as ComponentConfiguration.Calendar
        val current = source.grid(a.month)
        assertSame(current, source.grid(CalendarMonth(2026, 12)))
        assertEquals(20261215, current.selectedDate(a.selectedDate))
        assertEquals(20270102, source.grid(b.month).selectedDate(b.selectedDate))
        assertEquals(20270101, source.grid(b.month).selectedDate(null))
        assertEquals(CalendarMonth(2027, 1), current.month.plusMonths(1))
        assertEquals(CalendarMonth(2026, 11), current.month.plusMonths(-1))
    }

    @Test
    fun deletingOneInstanceRemovesItsModeStateOnly() {
        val first = defaultCalendar()
        val second = BoardComponent("calendar-2", "第二张")
        val a = GridRect(-98, -84, 98, 84)
        val b = GridRect(0, 0, 98, 84)
        val snapshot = BoardSnapshot(
            free = FreeBoardSnapshot(layout = mapOf(first.id to a, second.id to b)),
            panorama = PanoramaSnapshot(order = listOf(first.id, second.id), currentId = second.id,
                slot = 1, scrollOffsets = mapOf(first.id to 4, second.id to 30)),
            components = listOf(first, second),
        )
        val remaining = snapshot.withoutComponent(second.id)
        assertEquals(listOf(first), remaining.components)
        assertEquals(mapOf(first.id to a), remaining.free.layout)
        assertEquals(listOf(first.id), remaining.panorama.order)
        assertEquals(mapOf(first.id to 4), remaining.panorama.scrollOffsets)
        assertEquals(first.id, remaining.panorama.reconcile(listOf(first.id)).currentId)
    }

    @Test
    fun additionFindsSpaceNearCurrentViewportAndNeverCoversExistingCards() {
        val occupied = listOf(GridRect(-100, -100, 20, 20), GridRect(5000, 5000, 20, 20))
        val desired = centeredRect(WorldPoint(-90.0, -90.0), 20, 20)
        val actual = nearestVacant(desired, occupied)
        assertFalse(occupied.any(actual::overlaps))
        assertTrue(actual.x < 0 && actual.y < 0)
        assertEquals(desired.width, actual.width)
        assertEquals(desired.height, actual.height)
    }

    @Test
    fun initialAgendaTouchesCalendarUntilManuallyDetached() {
        val calendar = GridRect(50, 70, 100, 95)
        val agenda = GridRect(0, 0, 100, 30)
        val cards = mapOf("calendar" to calendar, "agenda" to agenda, "test-a" to calendar.copy(y = 170))
        val links = mapOf("agenda" to "calendar")
        val initial = restoreLayout(cards, cards - "agenda", links)
        assertEquals(agenda.copy(x = 50, y = 165), initial["agenda"])
        assertFalse(initial.getValue("agenda").overlaps(initial.getValue("test-a")))
        val taller = cards + ("calendar" to calendar.copy(height = 105))
        val moved = restoreLayout(taller, initial, links)
        assertEquals(175L, moved.getValue("agenda").y)
        val detached = agenda.copy(x = -200)
        val restored = restoreLayout(cards, moved + ("agenda" to detached), links)
        assertEquals(detached, restored["agenda"])
    }
}
