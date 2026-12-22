package com.comardom.alcyone.data

import org.junit.Assert.*
import org.junit.Test

class AgendaHistoryTest {
    private val today = 20261220
    private val shopping = Schedule(date = 20261218, icon = ScheduleIcon.Shopping, receiptChoice = Receipt.Once)

    @Test fun iconOrTextIsEnoughAndTheLabelDoesNotBecomeContent() {
        assertTrue(shopping.canSave)
        assertEquals("购物", shopping.label)
        assertEquals("", shopping.content)
        assertTrue(shopping.copy(icon = null).edited("纯文字").canSave)
        assertFalse(shopping.copy(icon = null).edited(" \n ").canSave)
        val combined = shopping.edited("买洗衣液\n无香型")
        assertEquals("买洗衣液", combined.label)
        assertEquals(ScheduleIcon.Shopping, combined.icon)
        assertEquals("无香型", combined.body)
        for (icon in ScheduleIcon.entries) assertEquals(icon, ScheduleIcon.fromKey(icon.key))
    }

    @Test fun originalAndTodayShareOneRecordAndOneReceipt() {
        val rows = agendaTimeline(today, today, listOf(shopping))
        assertSame(shopping, rows.getValue(today).single())
        assertFalse(shopping.onDay(today))
        assertTrue(shopping.onDay(shopping.date))
        val original = agendaTimeline(shopping.date, today, listOf(shopping))
        assertEquals(listOf(shopping), original.values.flatten())
        assertEquals(listOf(shopping), original[shopping.date])
        val completed = shopping.toggle(today, 1234L)
        assertEquals(shopping.id, completed.id)
        assertEquals(shopping.date, completed.date)
        assertEquals(1234L, completed.completedAt)
        assertTrue(agendaTimeline(today, today, listOf(completed)).getValue(today).isEmpty())
        assertTrue(agendaTimeline(shopping.date, today, listOf(completed))
            .getValue(shopping.date).single().done(shopping.date))
        assertEquals(shopping, completed.toggle(shopping.date))
    }

    @Test fun oldOverdueItemsSurviveFoldingAndDoNotDuplicateInPastViews() {
        val old = shopping.copy(date = 20260101, endDate = 20260101)
        val rows = agendaTimeline(today, today, listOf(old))
        assertEquals(listOf(today), rows.keys.toList())
        assertEquals(listOf(old), rows[today])
        val history = agendaTimeline(20260102, today, listOf(old))
        assertEquals(listOf(old), history.values.flatten())
        assertEquals(2L, daysBetween(20240228, 20240301))
        assertEquals(1L, daysBetween(20261231, 20270101))
    }

    @Test fun historyAutomaticallyHidesButRemainsOnItsOwnDay() {
        val past = Schedule(date = 20261219, title = "生日")
        val done = shopping.toggle(today)
        val future = Schedule(date = 20261221, title = "出发")
        val records = listOf(past, done, future)
        assertEquals(listOf(future), agendaTimeline(today, today, records).values.flatten())
        assertEquals(listOf(past), agendaTimeline(past.date, today, records)[past.date])
        assertEquals(listOf(done), agendaTimeline(shopping.date, today, records)[shopping.date])
    }

    @Test fun sameDayCompletionRemainsUntilTomorrow() {
        val done = Schedule(date = today, kind = Kind.Task, title = "提交作业").toggle(today)
        assertEquals(listOf(done), agendaTimeline(today, today, listOf(done))[today])
        assertTrue(agendaTimeline(20261221, 20261221, listOf(done)).values.flatten().isEmpty())
    }

    @Test fun legacySpansRemainVisibleThroughTheirLastActiveDay() {
        val event = Schedule(date = 20261217, title = "会议", start = 540, endDate = 20261221, end = 0)
        assertEquals(Receipt.None, event.receipt)
        assertEquals(listOf(event), agendaTimeline(today, today, listOf(event))[today])
        assertTrue(agendaTimeline(20261221, 20261221, listOf(event)).values.flatten().isEmpty())
        assertEquals(event, event.edited(event.content))
    }

    @Test fun legacyDailyChecksNeverBecomeOverdueOrLoseHistory() {
        val daily = Schedule(date = 20261201, kind = Kind.Ongoing, daily = true, checks = setOf(20261218))
        val standing = daily.copy(daily = false, checks = emptySet())
        val records = listOf(daily, standing)
        assertEquals(Receipt.Daily, daily.receipt)
        assertEquals(Receipt.None, standing.receipt)
        assertEquals(records, agendaTimeline(today, today, records)[today])
        assertFalse(daily.done(today))
        assertFalse(daily.overdue(today))
        assertTrue(agendaTimeline(20261218, today, records).getValue(20261218).first().done(20261218))
        assertEquals(Receipt.Once, shopping.copy(kind = Kind.Task, receiptChoice = null).receipt)
    }

    @Test fun newDailyReceiptsAreIndependentOfLegacyKinds() {
        val daily = Schedule(date = 20261219, icon = ScheduleIcon.Study, receiptChoice = Receipt.Daily)
        val checked = daily.toggle(today)
        assertTrue(checked.done(today))
        assertFalse(checked.done(20261221))
        assertEquals(setOf(today), checked.edited("阅读").checks)
        assertEquals(listOf(checked), agendaTimeline(20261221, 20261221, listOf(checked))[20261221])
    }
}
