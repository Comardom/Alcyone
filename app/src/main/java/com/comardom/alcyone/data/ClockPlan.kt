package com.comardom.alcyone.data

import com.comardom.alcyone.calendar.dateKey
import java.util.Calendar
import java.util.GregorianCalendar
import java.util.UUID

internal enum class ClockTiming { Ready, Later, Passed }

// The public Clock intent supports a wall time and optional weekdays, but no date.
internal data class ClockPlan(
    val scheduleId: String, val ruleId: String, val date: Int, val minute: Int,
    val weekdays: Int, val interval: Int, val count: Int,
) {
    val key get() = listOf(scheduleId, ruleId, date, minute, weekdays, interval, count).joinToString("/")
    fun time(index: Int) = (minute + interval * index) % 1440
    fun dateOffset(index: Int) = (minute + interval * index) / 1440

    // Reminder bit zero is Monday. Calendar.SUNDAY is 1, and the day advances
    // for every ring after midnight, even over Sunday -> Monday.
    fun days(index: Int) = (0..6).filter { weekdays and (1 shl it) != 0 }
        .map { (it + 1 + dateOffset(index)) % 7 + Calendar.SUNDAY }

    fun timing(index: Int, now: Calendar): ClockTiming {
        require(index in 0 until count)
        val today = now.dateKey()
        val current = now[Calendar.HOUR_OF_DAY] * 60 + now[Calendar.MINUTE]
        val target = time(index)
        val first = if (dateOffset(index) == 0) date else shiftDay(date, 1)
        if (weekdays == 0) {
            if (first < today || first == today && target <= current) return ClockTiming.Passed
            val next = if (target > current) today else shiftDay(today, 1)
            return if (first == next && target != current) ClockTiming.Ready else ClockTiming.Later
        }
        // Check the earliest actual repeat, including the previous evening's
        // spill into this morning. Never implicitly start a future rule early.
        val offset = days(index).minOf { day ->
            val delta = (day - now[Calendar.DAY_OF_WEEK] + 7) % 7
            if (delta == 0 && target < current) 7 else delta
        }
        return if (shiftDay(today, offset) < first) ClockTiming.Later else ClockTiming.Ready
    }
}

internal fun Schedule.clockPlans() = reminders.mapNotNull { rule ->
    val alarm = rule.alarm ?: return@mapNotNull null
    val minute = rule.minute ?: return@mapNotNull null
    if (!rule.systemClock || !rule.enabled) return@mapNotNull null
    ClockPlan(id, rule.id, date, minute, rule.weekdays, alarm.interval,
        alarm.ringCount(minute, rule.confirm && !rule.once))
}

// A dispatch log records requests only. A successful startActivity gives no receipt.
internal data class ClockBatch(
    val plan: ClockPlan, val title: String, val target: String,
    val token: String = UUID.randomUUID().toString().take(8),
    val sent: Set<Int> = emptySet(), val dismissed: Set<Int> = emptySet(),
    val automatic: Boolean = false,
    val checkedAt: Long = 0, val matched: Boolean = false, val failed: Boolean = false,
) {
    fun tag(index: Int) = "ALC$token-${(index + 1).toString().padStart(4, '0')}"
    fun label(index: Int) = "${tag(index)} ${title.take(40)}"
    fun pending(dismiss: Boolean, now: Calendar = GregorianCalendar()): List<Int> {
        if (dismiss) return (sent - dismissed).sorted()
        if (dismissed.isNotEmpty()) return emptyList()
        return (0 until plan.count).filter { it !in sent && plan.timing(it, now) != ClockTiming.Passed }
    }

    fun dispatched(index: Int, dismiss: Boolean): ClockBatch {
        require(index in 0 until plan.count)
        return if (dismiss) {
            require(index in sent)
            copy(dismissed = dismissed + index)
        } else {
            require(dismissed.isEmpty())
            copy(sent = sent + index)
        }
    }
}

// Wait until the previous candidate minute is entirely past. Work in local
// calendar days so a change of UTC offset does not shift the intended date.
internal fun ClockPlan.windowStart(index: Int, now: Calendar): Long {
    val day = (now.clone() as Calendar).apply {
        clear()
        set(date / 10000, date / 100 % 100 - 1, date % 100, 12, 0)
        add(Calendar.DATE, dateOffset(index) - 1)
        val allowed = days(index)
        if (allowed.isNotEmpty()) {
            while (get(Calendar.DAY_OF_WEEK) !in allowed) add(Calendar.DATE, -1)
        }
        set(Calendar.HOUR_OF_DAY, time(index) / 60)
        set(Calendar.MINUTE, time(index) % 60)
        add(Calendar.MINUTE, 1)
    }
    return day.timeInMillis
}

internal fun ClockBatch.nextTransfer(now: Calendar): Pair<Int, Long>? {
    if (!automatic || dismissed.isNotEmpty()) return null
    return (0 until plan.count).asSequence().filterNot { it in sent }.mapNotNull { index ->
        when (plan.timing(index, now)) {
            ClockTiming.Passed -> null
            ClockTiming.Ready -> index to now.timeInMillis
            ClockTiming.Later -> index to maxOf(now.timeInMillis + 1000, plan.windowStart(index, now))
        }
    }.minByOrNull { it.second }
}

internal fun ClockBatch.nextCheck(now: Long): Long? {
    if (!automatic || sent.isEmpty() || dismissed.isNotEmpty()) return null
    val rule = Reminder(id = plan.ruleId, minute = plan.minute, weekdays = plan.weekdays,
        confirm = false, alarm = AlarmSeries(plan.interval, plan.count))
    var after = maxOf(now, checkedAt)
    repeat(plan.count) {
        val event = rule.next(plan.date, after) ?: return null
        if (event.number - 1 in sent) return event.at
        after = event.at
    }
    return null
}

// DISMISS permanently disables only a one-shot alarm. Never search by time
// or include another schedule's batch, even if its title and time match.
internal fun ClockBatch.autoDismissIndices(deletedId: String): List<Int> =
    if (plan.scheduleId == deletedId && plan.weekdays == 0 && target.isNotBlank() && !automatic)
        pending(true) else emptyList()
