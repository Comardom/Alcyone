package com.comardom.alcyone.data

import com.comardom.alcyone.board.BoardComponent
import com.comardom.alcyone.board.ComponentConfiguration
import com.google.gson.Gson
import org.junit.Assert.*
import org.junit.Test

class TimetableTest {
    private val lab = Lesson(2, 3, 4, "实验", "5104", parity = 1)
    private val lecture = Lesson(2, 3, 4, "理论", parity = 2)
    private val term = Timetable(20261228, lessons = listOf(lab, lecture))

    @Test fun weeksFollowTermMonday() {
        assertEquals(20261228, monday(20270103))
        assertEquals(1, term.week(20270103))
        assertEquals(2, term.week(20270104))
        assertEquals(0, term.week(20261227))
    }

    @Test fun sameSlotAlternates() {
        assertTrue(term.valid())
        assertEquals("5104", term.lessons.single { it.occurs(3) }.room)
        assertEquals(lecture, term.lessons.single { it.occurs(4) })
        assertFalse(lab.occurs(21))
        assertFalse(lab.overlaps(lecture))
        val oddOnly = term.copy(lessons = listOf(lab))
        assertEquals(2, oddOnly.draft(2, 3, 2).parity)
        assertEquals(0, oddOnly.draft(2, 5, 2).parity)
        assertTrue(lab.overlaps(lecture.copy(first = 4, parity = 0)))
        assertFalse(lab.overlaps(lecture.copy(first = 5, last = 6, parity = 0)))
    }

    @Test fun emptyWeekKeepsAllColumnsForCreation() {
        val table = term.copy(lessons = listOf(lab))
        assertEquals(listOf(2), table.visibleDays(1, true))
        assertEquals(7, table.visibleDays(2, true).size)
        assertEquals(7, table.visibleDays(1, false).size)
    }

    @Test fun invalidEditsRejected() {
        assertFalse(term.copy(weeks = 19).valid())
        assertFalse(term.copy(periods = term.periods.take(3)).valid())
        assertFalse(term.copy(periods = listOf(Period(500,550),Period(540,600)), lessons = emptyList()).valid())
        assertFalse(term.copy(lessons = listOf(lab.copy(from = 2, until = 2))).valid())
    }

    @Test fun sharedTermAndIndividualViewRoundTrip() {
        val gson = Gson()
        assertEquals(term, gson.fromJson(gson.toJson(term), Timetable::class.java))
        val card = BoardComponent("test", "本学期", configuration = ComponentConfiguration.Timetable(true, 3))
        assertEquals(card, decodeComponent(encodeComponent(card)))
    }

    @Test fun moveOnlyOneLessonAcrossWeeks() {
        val source = term.date(1, 2)
        val target = term.date(2, 3)
        val change = CourseChange(sourceId = lab.id, sourceDate = source, date = target, lesson = lab.copy(room = "5204"))
        val changed = term.withChange(change)
        assertTrue(changed.valid())
        assertTrue(changed.actual(1, 2).isEmpty())
        assertEquals("5204", changed.actual(2, 3).single().lesson.room)
        assertEquals(lab, changed.actual(3, 2).single().lesson)
        assertEquals(lecture, changed.actual(2, 2).single().lesson)
        assertTrue(changed.withChange(change.copy(lesson = null, date = source)).actual(2, 3).isEmpty())
    }

    @Test fun holidaysCancelRegularLessonsAndAllowExtraClass() {
        val date = term.date(1, 2)
        val holiday = term.copy(holidays = listOf(SchoolHoliday("假期", date)))
        assertTrue(holiday.actual(1, 2).isEmpty())
        assertEquals(listOf(2), holiday.visibleDays(1, true))
        val extra = holiday.withChange(CourseChange(date = date, lesson = lab.copy(name = "补课")))
        assertTrue(extra.valid())
        assertEquals("补课", extra.actual(1, 2).single().lesson.name)
        assertFalse(extra.copy(holidays = null).valid())
    }

    @Test fun collisionRejectsDatedChange() {
        val changed = term.withChange(CourseChange(sourceId = lab.id, sourceDate = term.date(1, 2),
            date = term.date(2, 2), lesson = lab))
        assertFalse(changed.valid())
    }
}
