package com.comardom.alcyone.data

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.google.gson.Gson
import com.google.gson.annotations.SerializedName
import com.comardom.alcyone.calendar.dateKey
import java.util.Calendar
import java.util.GregorianCalendar
import java.util.UUID

internal fun monday(date: Int): Int {
    val day = GregorianCalendar(date / 10000, date / 100 % 100 - 1, date % 100)[Calendar.DAY_OF_WEEK]
    return shiftDay(date, -((day + 5) % 7))
}

internal data class Period(@SerializedName("start") val start: Int, @SerializedName("end") val end: Int)

internal data class Lesson(
    @SerializedName("day") val day: Int,
    @SerializedName("first") val first: Int,
    @SerializedName("last") val last: Int = first,
    @SerializedName("name") val name: String = "",
    @SerializedName("room") val room: String = "",
    @SerializedName("teacher") val teacher: String = "",
    @SerializedName("from") val from: Int = 1,
    @SerializedName("until") val until: Int = 20,
    @SerializedName("parity") val parity: Int = 0,
    @SerializedName("color") val color: Int = 0,
    @SerializedName("id") val id: String = UUID.randomUUID().toString(),
) {
    fun occurs(week: Int) = week in from..until && (parity == 0 || parity == if (week % 2 == 1) 1 else 2)
    fun overlaps(other: Lesson) = id != other.id && day == other.day &&
        first <= other.last && other.first <= last && (from..until).any { occurs(it) && other.occurs(it) }
}

/** A dated modification to one occurrence, or a standalone extra class. */
internal data class CourseChange(
    @SerializedName("id") val id: String = UUID.randomUUID().toString(),
    @SerializedName("source_id") val sourceId: String? = null,
    @SerializedName("source_date") val sourceDate: Int? = null,
    @SerializedName("date") val date: Int,
    @SerializedName("lesson") val lesson: Lesson? = null,
)
internal data class SchoolHoliday(
    @SerializedName("name") val name: String,
    @SerializedName("from") val from: Int,
    @SerializedName("until") val until: Int = from,
)
internal data class ActualLesson(val date: Int, val lesson: Lesson, val change: CourseChange? = null)

internal data class Timetable(
    @SerializedName("start") val start: Int,
    @SerializedName("weeks") val weeks: Int = 20,
    @SerializedName("periods") val periods: List<Period> = listOf(
        480,535,600,655,710,840,895,960,1015,1080,1140,1195,1250
    ).map { Period(it, it + 45) },
    @SerializedName("lessons") val lessons: List<Lesson> = emptyList(),
    @SerializedName("changes") val changes: List<CourseChange>? = null,
    @SerializedName("holidays") val holidays: List<SchoolHoliday>? = null,
) {
    fun cleared() = copy(lessons = emptyList(), changes = null, holidays = null)
    fun week(today: Int) = (daysBetween(start, monday(today)) / 7).toInt() + 1
    fun draft(day: Int, period: Int, week: Int): Lesson {
        val base = Lesson(day, period, until = weeks)
        if (lessons.none(base::overlaps)) return base
        val alternate = base.copy(parity = if (week % 2 == 1) 1 else 2)
        if (lessons.none(alternate::overlaps)) return alternate
        return base.copy(from = week, until = week)
    }

    fun holiday(date: Int) = holidays.orEmpty().filter { date in it.from..it.until }
    fun date(week: Int, day: Int) = shiftDay(start, (week - 1) * 7 + day - 1)
    fun inTerm(date: Int) = date in start..this.date(weeks, 7)
    fun actual(week: Int, day: Int): List<ActualLesson> {
        val date = date(week, day)
        val overrides = changes.orEmpty()
        val original = if (holiday(date).isNotEmpty()) emptyList() else lessons.filter { lesson ->
            lesson.day == day && lesson.occurs(week) &&
                overrides.none { it.sourceId == lesson.id && it.sourceDate == date }
        }.map { ActualLesson(date, it) }
        return (original + overrides.filter { it.date == date }.mapNotNull { change ->
            change.lesson?.let { ActualLesson(date, it, change) }
        }).sortedBy { it.lesson.first }
    }
    fun visibleDays(week: Int, hide: Boolean): List<Int> {
        val all = (1..7).toList()
        return if (!hide) all else all.filter { day ->
            actual(week, day).isNotEmpty() || holiday(date(week, day)).isNotEmpty()
        }.ifEmpty { all }
    }

    fun withChange(change: CourseChange) = copy(changes = changes.orEmpty().filterNot {
        it.id == change.id || (change.sourceId != null && it.sourceId == change.sourceId && it.sourceDate == change.sourceDate)
    } + change)

    fun changesValid(): Boolean {
        if (holidays.orEmpty().any { it.name.isBlank() || it.from > it.until || !inTerm(it.from) || !inTerm(it.until) }) return false
        for (change in changes.orEmpty()) {
            if (!inTerm(change.date)) return false
            if (change.sourceId != null) {
                val source = lessons.find { it.id == change.sourceId } ?: return false
                val date = change.sourceDate ?: return false
                if (!inTerm(date) || !source.occurs(week(date)) || this.date(week(date), source.day) != date) return false
            } else if (change.lesson == null || change.sourceDate != null) return false
            val lesson = change.lesson
            if (lesson != null && (lesson.name.isBlank() || lesson.first !in 1..lesson.last ||
                lesson.last > periods.size || lesson.color !in 0..7)) return false
        }
        if (changes.isNullOrEmpty()) return true
        return (1..weeks).all { week -> (1..7).all { day ->
            actual(week, day).zipWithNext().all { (a, b) -> a.lesson.last < b.lesson.first }
        } }
    }
    val rows get() = 2 + (periods.size * 2 + 2) / 3
    fun valid() = weeks in 1..52 && periods.size in 1..24 &&
        periods.all { it.start in 0 until it.end && it.end < 1440 } &&
        periods.zipWithNext().all { (a,b) -> a.end <= b.start } &&
        lessons.all { it.first in 1..it.last && it.last <= periods.size && it.from in 1..it.until &&
            it.until <= weeks && it.day in 1..7 && it.parity in 0..2 && it.color in 0..7 &&
            it.name.isNotBlank() && (it.from..it.until).any(it::occurs) && lessons.none(it::overlaps) } && changesValid()
}

internal fun List<Timetable>.forDate(day: Int): Timetable? =
    lastOrNull { it.start <= day } ?: firstOrNull()

internal fun List<Timetable>.overlapsTerm(value: Timetable, previous: Int = value.start) =
    any { it.start != previous && it.start <= value.date(value.weeks, 7) && value.start <= it.date(it.weeks, 7) }

internal fun List<Timetable>.upsertTerm(value: Timetable, previous: Int = value.start): List<Timetable> {
    if (!value.valid()) throw AnalysisError("时间冲突或超出学期、节次范围，已保留原课表")
    if (overlapsTerm(value, previous)) throw AnalysisError("与其他学期日期重叠，请核对第一周周一和总周数")
    return (filterNot { it.start == previous } + value).sortedBy { it.start }
}

internal fun decodeTerms(json: String?, legacy: String?): List<Timetable> {
    val gson = Gson()
    val values = when {
        json != null -> gson.fromJson(json, Array<Timetable>::class.java).toList()
        legacy != null -> listOf(gson.fromJson(legacy, Timetable::class.java))
        else -> emptyList()
    }
    require(values.all { it.valid() })
    return values.sortedBy { it.start }
}

internal class TimetableStore(private val context: Context, today: Int) {
    private val prefs = context.getSharedPreferences("timetable", Context.MODE_PRIVATE)
    private val gson = Gson()
    private val empty = Timetable(monday(today))
    var terms by mutableStateOf(readAll(context))
        private set
    fun selected(start: Int?, day: Int = GregorianCalendar().dateKey()): Timetable =
        terms.find { it.start == start } ?: terms.forDate(day) ?: empty

    fun target(start: Int?, date: Int? = null): Timetable {
        if (start != null) return terms.find { it.start == start } ?: throw AnalysisError("未找到学期 $start")
        if (date != null) return terms.find { it.inTerm(date) } ?: throw AnalysisError("日期不在已保存的学期内")
        return selected(null)
    }

    fun save(value: Timetable, previous: Int = value.start) {
        val updated = terms.upsertTerm(value, previous)
        prefs.edit().putString("terms", gson.toJson(updated)).remove("term").apply()
        terms = updated
        CourseReceiptScheduler(context).schedule()
    }

    fun applyRemote(id: String, transform: () -> Timetable): String {
        if (prefs.getString("last_import", null) == id && prefs.getString("write_failed", null) != id)
            return "已同步"
        val value = transform()
        val updated = terms.upsertTerm(value)
        if (!prefs.edit().putString("terms", gson.toJson(updated)).remove("term").putString("last_import", id)
                .remove("write_failed").commit()) {
            prefs.edit().putString("write_failed", id).apply()
            error("无法写入课表")
        }
        terms = updated
        CourseReceiptScheduler(context).schedule()
        return "已同步 ${value.start} 学期，共 ${value.lessons.size} 条课程"
    }

    companion object {
        fun readAll(context: Context): List<Timetable> {
            val prefs = context.getSharedPreferences("timetable", Context.MODE_PRIVATE)
            return decodeTerms(prefs.getString("terms", null), prefs.getString("term", null))
        }
    }
}
