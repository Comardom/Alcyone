package com.comardom.alcyone.data

import com.google.gson.JsonParser
import org.junit.Assert.*
import org.junit.Test

class RemoteOperationsTest {
    private fun json(text: String) = JsonParser.parseString(text).asJsonObject
    @Test fun moveCancelAndClear() {
        val base = Timetable(20261228, lessons = listOf(Lesson(2, 1, name = "实验", id = "lab")))
        val moved = base.remoteChange(json("""{"action":"move","source_id":"lab","source_date":"2026-12-29","date":"2026-12-30","first":3,"last":4}"""))
        assertTrue(moved.valid())
        assertEquals("实验", moved.actual(1,3).single().lesson.name)
        val cancelled = moved.remoteChange(json("""{"action":"cancel","source_id":"lab","source_date":"2026-12-29"}"""))
        assertTrue(cancelled.actual(1,3).isEmpty())
        assertTrue(cancelled.actual(1,2).isEmpty())
        assertEquals(Timetable(base.start), cancelled.cleared())
        val extra = base.remoteChange(json("""{"action":"add","name":"会议","date":"2026-12-30","first":1,"last":2}"""))
        assertEquals("会议", extra.actual(1,3).single().lesson.name)
    }

    @Test fun createsOvernightEventAndSeries() {
        val event = remoteEvent("a", json("""{"title":"活动","tool":"create_event","date":"2026-12-31","start":"23:00","end_date":"2027-01-01","end":"01:00"}"""))
        assertEquals(20270101, event.lastDay)
        val series = remoteEvent("b", json("""{"title":"起床","tool":"create_alarm_series","date":"2099-01-01","start":"07:00","interval":5,"count":4,"target":"system"}"""))
        assertEquals(4, series.clockPlans().single().count)
    }
}
