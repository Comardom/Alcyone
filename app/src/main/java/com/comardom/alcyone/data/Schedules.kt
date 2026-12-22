package com.comardom.alcyone.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.util.UUID
import java.util.Calendar
import java.util.GregorianCalendar
import com.comardom.alcyone.calendar.dateKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOn

// Kind remains readable for records created by the first editor.
internal enum class Kind { Event, Task, Ongoing }
internal enum class Receipt { None, Once, Daily }

// Local calendar keys and minutes since midnight. All-day end dates are inclusive.
internal data class Schedule(
    val id: String = UUID.randomUUID().toString(),
    val title: String = "",
    val kind: Kind = Kind.Event,
    val date: Int,
    val start: Int? = null,
    val endDate: Int = date,
    val end: Int? = null,
    val location: String = "",
    val notes: String = "",
    val daily: Boolean = false,
    val completed: Boolean = false,
    val checks: Set<Int> = emptySet(),
    val body: String = "",
    val icon: ScheduleIcon? = null,
    val completedAt: Long? = null,
    val receiptChoice: Receipt? = null,
    val reminders: List<Reminder> = emptyList(),
) : java.io.Serializable {
    val receipt get() = receiptChoice ?: when {
        kind == Kind.Task -> Receipt.Once
        kind == Kind.Ongoing && daily -> Receipt.Daily
        else -> Receipt.None
    }
    val requiresReceipt get() = receipt != Receipt.None || reminders.any { it.confirm }
    val persistent get() = receipt == Receipt.Daily ||
        (kind == Kind.Ongoing && !daily && receipt == Receipt.None)
    val label get() = title.ifBlank { icon?.label.orEmpty() }
    val canSave get() = label.isNotBlank() && validTime
    val content get() = if (body.isEmpty()) title else "$title\n$body"

    fun edited(content: String): Schedule {
        val text = content.trim().replace("\r\n", "\n")
        return copy(
            title = text.substringBefore('\n').trimEnd(),
            body = text.substringAfter('\n', ""),
            start = start.takeUnless { kind == Kind.Ongoing },
            end = end.takeIf { kind == Kind.Event && start != null },
            endDate = if (kind == Kind.Event && (start == null || end != null)) endDate else date,
            // Preserve completion history when switching away and back to a type.
            daily = kind == Kind.Ongoing && daily,
        )
    }

    val validTime get() = endDate > date || endDate == date && (end ?: 1440) > (start ?: -1)

    val lastDay = when {
        kind != Kind.Event -> date
        end == 0 && endDate > date -> shiftDay(endDate, -1)
        else -> endDate
    }
    fun onDay(day: Int) = day >= date && (persistent || day <= lastDay || reminders.any { it.applies(date, day) })
    fun overdue(today: Int) = receipt == Receipt.Once && !completed && lastDay < today
    fun done(day: Int) = when (receipt) {
        Receipt.Once -> completed
        Receipt.Daily -> day in checks
        Receipt.None -> false
    }

    fun toggle(day: Int, now: Long = System.currentTimeMillis()) = when {
        receipt == Receipt.Once -> copy(completed = !completed, completedAt = if (completed) null else now)
        receipt != Receipt.Daily || day < date -> this
        day in checks -> copy(checks = checks - day)
        else -> copy(checks = checks + day)
    }
}

internal fun daysBetween(first: Int, last: Int): Long {
    // Compare civil dates in UTC to avoid losing a day at a DST transition.
    fun midnight(day: Int) = GregorianCalendar(java.util.TimeZone.getTimeZone("UTC")).apply {
        clear()
        set(day / 10000, day / 100 % 100 - 1, day % 100)
    }.timeInMillis
    return (midnight(last) - midnight(first)) / 86_400_000L
}

internal fun shiftDay(date: Int, delta: Int): Int {
    val cal = GregorianCalendar(date / 10000, date / 100 % 100 - 1, date % 100)
    cal.add(Calendar.DATE, delta)
    return cal.dateKey()
}

// Keep distant entries accessible without materializing years of daily rows.
internal fun timeline(selected: Int, records: List<Schedule>): Map<Int, List<Schedule>> {
    val from = shiftDay(selected, -90)
    val until = shiftDay(selected, 90)
    val dates = sortedSetOf(selected)
    val dated = records.filterNot { it.persistent }
    for (item in dated) {
        dates.add(item.date)
        dates.add(item.lastDay)
        var day = maxOf(item.date, from)
        val last = minOf(item.lastDay, until)
        while (day < last) {
            dates.add(day)
            day = shiftDay(day, 1)
        }
        if (day == last) dates.add(day)
    }
    val rows = dates.associateWith { mutableListOf<Schedule>() }
    for (item in dated) {
        for (day in dates.tailSet(item.date)) {
            if (day > item.lastDay) break
            rows.getValue(day).add(item)
        }
    }
    return rows
}

// The calendar always counts original dates. Only the agenda projects overdue
// items into today, before the seven-day fold and without cloning a record.
internal fun agendaTimeline(selected: Int, today: Int, records: List<Schedule>): Map<Int, List<Schedule>> {
    val history = selected < today
    val rows = sortedMapOf<Int, MutableList<Schedule>>()
    val dated = mutableListOf<Schedule>()
    val overdue = mutableListOf<Schedule>()
    val persistent = mutableListOf<Schedule>()
    for (item in records) {
        when {
            item.persistent -> persistent.add(item)
            item.overdue(today) && !item.onDay(selected) -> overdue.add(item)
            history || item.lastDay >= today -> dated.add(item)
        }
    }
    if (overdue.isNotEmpty()) rows[today] = overdue.sortedBy { it.date }.toMutableList()
    for ((day, items) in timeline(selected, dated)) {
        if (day >= today || history) rows.getOrPut(day) { mutableListOf() }.addAll(items)
    }
    // A standing item is shown once at the selected date, including a past check-in.
    rows.getValue(selected).addAll(persistent.filter { it.onDay(selected) })
    for (item in persistent) {
        if (item.date > selected) rows.getOrPut(item.date) { mutableListOf() }.add(item)
    }
    // Project repeating rules only into the current window and dates that
    // already have content. An overdue single check-in bypasses the week fold.
    val scheduled = records.filter { it.reminders.isNotEmpty() }
    if (scheduled.isNotEmpty()) {
        val dates = rows.keys.toMutableSet()
        for (offset in -7..7) dates.add(shiftDay(selected, offset))
        dates.add(today)
        for (day in dates) {
            if (!history && day < today) continue
            for (item in scheduled) {
                val carried = day == today && selected != item.date && item.outstandingOnce(today)
                if (!carried && item.reminders.none { it.applies(item.date, day) }) continue
                val group = rows.getOrPut(day) { mutableListOf() }
                if (item !in group) group.add(item)
            }
        }
    }
    return rows
}

private val Context.scheduleStore by preferencesDataStore("schedules")
internal class ScheduleRepository(context: Context) {
    private val app = context.applicationContext
    private val store = app.scheduleStore
    private val scheduler = ReminderScheduler(context.applicationContext)
    val records = store.data.map { prefs ->
        prefs.asMap().map { (key, raw) ->
            val o = JSONObject(raw as String)
            Schedule(key.name, o.getString("title"), Kind.valueOf(o.getString("kind")),
                o.getInt("date"), o.optInt("start", -1).takeIf { it >= 0 },
                o.getInt("endDate"), o.optInt("end", -1).takeIf { it >= 0 },
                o.optString("location"), o.optString("notes"), o.optBoolean("daily"),
                o.optBoolean("completed"), o.optString("checks").split(',').mapNotNull { it.toIntOrNull() }.toSet(),
                body = o.optString("body"),
                icon = ScheduleIcon.fromKey(o.optString("icon")),
                completedAt = o.optLong("completedAt", -1L).takeIf { it >= 0 },
                reminders = decodeReminders(o.optJSONArray("reminders")),
                receiptChoice = Receipt.entries.firstOrNull { it.name == o.optString("receipt") },
            )
        }.sortedWith(compareBy({ it.start ?: -1 }, { it.id }))
    }.flowOn(Dispatchers.Default)

    private val clockQueue = ClockQueue(context.applicationContext)

    suspend fun saveRemote(event: Schedule): String = withContext(Dispatchers.IO) {
        reminderLock.withLock {
            val existing = records.first().find { it.id == event.id }
            val item = existing ?: event
            val plan = item.clockPlans().singleOrNull()
            val target = if (plan != null) app.alarmClocks().keys.firstOrNull()
                ?: throw AnalysisError("未找到可接收闹钟的系统时钟") else null
            if (existing == null && !item.reminders.all(scheduler::available))
                throw AnalysisError("请先在手机开启通知与精确闹钟权限")
            if (existing == null) storeItem(item, false)
            try {
                if (plan != null && target != null) {
                    val log = ClockLog(app)
                    val batch = log.load().find { it.plan == plan }
                        ?: ClockBatch(plan, item.label, target, automatic = true).also(log::save)
                    if (!batch.automatic) return@withLock "已保存，自动发送已停，请在手机核对"
                    clockQueue.arm(batch)
                    "已加入系统时钟发送队列，请在手机核对实际创建结果"
                } else {
                    if (existing == null) scheduler.update(null, item)
                    "已保存"
                }
            } catch (_: RuntimeException) {
                "已保存，但提醒调度失败，请在手机核对"
            }
        }
    }

    suspend fun restoreClockQueue() = withContext(Dispatchers.IO) {
        reminderLock.withLock { clockQueue.reconcile(records.first()) }
    }

    suspend fun save(item: Schedule, delete: Boolean, fromEditor: Boolean): Boolean = withContext(Dispatchers.IO) {
        reminderLock.withLock {
            val old = records.first().find { it.id == item.id }
            val merged = if (fromEditor) item.keepLiveConfirmations(old) else item
            storeItem(merged, delete)
            val updated = merged.takeUnless { delete }
            try {
                scheduler.update(old, updated)
                updated == null || updated.reminders.all(scheduler::available)
            } catch (error: RuntimeException) {
                android.util.Log.e("Reminders", "Could not update reminders", error)
                false
            }
        }
    }

    internal suspend fun storeItem(item: Schedule, delete: Boolean) {
        store.edit { prefs ->
            val key = stringPreferencesKey(item.id)
            if (delete) prefs.remove(key) else prefs[key] = JSONObject()
                .put("reminders", encodeReminders(item.reminders))
                .put("icon", item.icon?.key).put("receipt", item.receipt.name)
                .put("completedAt", item.completedAt)
                .put("body", item.body).put("title", item.title).put("kind", item.kind.name).put("date", item.date)
                .put("start", item.start).put("endDate", item.endDate).put("end", item.end)
                .put("location", item.location).put("notes", item.notes).put("daily", item.daily)
                .put("completed", item.completed).put("checks", item.checks.joinToString(",")).toString()
        }
    }
}

internal data class AgendaWeek(val days: List<Int>, val earlier: Int, val later: Int)

internal fun agendaWeek(selected: Int, orderedDays: Collection<Int>): AgendaWeek {
    val first = shiftDay(selected, -7)
    val last = shiftDay(selected, 7)
    val days = orderedDays.toList()
    return AgendaWeek(days, days.count { it < first }, days.count { it > last })
}
