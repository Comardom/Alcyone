package com.comardom.alcyone.board

import com.comardom.alcyone.calendar.CalendarDataSource
import java.util.Calendar
import java.util.GregorianCalendar
import kotlin.math.roundToLong

internal data class CalendarMonth(val year: Int, val month: Int) {
    init {
        require(year in 1..9999 && month in 1..12)
    }

    val key: Int get() = year * 100 + month

    fun plusMonths(delta: Int): CalendarMonth {
        val index = ((year - 1) * 12L + month - 1 + delta).coerceIn(0, 9999 * 12L - 1)
        return CalendarMonth((index / 12).toInt() + 1, (index % 12).toInt() + 1)
    }

    companion object {
        fun fromKey(key: Int?): CalendarMonth? {
            val year = key?.div(100) ?: return null
            val month = key % 100
            return if (year in 1..9999 && month in 1..12) CalendarMonth(year, month) else null
        }

        fun today(now: Calendar = GregorianCalendar()): CalendarMonth =
            CalendarMonth(now.get(Calendar.YEAR), now.get(Calendar.MONTH) + 1)
    }
}

internal enum class ComponentType { Calendar, Agenda, Timetable, Assistant }

internal sealed interface ComponentConfiguration {
    val type: ComponentType

    data object Assistant : ComponentConfiguration {
        override val type = ComponentType.Assistant
    }

    data class Timetable(val hideEmpty: Boolean = false, val week: Int? = null, val termStart: Int? = null) : ComponentConfiguration {
        override val type = ComponentType.Timetable
    }

    data class Agenda(
        val calendarId: String?,
        val date: Int? = null,
        val tasksOnly: Boolean = false,
    ) : ComponentConfiguration {
        override val type = ComponentType.Agenda
    }

    data class Calendar(
        // Null follows the current month. Selection belongs to this instance.
        val month: CalendarMonth? = null,
        val selectedDate: Int? = null,
    ) : ComponentConfiguration {
        override val type = ComponentType.Calendar
    }
}

internal data class BoardComponent(
    val id: String,
    val title: String,
    val hidden: Boolean = false,
    val configuration: ComponentConfiguration = ComponentConfiguration.Calendar(),
) {
    val type get() = configuration.type
}

internal fun defaultCalendar(selectedDate: Int? = null) = BoardComponent(
    id = "calendar",
    title = "月历",
    configuration = ComponentConfiguration.Calendar(selectedDate = selectedDate),
)

internal fun defaultComponents(selectedDate: Int? = null): List<BoardComponent> {
    val calendar = defaultCalendar(selectedDate)
    return listOf(calendar, BoardComponent("agenda", "日程",
        configuration = ComponentConfiguration.Agenda(calendar.id)))
}

/** Find a vacant grid-aligned rectangle near the desired location. */
internal fun nearestVacant(
    rect: GridRect,
    occupied: Collection<GridRect>,
    desired: WorldPoint = WorldPoint(rect.x.toDouble(), rect.y.toDouble()),
): GridRect {
    if (occupied.none(rect::overlaps)) return rect
    val xs = (listOf(rect.x) + occupied.flatMap { listOf(it.x - rect.width, it.right) }).distinct()
    val ys = (listOf(rect.y) + occupied.flatMap { listOf(it.y - rect.height, it.bottom) }).distinct()
    var best: GridRect? = null
    var bestDistance = Double.POSITIVE_INFINITY
    for (x in xs) {
        for (y in ys) {
            val dx = x.toDouble() - desired.x
            val dy = y.toDouble() - desired.y
            val distance = dx * dx + dy * dy
            if (distance >= bestDistance) continue
            val candidate = rect.copy(x = x, y = y)
            if (occupied.none(candidate::overlaps)) {
                best = candidate
                bestDistance = distance
            }
        }
    }
    return best ?: rect.copy(y = occupied.maxOf { it.bottom })
}

internal fun centeredRect(center: WorldPoint, width: Int, height: Int) = GridRect(
    (center.x - width / 2.0).roundToLong(),
    (center.y - height / 2.0).roundToLong(),
    width,
    height,
)


internal fun ComponentConfiguration.Agenda.selectedDay(
    components: List<BoardComponent>, source: CalendarDataSource,
): Int {
    val calendar = components.find { it.id == calendarId }?.configuration as? ComponentConfiguration.Calendar
        ?: return date ?: source.todayKey
    return source.grid(calendar.month).selectedDate(calendar.selectedDate)
}

internal fun BoardSnapshot.withoutComponent(id: String, source: CalendarDataSource = CalendarDataSource()): BoardSnapshot = copy(
    components = components.filterNot { it.id == id }.map { card ->
        val agenda = card.configuration as? ComponentConfiguration.Agenda
        if (agenda?.calendarId == id) card.copy(configuration = agenda.copy(
            calendarId = null, date = agenda.selectedDay(components, source),
        )) else card
    },
    free = free.copy(layout = free.layout - id),
    panorama = panorama.copy(
        order = panorama.order.filterNot { it == id },
        currentId = panorama.currentId?.takeUnless { it == id },
        scrollOffsets = panorama.scrollOffsets - id,
    ),
)
