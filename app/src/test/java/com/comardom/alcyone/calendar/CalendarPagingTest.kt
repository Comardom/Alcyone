package com.comardom.alcyone.calendar

import com.comardom.alcyone.board.CalendarMonth
import com.comardom.alcyone.board.ComponentConfiguration
import java.util.GregorianCalendar
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class CalendarPagingTest {
    @Test
    fun returningToTodayPlacesDistantMonthsDirectlyBesideTheDisplayedMonth() {
        val source = CalendarDataSource(GregorianCalendar(2026, 11, 19))
        val today = CalendarMonth(2026, 12)
        val past = CalendarMonth(2020, 1)
        val future = CalendarMonth(2030, 1)
        assertEquals(listOf(past, today), source.pagingMonths(past, true).map { it.month })
        assertEquals(listOf(today, future), source.pagingMonths(future, true).map { it.month })
        assertEquals(listOf(202611, 202612, 202701), source.pagingMonths(today, false).map { it.month.key })
    }

    @Test
    fun titleAndWeekdayRowsHaveTheSameHeightAsDateRows() {
        val source = CalendarDataSource(GregorianCalendar(2026, 11, 19))
        val fiveWeeks = source.grid(CalendarMonth(2026, 12))
        val sixWeeks = source.grid(CalendarMonth(2027, 1))
        val fourWeeks = source.grid(CalendarMonth(2026, 2))
        val width = 1368
        val cell = calendarCellHeight(width)

        assertEquals(6, fourWeeks.rowCount)
        assertEquals(7, fiveWeeks.rowCount)
        assertEquals(8, sixWeeks.rowCount)
        assertEquals(cell * 7, calendarHeight(width, fiveWeeks.rowCount))
        assertEquals(cell, calendarHeight(width, sixWeeks.rowCount) - calendarHeight(width, fiveWeeks.rowCount))
    }

    @Test
    fun returningToTodayRestoresFollowingMonthAndSelectsActualToday() {
        val source = CalendarDataSource(GregorianCalendar(2026, 11, 19))
        val browsed = ComponentConfiguration.Calendar(CalendarMonth(2027, 3), 20270317)
        val returned = source.returnToToday(browsed)
        assertEquals(ComponentConfiguration.Calendar(month = null, selectedDate = 20261219), returned)
        assertEquals(20261219, source.grid(returned.month).selectedDate(returned.selectedDate))
    }

    @Test
    fun clockRefreshReusesSameDayCacheAndUpdatesTodayAcrossMidnight() {
        val source = CalendarDataSource(GregorianCalendar(2026, 11, 19, 23, 59))
        val originalGrid = source.grid(null)
        val sameDay = source.refreshed(GregorianCalendar(2026, 11, 19, 23, 59, 59))
        assertSame(source, sameDay)
        assertSame(originalGrid, sameDay.grid(null))

        val nextDay = source.refreshed(GregorianCalendar(2026, 11, 20, 0, 0))
        assertEquals(20261220, nextDay.grid(null).todayKey)
        assertEquals(20261220, nextDay.grid(null).selectedDate(null))
        assertEquals(20261219, nextDay.grid(null).selectedDate(20261219))
    }

    @Test
    fun clockRefreshFollowsNewMonthOnlyForFollowingCalendars() {
        val source = CalendarDataSource(GregorianCalendar(2026, 11, 31))
        val nextYear = source.refreshed(GregorianCalendar(2027, 0, 1))
        assertEquals(CalendarMonth(2027, 1), nextYear.currentMonth)
        assertEquals(20270101, nextYear.grid(null).todayKey)
        val following = ComponentConfiguration.Calendar(selectedDate = 20261219)
        assertEquals(20270101, nextYear.reconcileFollowingMonth(following).selectedDate)
        val stillVisible = following.copy(selectedDate = 20261231)
        assertEquals(stillVisible, nextYear.reconcileFollowingMonth(stillVisible))
        val fixed = following.copy(month = CalendarMonth(2026, 12))
        assertEquals(fixed, nextYear.reconcileFollowingMonth(fixed))
    }

    @Test
    fun monthTurnKeepsSelectionWhenTheDateIsVisibleInBothGridsAcrossNewYear() {
        val source = CalendarDataSource(GregorianCalendar(2026, 11, 19))
        val december = source.grid(CalendarMonth(2026, 12))
        val january = source.grid(CalendarMonth(2027, 1))

        assertEquals(20261229, december.selectionFor(january, 20261229))
        assertEquals(20270102, december.selectionFor(january, 20270102))
        assertEquals(20270101, january.selectionFor(december, 20270101))
        assertEquals(20261231, january.selectionFor(december, 20261231))
    }

    @Test
    fun monthTurnFallsBackToTheFirstOrLastVisibleDateAndCommitsThePreviewSelection() {
        val source = CalendarDataSource(GregorianCalendar(2026, 11, 19))
        val december = source.grid(CalendarMonth(2026, 12))
        val january = source.grid(CalendarMonth(2027, 1))
        val forward = ComponentConfiguration.Calendar(december.month, 20261219)
        val backward = ComponentConfiguration.Calendar(january.month, 20270116)

        val forwardPreview = december.selectionFor(january, forward.selectedDate)
        val backwardPreview = january.selectionFor(december, backward.selectedDate)
        assertEquals(20261227, forwardPreview)
        assertEquals(20270102, backwardPreview)
        assertEquals(ComponentConfiguration.Calendar(january.month, forwardPreview), source.changeMonth(forward, january.month))
        assertEquals(ComponentConfiguration.Calendar(december.month, backwardPreview), source.changeMonth(backward, december.month))
        assertEquals(forwardPreview, december.selectionFor(january, null))
    }

    @Test
    fun cornerFallbackAlsoWorksForMonthsWithoutAdjacentMonthCells() {
        val source = CalendarDataSource(GregorianCalendar(2026, 1, 15))
        val february = source.grid(CalendarMonth(2026, 2))
        val january = source.grid(CalendarMonth(2026, 1))
        val march = source.grid(CalendarMonth(2026, 3))

        assertEquals(20260201, january.selectionFor(february, 20260115))
        assertEquals(20260228, march.selectionFor(february, 20260315))
    }

    @Test
    fun preloadsTwoMonthsOnEitherSideAndReusesObjectsAfterTurn() {
        val source = CalendarDataSource(GregorianCalendar(2026, 11, 18))
        val first = source.preloadMonths(CalendarMonth(2026, 12))
        assertEquals(
            listOf(202610, 202611, 202612, 202701, 202702),
            first.map { it.month.key },
        )
        val next = source.preloadMonths(CalendarMonth(2027, 1))
        assertEquals(listOf(202611, 202612, 202701, 202702, 202703), next.map { it.month.key })
        first.drop(1).zip(next).forEach { (old, retained) -> assertSame(old, retained) }
    }

    @Test
    fun variableHeightPagesStayAdjacentAndKeepTheirOwnMeasurements() {
        val strip = MonthStrip(listOf(200, 240, 280, 200, 240), 2)
        assertEquals(listOf(-440, -240, 0, 280, 480), (0..4).map(strip::topOf))
        assertEquals(280, strip.currentHeight)
        assertEquals(-280f, strip.clampOffset(-350f), 0f)
        assertEquals(240f, strip.clampOffset(350f), 0f)
        assertEquals(0, strip.topOf(3) + strip.clampOffset(-350f).toInt())
        val next = MonthStrip(listOf(200, 240, 280, 200, 240), 3)
        assertEquals(200, next.currentHeight)
    }

    @Test
    fun clippingHeightFollowsThePageFromTheFirstMovementInEitherDirection() {
        val strip = MonthStrip(listOf(200, 240, 280), 1)
        assertEquals(MonthFrame(-6, 241, 280), strip.frame(-6f))
        assertEquals(MonthFrame(-120, 260, 280), strip.frame(-120f))
        assertEquals(MonthFrame(-240, 280, 280), strip.frame(-400f))
        assertEquals(MonthFrame(0, 240, 240), strip.frame(0f))
        assertEquals(MonthFrame(100, 220, 200), strip.frame(100f))
        assertEquals(MonthFrame(200, 200, 200), strip.frame(400f))
    }

    @Test
    fun movingBetweenEqualHeightMonthsOnlyShiftsThePages() {
        val strip = MonthStrip(listOf(240, 240, 240), 1)
        assertEquals(MonthFrame(65, 240, 240), strip.frame(65f))
        assertEquals(MonthFrame(-120, 240, 240), strip.frame(-120f))
    }

    @Test
    fun releasedPageSettlesAtTheExactPositionAndHeightOfTheTargetMonth() {
        val strip = MonthStrip(listOf(200, 240, 280), 1)
        val next = strip.frame(strip.offsetFor(2))
        val previous = strip.frame(strip.offsetFor(0))
        val cancelled = strip.frame(strip.offsetFor(1))

        assertEquals(MonthFrame(-240, 280, 280), next)
        assertEquals(0, strip.topOf(2) + next.offset)
        assertEquals(MonthFrame(200, 200, 200), previous)
        assertEquals(0, strip.topOf(0) + previous.offset)
        assertEquals(MonthFrame(0, 240, 240), cancelled)
    }

    @Test
    fun normalSwipeAndFlickTurnOneMonthAndSmallDragReturnsToCurrent() {
        val strip = MonthStrip(listOf(200, 240, 280, 200, 240), 2)
        fun turn(offset: Float, velocity: Float = 0f) = strip.targetIndex(offset, velocity, 56f, 800f, 8f)
        assertEquals(3, turn(-100f))
        assertEquals(1, turn(100f))
        assertEquals(2, turn(12f))
        assertEquals(3, turn(-15f, -900f))
        assertEquals(2, turn(-15f, 900f))
        assertEquals(3, turn(-1000f))
    }

    @Test
    fun firstSupportedMonthCannotSwipeBeforeStart() {
        val source = CalendarDataSource(GregorianCalendar(2026, 11, 18))
        val first = source.preloadMonths(CalendarMonth(1, 1))
        assertEquals(listOf(101, 102, 103), first.map { it.month.key })
        val strip = MonthStrip(listOf(220, 240, 200), 0)
        assertEquals(0f, strip.clampOffset(50f), 0f)
        assertEquals(MonthFrame(0, 220, 220), strip.frame(50f))
        assertEquals(0, strip.targetIndex(80f, 900f, 56f, 800f, 8f))
    }
}
