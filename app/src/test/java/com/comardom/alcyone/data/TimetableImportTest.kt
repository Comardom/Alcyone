package com.comardom.alcyone.data

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import org.junit.Assert.*
import org.junit.Test

class TimetableImportTest {
    private val term = Timetable(20261228)
    private fun response(json: String) = JsonObject().apply {
        add("choices", JsonArray().apply {
            add(JsonObject().apply {
                add("message", JsonObject().apply { addProperty("content", json) })
            })
        })
    }.toString()

    @Test fun parsesOddAndEvenLabWithDistinctIds() {
        val result = parseTimetableImport(response("""{"lessons":[
            {"day":2,"first":3,"last":4,"name":"物理","room":"5104","parity":1},
            {"day":2,"first":3,"last":4,"name":"物理","room":"5204","parity":2}
        ],"warnings":["请核对学期"]}"""), term)
        assertEquals("5104", result.table.actual(1, 2).single().lesson.room)
        assertEquals("5204", result.table.actual(2, 2).single().lesson.room)
        assertNotEquals(result.table.lessons[0].id, result.table.lessons[1].id)
        assertEquals(term.start, result.table.start)
        assertEquals(listOf("请核对学期"), result.warnings)
    }

    @Test(expected = AnalysisError::class)
    fun rejectsActualConflicts() {
        parseTimetableImport(response("""{"lessons":[
            {"day":2,"first":3,"last":4,"name":"物理"},
            {"day":2,"first":4,"last":5,"name":"化学"}
        ]}"""), term)
    }

    @Test fun adjacentLessonsAskOnceAndKeepDatesDistinct() {
        val a = Lesson(2, 1, name = "物理", teacher = "王老师")
        val b = Lesson(2, 2, name = "物理", teacher = "王老师")
        val c = Lesson(2, 3, name = "化学")
        val table = term.copy(lessons = listOf(a, b, c))
        val first = table.sessions(term.date(1, 2))
        assertEquals(2, first.size)
        assertEquals(2, first[0].lessons.size)
        assertEquals(table.periods[1].end, first[0].end)
        assertNotEquals(first[0].key, table.sessions(term.date(2, 2))[0].key)
    }

    @Test fun movingOneOccurrencePreservesPlanKey() {
        val a = Lesson(2, 1, name = "物理")
        val base = term.copy(lessons = listOf(a))
        val from = base.date(1, 2)
        val to = base.date(1, 3)
        val changed = base.withChange(CourseChange(sourceId = a.id, sourceDate = from, date = to, lesson = a))
        assertEquals(base.sessions(from).single().key, changed.sessions(to).single().key)
        assertTrue(changed.sessions(from).isEmpty())
    }
}
