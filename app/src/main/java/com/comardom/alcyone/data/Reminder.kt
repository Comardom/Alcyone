package com.comardom.alcyone.data

import com.comardom.alcyone.calendar.dateKey
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar
import java.util.GregorianCalendar
import java.util.TimeZone
import java.util.UUID

// Monday is bit zero. No weekdays means a single occurrence on the schedule date.
// A null time keeps a check-in on the timeline without scheduling a notification.
internal const val EVERY_DAY = 127
internal const val WEEKEND = 96
internal const val WORKDAYS = 31

internal data class Reminder(
    val id: String = UUID.randomUUID().toString(),
    val minute: Int? = null,
    val weekdays: Int = 0,
    val confirm: Boolean = true,
    val confirmations: Map<Int, Long> = emptyMap(),
    val alarm: AlarmSeries? = null,
    val stoppedDay: Int? = null,
    val enabled: Boolean = true,
    val systemClock: Boolean = false,
    val backupRing: Boolean = false,
) : java.io.Serializable {
    val once get() = weekdays == 0
    fun applies(start: Int, day: Int): Boolean {
        if (day < start) return false
        if (once) return day == start
        if (weekdays == EVERY_DAY) return true
        val date = GregorianCalendar(day / 10000, day / 100 % 100 - 1, day % 100)
        val index = (date.get(Calendar.DAY_OF_WEEK) + 5) % 7
        return weekdays and (1 shl index) != 0
    }

    fun toggle(day: Int, now: Long): Reminder = when {
        !confirm -> this
        day in confirmations -> copy(confirmations = confirmations - day)
        else -> copy(confirmations = confirmations + (day to now))
    }

    fun next(start: Int, after: Long, zone: TimeZone = TimeZone.getDefault()): Occurrence? {
        val time = minute ?: return null
        if (!enabled) return null
        val cal = GregorianCalendar(zone).apply { timeInMillis = after }
        // A round can span midnight. Its date and confirmation always belong to the first ring.
        if (alarm?.crossesMidnight(time) == true) cal.add(Calendar.DATE, -1)
        if (cal.dateKey() < start) cal.set(start / 10000, start / 100 % 100 - 1, start % 100)
        if (once && cal.dateKey() > start) return null
        val searchDays = if (once) 1 else 16 + confirmations.keys.count { it >= cal.dateKey() } * 7
        repeat(searchDays) {
            val day = cal.dateKey()
            if (applies(start, day) && day != stoppedDay && (!confirm || day !in confirmations)) {
                val count = alarm?.ringCount(time, truncateAtMidnight = confirm && !once) ?: 1
                val interval = alarm?.interval ?: 0
                for (index in 0 until count) {
                    val total = time + index * interval
                    val ring = (cal.clone() as GregorianCalendar).apply {
                        if (total >= 1440) add(Calendar.DATE, 1)
                        set(Calendar.HOUR_OF_DAY, total / 60 % 24)
                        set(Calendar.MINUTE, total % 60)
                        set(Calendar.SECOND, 0)
                        set(Calendar.MILLISECOND, 0)
                    }
                    // Skip a wall-clock minute omitted by a daylight-saving transition.
                    if (ring.get(Calendar.HOUR_OF_DAY) != total / 60 % 24) continue
                    if (ring.timeInMillis > after) return Occurrence(day, ring.timeInMillis, index + 1, count)
                }
            }
            cal.add(Calendar.DATE, 1)
        }
        return null
    }
}

internal data class Occurrence(val date: Int, val at: Long, val number: Int = 1, val count: Int = 1)

internal data class AlarmSeries(val interval: Int = 5, val count: Int = 3) : java.io.Serializable {
    init {
        require(interval in 1..1439 && count in 1..1440 && (count - 1) * interval < 1440)
    }

    fun crossesMidnight(first: Int) = first + interval * (count - 1) >= 1440

    fun ringCount(first: Int, truncateAtMidnight: Boolean) =
        if (truncateAtMidnight) minOf(count, (1439 - first) / interval + 1) else count

    companion object {
        fun until(first: Int, last: Int, interval: Int): AlarmSeries {
            val span = (last - first + 1440) % 1440
            return AlarmSeries(interval, 1 + span / interval)
        }
    }
}

internal fun Schedule.forEditor(): Schedule {
    if (receipt == Receipt.None || reminders.isNotEmpty()) return this
    val previous = when (receipt) {
        Receipt.Once -> Reminder(confirmations = if (completed) mapOf(date to (completedAt ?: 0L)) else emptyMap())
        Receipt.Daily -> Reminder(weekdays = EVERY_DAY, confirmations = checks.associateWith { 0L })
        Receipt.None -> return this
    }
    return copy(receiptChoice = Receipt.None, reminders = listOf(previous))
}

internal fun Schedule.withReminder(rule: Reminder): Schedule =
    copy(reminders = if (reminders.any { it.id == rule.id }) reminders.map { if (it.id == rule.id) rule else it }
        else reminders + rule)

internal fun Schedule.outstandingOnce(today: Int) = date < today &&
    reminders.any { it.once && it.confirm && date !in it.confirmations }

internal fun Schedule.rulesFor(day: Int, today: Int, selected: Int): List<Reminder> =
    reminders.filter { rule ->
        val carry = selected != date && date < today && rule.once && rule.confirm && date !in rule.confirmations
        if (carry) day == today else rule.applies(date, day)
    }.sortedBy { it.minute ?: -1 }

internal fun encodeReminders(rules: List<Reminder>): JSONArray = JSONArray().apply {
    for (rule in rules) {
        val checks = JSONObject()
        rule.confirmations.forEach { (date, timestamp) -> checks.put(date.toString(), timestamp) }
        put(JSONObject().put("id", rule.id).put("minute", rule.minute)
            .put("interval", rule.alarm?.interval).put("rings", rule.alarm?.count)
            .put("backupRing", rule.backupRing).put("systemClock", rule.systemClock).put("stopped", rule.stoppedDay).put("enabled", rule.enabled)
            .put("days", rule.weekdays).put("confirm", rule.confirm).put("checks", checks))
    }
}

internal fun decodeReminders(array: JSONArray?): List<Reminder> = List(array?.length() ?: 0) { index ->
    val rule = requireNotNull(array).getJSONObject(index)
    val checks = rule.getJSONObject("checks")
    Reminder(rule.getString("id"), rule.optInt("minute", -1).takeIf { it in 0..1439 },
        rule.getInt("days"), rule.getBoolean("confirm"),
        checks.keys().asSequence().associate { it.toInt() to checks.getLong(it) },
        alarm = if (rule.has("interval")) AlarmSeries(rule.getInt("interval"), rule.getInt("rings")) else null,
        stoppedDay = rule.optInt("stopped").takeIf { it > 0 },
        enabled = rule.optBoolean("enabled", true),
        backupRing = rule.optBoolean("backupRing", false),
        systemClock = rule.has("interval") && rule.optBoolean("systemClock", false),
    )
}

// Saving the full-screen editor must not undo a confirmation made in the
// notification shade while the draft was open. Explicit timeline toggles bypass this merge.
internal fun Schedule.keepLiveConfirmations(stored: Schedule?): Schedule {
    if (stored == null || stored.reminders.isEmpty()) return this
    val existing = stored.reminders.associateBy { it.id }
    return copy(reminders = reminders.map { rule ->
        val live = existing[rule.id] ?: return@map rule
        val sameRound = date == stored.date && rule.minute == live.minute &&
            rule.weekdays == live.weekdays && rule.alarm == live.alarm && rule.systemClock == live.systemClock
        rule.copy(confirmations = live.confirmations, stoppedDay = if (sameRound) live.stoppedDay else null)
    })
}

internal data class AgendaEntry(val item: Schedule, val reminder: Reminder?)

internal fun agendaEntries(
    selected: Int, today: Int, records: List<Schedule>, confirmationsOnly: Boolean,
): Map<Int, List<AgendaEntry>> {
    return agendaTimeline(selected, today, records).mapValues { (day, items) ->
        items.flatMap { item ->
            val rules = item.rulesFor(day, today, selected)
            when {
                rules.isNotEmpty() -> rules.map { AgendaEntry(item, it) }
                day == item.date && day != selected && item.outstandingOnce(today) -> emptyList()
                else -> listOf(AgendaEntry(item, null))
            }
        }.filter { (item, rule) ->
            !confirmationsOnly || (rule?.confirm ?: (item.receipt != Receipt.None))
        }.sortedBy { (item, rule) -> rule?.minute ?: item.start ?: -1 }
    }.filter { (date, rows) -> date == selected || rows.isNotEmpty() }
}

// One group per date. Keep all reminder rows of a selected record together.
internal fun detachedAgenda(anchor: Int, today: Int, records: List<Schedule>, confirmationsOnly: Boolean):
    Map<Int, List<AgendaEntry>> {
    val candidates = records.mapNotNull { item ->
        val day = when {
            anchor == today && (item.overdue(today) || item.outstandingOnce(today)) -> today
            item.onDay(anchor) -> anchor
            else -> item.date
        }
        val rules = item.rulesFor(day, today, day)
        val rows = if (rules.isEmpty()) listOf(AgendaEntry(item, null)) else rules.map { AgendaEntry(item, it) }
        val visible = rows.filter { !confirmationsOnly || (it.reminder?.confirm ?: (item.receipt != Receipt.None)) }
        if (visible.isEmpty()) null else Triple(day, kotlin.math.abs(daysBetween(anchor, day)), visible)
    }
    return candidates.sortedWith(compareBy({ it.second }, { -it.first }, { it.third.first().reminder?.minute ?: it.third.first().item.start ?: -1 }))
        .take(20).groupBy { it.first }.toSortedMap().mapValues { (_, group) ->
            group.flatMap { it.third }.sortedBy { it.reminder?.minute ?: it.item.start ?: -1 }
        }
}
