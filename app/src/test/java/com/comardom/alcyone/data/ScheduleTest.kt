package com.comardom.alcyone.data

import com.comardom.alcyone.board.*
import com.comardom.alcyone.calendar.CalendarDataSource
import java.util.GregorianCalendar
import org.junit.Assert.*
import org.junit.Test

class ScheduleTest {
    @Test fun midnightAndLeapDayUseSameDatesForMarksAndRows() {
        val item = Schedule(date = 20240228, start = 1380, endDate = 20240301, end = 0)
        assertTrue(item.onDay(20240229))
        assertFalse(item.onDay(20240301))
        val later = item.copy(end = 1)
        val rows = timeline(20240301, listOf(item, later))
        assertEquals(listOf(item, later), rows[20240229])
        assertEquals(listOf(later), rows[20240301])
    }

    @Test fun ongoingChecksAreIndependentAndOptional() {
        val item = Schedule(date = 20261230, kind = Kind.Ongoing)
        assertEquals(item, item.toggle(20261231))
        val checked = item.copy(daily = true).toggle(20261231)
        assertTrue(checked.done(20261231))
        assertFalse(checked.done(20270101))
        assertEquals(item.copy(daily = true), checked.toggle(20261231))
        assertEquals(emptyList<Schedule>(), timeline(20261231, listOf(item))[20261231])
        assertTrue(item.copy(kind = Kind.Task).toggle(20261230).completed)
    }

    @Test fun linkedCardsPersistAndKeepTheirDateOnCalendarRemoval() {
        val source = CalendarDataSource(GregorianCalendar(2026, 11, 1))
        val calendar = defaultCalendar(20261228)
        val agenda = ComponentConfiguration.Agenda(calendar.id)
        val first = BoardComponent("a", "日程", configuration = agenda)
        val second = BoardComponent("b", "任务", configuration = agenda.copy(tasksOnly = true))
        val cards = listOf(calendar, first, second)
        cards.forEach { assertEquals(it, decodeComponent(encodeComponent(it))) }
        val remaining = BoardSnapshot(free = FreeBoardSnapshot(), components = cards).withoutComponent(calendar.id, source)
        assertEquals(2, remaining.components.size)
        remaining.components.forEach {
            val config = it.configuration as ComponentConfiguration.Agenda
            assertNull(config.calendarId)
            assertEquals(20261228, config.selectedDay(remaining.components, source))
            assertEquals(it, decodeComponent(encodeComponent(it)))
        }
    }

    @Test fun emptyAnchorAndLongSpansStayBounded() {
        val span = Schedule(date = 20200101, endDate = 20500101)
        val rows = timeline(20261228, listOf(span))
        assertTrue(rows.size <= 183)
        assertEquals(listOf(span), rows[20261228])
        assertEquals(emptyList<Schedule>(), timeline(20510101, listOf(span))[20510101])
    }

    @Test fun weekIncludesSevenDaysOnBothSidesAcrossYearAndLeapDay() {
        val days = listOf(20261224, 20261225, 20270101, 20270108, 20270109, 20270301)
        assertEquals(AgendaWeek(days, 1, 2), agendaWeek(20270101, days))
        val leap = listOf(20240222, 20240223, 20240301, 20240308)
        assertEquals(AgendaWeek(leap, 1, 0), agendaWeek(20240301, leap))
    }

    @Test fun firstLineBecomesTitleWithoutOverwritingNotes() {
        val original = Schedule(date = 20261220, title = "原有标题", notes = "独立备注")
        assertEquals("原有标题", original.content)
        val saved = original.edited("  课程答辩  \r\n带上电脑\n\n准备演示  ")
        assertEquals("课程答辩", saved.title)
        assertEquals("课程答辩\n带上电脑\n\n准备演示", saved.content)
        assertEquals(original.notes, saved.notes)
        assertEquals(saved, saved.edited(saved.content))
        assertTrue(saved.edited(" \n ").title.isBlank())
    }

    @Test fun typeChangeKeepsHistoryAndClearsInapplicableTimes() {
        val log = Schedule(date = 20261220, kind = Kind.Ongoing, daily = true).toggle(20261220)
        val task = log.copy(kind = Kind.Task, start = 540, end = 600).edited("提交材料")
        assertFalse(task.daily)
        assertNull(task.end)
        assertEquals(540, task.start)
        val restored = task.copy(kind = Kind.Ongoing, daily = true).edited(task.content)
        assertTrue(restored.done(20261220))
        assertNull(restored.start)
    }

    @Test fun editedEndMustFollowStartIncludingOvernight() {
        val event = Schedule(date = 20261220, start = 540, end = 540)
        assertFalse(event.edited("答辩").validTime)
        assertTrue(event.copy(endDate = 20261221, end = 0).edited("答辩").validTime)
        assertTrue(event.copy(end = null).edited("答辩").validTime)
    }
}
