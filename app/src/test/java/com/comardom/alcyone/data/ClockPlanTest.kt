package com.comardom.alcyone.data

import java.util.Calendar
import java.util.GregorianCalendar
import org.junit.Assert.*
import org.junit.Test

class ClockPlanTest {
    private val monday = GregorianCalendar(2026, Calendar.DECEMBER, 21, 8, 0)
    private val plan = ClockPlan("s", "r", 20261221, 481, 0, 5, 3)

    @Test fun singleAlarmMustBeTheNextOccurrenceOfTheTime() {
        assertEquals(ClockTiming.Ready, plan.timing(0, monday))
        assertEquals(ClockTiming.Passed, plan.copy(minute = 480).timing(0, monday))
        val tomorrow = plan.copy(date = 20261222)
        assertEquals(ClockTiming.Later, tomorrow.timing(0, monday))
        assertEquals(ClockTiming.Later, tomorrow.copy(minute = 480).timing(0, monday))
        assertEquals(ClockTiming.Ready, tomorrow.copy(minute = 479).timing(0, monday))
        assertEquals(ClockTiming.Later, plan.copy(date = 20261230).timing(0, monday))
    }

    @Test fun midnightAcrossYearKeepsOnlyRemainingRings() {
        val series = plan.copy(date = 20261231, minute = 1438)
        val night = GregorianCalendar(2026, 11, 31, 23, 57)
        assertEquals(3, series.time(1))
        assertEquals(ClockTiming.Ready, series.timing(1, night))
        night.add(Calendar.MINUTE, 5)
        assertEquals(listOf(1, 2), ClockBatch(series, "", "").pending(false, night))
    }

    @Test fun weeklyDoesNotStartEarly() {
        val nextMonday = plan.copy(date = 20261228, weekdays = 1)
        assertEquals(ClockTiming.Later, nextMonday.timing(0, monday))
        assertEquals(ClockTiming.Ready, nextMonday.copy(minute = 479).timing(0, monday))
        val weekend = plan.copy(weekdays = WEEKEND, minute = 1438)
        assertEquals(listOf(Calendar.SATURDAY, Calendar.SUNDAY), weekend.days(0))
        assertEquals(listOf(Calendar.SUNDAY, Calendar.MONDAY), weekend.days(1))
        assertEquals(ClockTiming.Later, weekend.timing(1, GregorianCalendar(2026, 11, 21, 0, 1)))
    }

    @Test fun onlyEnabledExternalAlarmsAreExported() {
        val app = Reminder(minute = 1438, weekdays = EVERY_DAY, alarm = AlarmSeries())
        val clock = app.copy(systemClock = true)
        val item = Schedule(date = 20261221, reminders = listOf(app, clock.copy(enabled = false), clock))
        assertEquals(1, item.clockPlans().single().count)
        assertEquals(3, item.copy(reminders = listOf(clock.copy(confirm = false))).clockPlans().single().count)
    }

    @Test fun resumeAndDismissOnlyDispatchedLabels() {
        val first = ClockBatch(plan, "上课", "clock").dispatched(0, false)
        assertNotEquals(first.tag(0), first.tag(1))
        assertEquals(listOf(1, 2), first.pending(false, monday))
        assertEquals(listOf(0), first.pending(true, monday))
        assertTrue(runCatching { first.dispatched(2, true) }.isFailure)
        val retired = first.dispatched(0, true)
        assertTrue(retired.pending(true, monday).isEmpty())
        assertTrue(retired.pending(false, monday).isEmpty())
    }

    @Test fun automaticTransfersWaitForEachIndividualWindow() {
        val batch = ClockBatch(plan.copy(date = 20270101, minute = 480), "上课", "clock", automatic = true)
        val first = GregorianCalendar(2026, 11, 31, 8, 1)
        assertEquals(0 to first.timeInMillis, batch.nextTransfer(monday))
        assertEquals(ClockTiming.Ready, batch.plan.timing(0, first))
        assertEquals(ClockTiming.Later, batch.plan.timing(1, first))
        val remaining = batch.dispatched(0, false)
        first.add(Calendar.MINUTE, 5)
        assertEquals(1 to first.timeInMillis, remaining.nextTransfer(monday))
        assertNull(remaining.copy(automatic = false).nextTransfer(monday))
        assertNull(remaining.dispatched(0, true).nextTransfer(monday))
    }

    @Test fun weeklyWindowBeginsAfterLastExcludedWeekday() {
        val batch = ClockBatch(plan.copy(date = 20261228, weekdays = 1), "", "clock", automatic = true)
        val ready = GregorianCalendar(2026, 11, 21, 8, 2)
        assertEquals(0 to ready.timeInMillis, batch.nextTransfer(monday))
        assertEquals(ClockTiming.Ready, batch.plan.timing(0, ready))
    }

    @Test fun preflightChecksOnlySentRingsAndAdvancesOncePerRing() {
        val batch = ClockBatch(plan, "", "clock", automatic = true)
        val now = monday.timeInMillis
        assertNull(batch.nextCheck(now))
        val sent = batch.dispatched(0, false).dispatched(2, false)
        assertEquals(now + 60_000, sent.nextCheck(now))
        val checked = sent.copy(checkedAt = now + 60_000)
        assertEquals(now + 11 * 60_000, checked.nextCheck(now))
        assertNull(checked.copy(automatic = false).nextCheck(now))
        assertNull(checked.nextCheck(now + 12 * 60_000))
    }

    @Test fun deleteTargetsOnlyThisSchedulesSentSingleAlarms() {
        val batch = ClockBatch(plan, "上课", "clock", sent = setOf(0, 2), dismissed = setOf(0))
        assertEquals(listOf(2), batch.autoDismissIndices(plan.scheduleId))
        assertTrue(batch.autoDismissIndices("other").isEmpty())
        assertTrue(batch.copy(plan = plan.copy(weekdays = EVERY_DAY)).autoDismissIndices(plan.scheduleId).isEmpty())
        assertTrue(batch.copy(automatic = true).autoDismissIndices(plan.scheduleId).isEmpty())
        assertTrue(batch.dispatched(2, true).autoDismissIndices(plan.scheduleId).isEmpty())
    }
}
