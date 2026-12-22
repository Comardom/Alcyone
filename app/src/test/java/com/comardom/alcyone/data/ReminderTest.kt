package com.comardom.alcyone.data

import java.util.GregorianCalendar
import java.util.TimeZone
import org.junit.Assert.*
import org.junit.Test

class ReminderTest {
    private val zone = TimeZone.getTimeZone("Asia/Shanghai")
    private fun at(day: Int, hour: Int, minute: Int = 0) = GregorianCalendar(zone).apply {
        clear()
        set(day / 10000, day / 100 % 100 - 1, day % 100, hour, minute)
    }.timeInMillis

    private val friday = 20261218
    private val saturday = 20261219
    private val sunday = 20261220
    private val morning = Reminder(minute = 480, weekdays = EVERY_DAY)
    private val evening = Reminder(minute = 1200, weekdays = EVERY_DAY)
    private val weekend = Reminder(minute = 600, weekdays = WEEKEND, confirm = false)
    private val item = Schedule(date = friday, title = "练习", reminders = listOf(morning, evening, weekend))

    @Test fun dailyAndWeekendRulesStackAndConfirmIndependently() {
        assertEquals(listOf(morning, evening), item.rulesFor(friday, friday, friday))
        assertEquals(listOf(morning, weekend, evening), item.rulesFor(saturday, saturday, saturday))
        val done = item.withReminder(morning.toggle(saturday, at(saturday, 8)))
        assertEquals(3, done.reminders.size)
        assertEquals(1, done.reminders.count { saturday in it.confirmations })
        assertTrue(done.rulesFor(sunday, sunday, sunday).all { sunday !in it.confirmations })
        assertEquals(weekend, weekend.toggle(saturday, at(saturday, 10)))
        assertEquals(item, done.withReminder(done.reminders.first().toggle(saturday, 123)))
    }

    @Test fun selectsNextLocalOccurrenceAndSkipsAlreadyConfirmedDays() {
        assertEquals(at(saturday, 10), weekend.next(friday, at(friday, 7), zone)?.at)
        assertEquals(at(sunday, 10), weekend.next(friday, at(saturday, 10), zone)?.at)
        assertEquals(at(20261226, 10), weekend.next(friday, at(sunday, 11), zone)?.at)
        val early = morning.toggle(saturday, at(saturday, 7))
        assertEquals(at(sunday, 8), early.next(friday, at(saturday, 7), zone)?.at)
        assertEquals(at(saturday, 20), evening.next(friday, at(saturday, 7), zone)?.at)
        assertEquals(at(saturday, 8), morning.next(saturday, at(friday, 6), zone)?.at)
    }

    @Test fun singleOccurrenceExpiresAndCheckOnlyNeverSchedules() {
        val single = Reminder(minute = 0)
        assertEquals(at(20270101, 0), single.next(20270101, at(20261231, 23, 59), zone)?.at)
        assertNull(single.next(friday, at(friday, 1), zone))
        assertNull(Reminder(weekdays = EVERY_DAY).next(friday, at(friday, 1), zone))
        assertFalse(item.copy(reminders = listOf(weekend)).requiresReceipt)
    }

    @Test fun selectedWeekdaysFollowMondayFirstAndRespectStartDate() {
        val mondays = morning.copy(weekdays = 1)
        assertEquals(at(20261221, 8), mondays.next(friday, at(friday, 6), zone)?.at)
        assertEquals(at(20261228, 8), mondays.next(friday, at(20261221, 9), zone)?.at)
        assertFalse(weekend.applies(sunday, saturday))
        assertTrue(weekend.applies(sunday, sunday))
        assertFalse(weekend.applies(sunday, 20261221))
    }

    @Test fun oldConfirmationIsNotSilentlyTurnedIntoANotification() {
        val old = Schedule(date = friday, kind = Kind.Task).toggle(friday, 4567)
        val converted = old.forEditor()
        assertEquals(4567L, converted.reminders.single().confirmations[friday])
        assertEquals(converted, converted.forEditor())
        assertNull(converted.reminders.single().minute)
        val checks = Schedule(date = friday, kind = Kind.Ongoing, daily = true, checks = setOf(friday, sunday))
        assertEquals(checks.checks, checks.forEditor().reminders.single().confirmations.keys)
    }

    @Test fun mixedRulesOnlyCarryUncheckedSinglesIntoToday() {
        val single = Reminder(minute = 660)
        val mixed = item.withReminder(single)
        assertEquals(listOf(morning, weekend, single, evening), mixed.rulesFor(sunday, sunday, sunday))
        assertEquals(listOf(morning, weekend, evening), mixed.rulesFor(sunday, sunday, friday))
        val done = mixed.withReminder(single.toggle(friday, at(sunday, 12)))
        assertEquals(listOf(morning, weekend, evening), done.rulesFor(sunday, sunday, sunday))
        val old = Schedule(date = 20260101, reminders = listOf(single))
        assertEquals(listOf(old), agendaTimeline(sunday, sunday, listOf(old))[sunday])
        assertFalse(old.onDay(sunday))
        assertTrue(agendaTimeline(sunday, sunday,
            listOf(old.withReminder(single.toggle(old.date, at(sunday, 12))))).getValue(sunday).isEmpty())
    }

    @Test fun pastAndTodayShareOnlyTheOverdueOccurrence() {
        val single = Reminder(minute = 660)
        val mixed = item.withReminder(single)
        val history = agendaEntries(saturday, sunday, listOf(mixed), false)
        assertEquals(1, history.values.flatten().count { it.reminder == single })
        assertTrue(history.getValue(sunday).any { it.reminder == single })
        assertEquals(2, history.getValue(friday).size)
        val filtered = agendaEntries(saturday, sunday, listOf(mixed), true)
        assertTrue(filtered.values.flatten().all { it.reminder?.confirm == true })
        val original = agendaEntries(friday, sunday, listOf(mixed), false)
        assertTrue(original.getValue(friday).any { it.reminder == single })
        assertFalse(original.getValue(sunday).any { it.reminder == single })
    }

    @Test fun savingDraftRetainsNotificationConfirmationAndEditedTime() {
        val newTime = morning.copy(minute = 490)
        val draft = item.withReminder(newTime)
        val stored = item.withReminder(morning.toggle(friday, 123))
        val result = draft.keepLiveConfirmations(stored)
        assertEquals(newTime.copy(confirmations = mapOf(friday to 123L)), result.reminders.first())
        assertEquals(evening, result.reminders[1])
    }
}
