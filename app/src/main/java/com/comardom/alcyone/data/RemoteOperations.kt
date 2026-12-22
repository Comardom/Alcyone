package com.comardom.alcyone.data

import com.google.gson.Gson
import com.google.gson.JsonObject
import com.comardom.alcyone.calendar.dateKey
import java.util.GregorianCalendar
import kotlinx.coroutines.flow.first

private fun JsonObject.dateKey(key: String) = get(key).asString.replace("-", "").toInt()
private fun JsonObject.time(key: String) = get(key)?.asString?.let {
    it.substringBefore(':').toInt() * 60 + it.substringAfter(':').toInt()
}

internal fun Timetable.remoteChange(input: JsonObject): Timetable {
    val action = input["action"].asString
    val source = if (action == "add") null else lessons.find { it.id == input["source_id"].asString }
        ?: throw AnalysisError("找不到固定课程，请重新查询课表")
    val original = source?.let { input.dateKey("source_date") }
    if (source != null && original != null && (!inTerm(original) || !source.occurs(week(original)) ||
            date(week(original), source.day) != original)) throw AnalysisError("原日期没有这门课")
    if (action == "cancel") return withChange(CourseChange(sourceId = source?.id, sourceDate = original,
        date = requireNotNull(original)))
    val target = input.dateKey("date")
    if (!inTerm(target)) throw AnalysisError("目标日期超出学期")
    val day = daysBetween(monday(target), target).toInt() + 1
    val lesson = (source ?: Lesson(day, 1)).copy(
        day = day, first = input["first"].asInt, last = input["last"].asInt,
        name = input["name"]?.asString ?: source?.name.orEmpty(),
        room = input["room"]?.asString ?: source?.room.orEmpty(),
        teacher = input["teacher"]?.asString ?: source?.teacher.orEmpty(),
        from = week(target), until = week(target), parity = 0,
    )
    return withChange(CourseChange(sourceId = source?.id, sourceDate = original, date = target, lesson = lesson))
}

internal fun remoteEvent(id: String, data: JsonObject): Schedule {
    val date = data.dateKey("date")
    val start = data.time("start")
    val reminders = if (data["tool"].asString == "create_alarm_series") {
        val rule = Reminder(id = id, minute = start, confirm = false, systemClock = data["target"].asString == "system",
            alarm = AlarmSeries(data["interval"].asInt, data["count"].asInt))
        val now = GregorianCalendar()
        if (date < now.dateKey() || date == now.dateKey() && requireNotNull(start) <=
            now[GregorianCalendar.HOUR_OF_DAY] * 60 + now[GregorianCalendar.MINUTE]) throw AnalysisError("首响时间已过")
        listOf(rule)
    } else emptyList()
    return Schedule(id = id, title = data["title"].asString, date = date, start = start,
        endDate = if (data.has("end_date")) data.dateKey("end_date") else date, end = data.time("end"),
        location = data["location"]?.asString.orEmpty(), notes = data["notes"]?.asString.orEmpty(), reminders = reminders)
        .also { if (!it.canSave) throw AnalysisError("日程时间或标题无效") }
}

private fun response(value: Any): String {
    val json = Gson().toJson(value)
    if (json.toByteArray().size > 480000) throw AnalysisError("查询结果过大，请缩小范围")
    return json
}

internal suspend fun executeRemote(id: String, data: JsonObject, store: TimetableStore, repository: ScheduleRepository): String {
    val termStart = if (data.has("term_start")) data.dateKey("term_start") else null
    return when (data["tool"]?.asString ?: "import_timetable") {
        "get_timetable" -> {
            val result = Gson().toJsonTree(store.target(termStart)).asJsonObject
            result.add("terms", Gson().toJsonTree(store.terms.map {
                mapOf("start" to it.start, "weeks" to it.weeks, "lesson_count" to it.lessons.size)
            }))
            response(result)
        }
        "import_timetable" -> store.applyRemote(id) {
            val start = data["start"].asInt
            val base = store.terms.find { it.start == start }
            val incoming = parseTimetablePayload(data.toString(), base ?: store.selected(null)).table
            if (base == null || data["replace"]?.asBoolean == true) incoming else mergeRemote(base, incoming)
        }
        "set_school_holidays" -> store.applyRemote(id) {
            val holidays = data.getAsJsonArray("holidays").map {
                val item = it.asJsonObject
                SchoolHoliday(item["name"].asString, item.dateKey("from"), item.dateKey("until"))
            }
            val base = store.target(termStart, holidays.firstOrNull()?.from)
            val existing = if (data["replace"]?.asBoolean == true) emptyList() else base.holidays.orEmpty()
            base.copy(holidays = (existing + holidays).distinct())
        }
        "adjust_course" -> store.applyRemote(id) {
            val source = if (data["action"].asString == "add") "date" else "source_date"
            store.target(termStart, data.dateKey(source)).remoteChange(data)
        }
        "create_event", "create_alarm_series" -> {
            val old = repository.records.first().find { it.id == id }
            val event = old ?: remoteEvent(id, data)
            val detail = repository.saveRemote(event)
            response(mapOf("id" to id, "message" to detail))
        }
        "list_events" -> {
            val from = data.dateKey("from")
            val until = data.dateKey("until")
            val dates = generateSequence(from) { shiftDay(it, 1) }.take(31).takeWhile { it <= until }.toList()
            val events = repository.records.first().filter { item -> dates.any(item::onDay) }.map { item ->
                mapOf("id" to item.id, "title" to item.label, "date" to item.date, "start" to item.start,
                    "end_date" to item.endDate, "end" to item.end, "location" to item.location, "notes" to item.notes,
                    "alarms" to item.reminders.filter { it.alarm != null }.map {
                        mapOf("minute" to it.minute, "interval" to it.alarm?.interval, "count" to it.alarm?.count,
                            "system" to it.systemClock)
                    })
            }
            response(mapOf("events" to events, "format" to "手机当地日期 YYYYMMDD，时间为零点起分钟数"))
        }
        else -> throw AnalysisError("未支持的操作，请更新应用")
    }
}
