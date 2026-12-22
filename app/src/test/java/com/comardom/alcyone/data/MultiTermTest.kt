package com.comardom.alcyone.data

import com.google.gson.Gson
import com.comardom.alcyone.board.BoardComponent
import com.comardom.alcyone.board.ComponentConfiguration
import org.junit.Assert.*
import org.junit.Test

class MultiTermTest {
    private val fall = Timetable(20260831, 18, lessons = listOf(Lesson(2, 1, name = "实验", until = 18)),
        holidays = listOf(SchoolHoliday("假期", 20261001)),
        changes = listOf(CourseChange(date = 20261002, lesson = Lesson(5, 2, name = "加课"))))
    private val spring = Timetable(20270222, 18, lessons = listOf(Lesson(3, 3, name = "物理", until = 18)))

    @Test fun migrateAndReplaceOnlySpring() {
        val gson = Gson()
        val legacy = decodeTerms(null, gson.toJson(fall))
        val both = legacy.upsertTerm(spring)
        assertEquals(20270627, spring.date(18,7))
        assertEquals(fall, both.forDate(20261222))
        assertEquals(fall, both.forDate(20270221))
        assertEquals(spring, both.forDate(20270222))
        val updated = spring.copy(lessons = listOf(Lesson(4, 1, name = "英语", until = 18)))
        val saved = both.upsertTerm(updated)
        assertEquals(listOf(fall,updated), decodeTerms(gson.toJson(saved), null))
        assertEquals(fall, saved.upsertTerm(updated.cleared()).first())
        assertThrows(AnalysisError::class.java) { saved.upsertTerm(spring.copy(start = 20270301)) }
    }

    @Test fun viewKeepsTerm() {
        val view = BoardComponent("t", "下学期", configuration = ComponentConfiguration.Timetable(true, 3, spring.start))
        assertEquals(view, decodeComponent(encodeComponent(view)))
    }
}
