package com.comardom.alcyone.calendar

import com.comardom.alcyone.board.CalendarMonth
import com.comardom.alcyone.board.ComponentConfiguration
import java.util.Calendar
import java.util.GregorianCalendar

internal data class CalendarDay(val key: Int, val number: Int, val inCurrentMonth: Boolean, val label: String)

internal data class CalendarGrid(val month: CalendarMonth, val todayKey: Int, val weeks: List<List<CalendarDay>>) {
    val rowCount get() = weeks.size + 2 // Month title and weekdays each occupy one full row.

    private fun containsDate(key: Int): Boolean =
        weeks.any { week -> week.any { it.key == key } }

    fun selectedDate(requested: Int?): Int {
        if (requested != null && containsDate(requested)) return requested
        return if (weeks.any { week -> week.any { it.key == todayKey && it.inCurrentMonth } }) todayKey
        else month.key * 100 + 1
    }

    /** Preserve the highlighted date if the new grid still contains it, including adjacent-month cells. */
    fun selectionFor(target: CalendarGrid, requested: Int?): Int {
        val selected = selectedDate(requested)
        if (target.containsDate(selected)) return selected
        return if (target.month.key > month.key) target.weeks.first().first().key
        else target.weeks.last().last().key
    }
}

internal fun Calendar.dateKey(): Int =
    get(Calendar.YEAR) * 10000 + (get(Calendar.MONTH) + 1) * 100 + get(Calendar.DAY_OF_MONTH)

/** Shared calendar data; per-widget month and selection are supplied by the instance. */
internal class CalendarDataSource(now: Calendar = GregorianCalendar()) {
    val currentMonth = CalendarMonth.today(now)
    val todayKey = now.dateKey()
    private val timeZoneId = now.timeZone.id
    private val cache = mutableMapOf<CalendarMonth, CalendarGrid>()

    fun refreshed(now: Calendar): CalendarDataSource =
        if (todayKey == now.dateKey() && timeZoneId == now.timeZone.id) this else CalendarDataSource(now)

    fun returnToToday(config: ComponentConfiguration.Calendar): ComponentConfiguration.Calendar =
        config.copy(month = null, selectedDate = todayKey)

    fun reconcileFollowingMonth(config: ComponentConfiguration.Calendar): ComponentConfiguration.Calendar =
        if (config.month == null && config.selectedDate != null) {
            config.copy(selectedDate = grid(null).selectedDate(config.selectedDate))
        } else config

    fun changeMonth(config: ComponentConfiguration.Calendar, month: CalendarMonth?): ComponentConfiguration.Calendar =
        config.copy(
            month = month,
            selectedDate = grid(config.month).selectionFor(grid(month), config.selectedDate),
        )

    fun grid(month: CalendarMonth?): CalendarGrid {
        val requested = month ?: currentMonth
        return cache.getOrPut(requested) {
            val date = GregorianCalendar(requested.year, requested.month - 1, 1)
            val leadingDays = date.get(Calendar.DAY_OF_WEEK) - Calendar.SUNDAY
            val daysInMonth = date.getActualMaximum(Calendar.DAY_OF_MONTH)
            val weekCount = (leadingDays + daysInMonth + 6) / 7
            date.add(Calendar.DAY_OF_MONTH, -leadingDays)
            val weeks = List(weekCount * 7) {
                val day = date.get(Calendar.DAY_OF_MONTH)
                CalendarDay(
                    date.dateKey(),
                    day,
                    date.get(Calendar.YEAR) == requested.year && date.get(Calendar.MONTH) + 1 == requested.month,
                    "${date.get(Calendar.YEAR)}年${date.get(Calendar.MONTH) + 1}月${day}日",
                ).also { date.add(Calendar.DAY_OF_MONTH, 1) }
            }.chunked(7)
            CalendarGrid(requested, todayKey, weeks)
        }
    }
}
