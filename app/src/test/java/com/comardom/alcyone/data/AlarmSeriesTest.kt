package com.comardom.alcyone.data

import com.comardom.alcyone.ui.home.parseSeries
import org.junit.Assert.*
import org.junit.Test
import java.util.GregorianCalendar
import java.util.TimeZone

class AlarmSeriesTest {
    private val zone = TimeZone.getTimeZone("Asia/Shanghai")
    private val day = 20261228
    private val nextDay = 20261229
    private fun at(date: Int, hour: Int, minute: Int) = GregorianCalendar(zone).apply {
        clear()
        set(date / 10000, date / 100 % 100 - 1, date % 100, hour, minute)
    }.timeInMillis
    private val chain = Reminder(minute = 420, alarm = AlarmSeries(5, 7))
    private fun Reminder.after(time: Long) = next(day, time, zone)

    @Test fun inclusiveLastTimeAndUnalignedEnd() {
        assertEquals(AlarmSeries(5, 7), AlarmSeries.until(420, 450, 5))
        assertEquals(AlarmSeries(5, 7), AlarmSeries.until(420, 452, 5))
        assertEquals(AlarmSeries(5, 1), AlarmSeries.until(420, 420, 5))
        assertEquals(AlarmSeries(5, 4), AlarmSeries.until(1430, 5, 5))
    }

    @Test fun rejectBadInputAndOverlappingRounds() {
        assertNull(parseSeries(420, "0", "3", null))
        assertNull(parseSeries(420, "1", "", null))
        assertNull(parseSeries(420, "60", "25", null))
        assertNull(parseSeries(420, "", "7", 450))
        assertEquals(chain.alarm, parseSeries(420, "5", "7", null))
        assertEquals(chain.alarm, parseSeries(420, "5", "", 452))
    }

    @Test fun wholeSeriesUsesFirstRingAsTheAnchor() {
        var cursor = at(20261220, 5, 0)
        repeat(7) { i ->
            val expected = Occurrence(day, at(day, 7, i * 5), i + 1, 7)
            assertEquals(expected, chain.after(cursor))
            assertEquals(expected, chain.after(expected.at - 1))
            cursor = expected.at + 43_000
        }
        assertNull(chain.after(cursor))
    }

    @Test fun recoveryAndStopCurrentNeverShiftOrReplayPreviousRings() {
        assertEquals(Occurrence(day, at(day, 7, 15), 4, 7), chain.after(at(day, 7, 13)))
        assertEquals(5, chain.after(at(day, 7, 15))?.number)
        assertNull(chain.after(at(day, 7, 30)))
    }

    @Test fun endRoundIsNotAReceiptOrPermanentDisable() {
        val daily = chain.copy(weekdays = EVERY_DAY)
        val now = at(day, 7, 4)
        val ended = daily.copy(stoppedDay = day)
        assertTrue(ended.confirmations.isEmpty())
        assertEquals(Occurrence(nextDay, at(nextDay, 7, 0), 1, 7), ended.after(now))
        assertNull(chain.copy(stoppedDay = day).after(now))
        assertNull(daily.copy(enabled = false).after(now))
        val done = daily.toggle(day, now)
        assertEquals(nextDay, done.after(now)?.date)
        assertEquals(2, done.toggle(day, now).after(now)?.number)
        assertEquals(2, daily.copy(confirm = false).toggle(day, now).after(now)?.number)
    }

    @Test fun midnightContinuesIndependentAlarmAndTruncatesDailyCheck() {
        val late = chain.copy(minute = 1435, weekdays = EVERY_DAY, confirm = false)
        val midnight = at(nextDay, 0, 0)
        assertEquals(Occurrence(day, midnight, 2, 7), late.after(midnight - 1))
        assertEquals(Occurrence(day, midnight + 300000, 3, 7), late.after(midnight))
        assertEquals(Occurrence(day, midnight + 300000, 3, 7), late.copy(weekdays = 0).after(midnight))
        val check = late.copy(confirm = true)
        assertEquals(1, check.after(at(day, 23, 54))?.count)
        assertEquals(Occurrence(nextDay, at(nextDay, 23, 55)), check.after(midnight))
    }

    @Test fun endingOneRoundDoesNotAffectOtherTimesOrGetUndoneByAnOpenDraft() {
        val evening = chain.copy(id = "evening", minute = 1200)
        val item = Schedule(date = day, reminders = listOf(chain, evening))
        val live = item.withReminder(chain.copy(stoppedDay = day))
        val saved = item.copy(title = "改名").keepLiveConfirmations(live)
        val now = at(day, 7, 6)
        assertNull(saved.reminders.first().after(now))
        assertEquals(1, saved.reminders.last().after(now)?.number)
        val changed = item.withReminder(chain.copy(minute = 500)).keepLiveConfirmations(live)
        assertEquals(at(day, 8, 20), changed.reminders.first().after(now)?.at)
    }

    @Test fun weeklySeriesAndOrdinaryReminderAreIndependent() {
        val weekend = chain.copy(weekdays = WEEKEND)
        assertEquals(20270102, weekend.after(at(day, 7, 1))?.date)
        val ordinary = chain.copy(alarm = null)
        assertEquals(Occurrence(day, at(day, 7, 0)), ordinary.after(at(day, 6, 59)))
        assertNull(ordinary.after(at(day, 7, 1)))
    }
}
