package com.comardom.alcyone.data

import com.comardom.alcyone.board.BoardComponent
import com.comardom.alcyone.board.ComponentConfiguration
import com.google.gson.JsonParser
import java.util.GregorianCalendar
import org.junit.Assert.*
import org.junit.Test

class AssistantTest {
    private val monday = 20261221
    private val now = GregorianCalendar(2026, 11, 21, 9, 30)
    private val assistant = BoardComponent("a", "AI 助手", configuration = ComponentConfiguration.Assistant)

    @Test fun visibilityAndPersistence() {
        assertEquals(assistant, decodeComponent(encodeComponent(assistant)))
        val hidden = assistant.copy(hidden = true)
        assertFalse(listOf(hidden, BoardComponent("calendar", "月历")).assistantEnabled())
        assertTrue(listOf(hidden, assistant.copy(id = "second")).assistantEnabled())
        assertFalse(emptyList<BoardComponent>().assistantEnabled())
    }

    @Test fun nearestTwentyIncludePastAndFutureInDateOrder() {
        val records = (-20..20).map { Schedule(title = "day $it", date = shiftDay(monday, it)) }
        val days = detachedAgenda(monday, monday, records.shuffled(), false)
        assertEquals((-9..10).map { shiftDay(monday, it) }, days.keys.toList())
    }

    @Test fun agendaKeepsRulesAndCarriesPendingOnceOnlyOnce() {
        val past = Schedule(date = 20261220, reminders = listOf(Reminder(minute = 600), Reminder(minute = 500)))
        val days = detachedAgenda(monday, monday, listOf(past, Schedule(date = monday)), true)
        assertEquals(setOf(monday), days.keys)
        assertEquals(listOf(500, 600), days.getValue(monday).map { it.reminder?.minute })
    }

    @Test fun noNetworkPayloadForEmptyPlan() {
        assertNull(planningData(now, emptyList(), emptyList()) { error("no course") })
    }

    @Test fun contextOmitsUnrelatedAndPrivateFields() {
        val records = listOf(Schedule(date = monday, title = "阅读", location = "秘密地址",
            notes = "秘密笔记", body = "秘密正文"), Schedule(date = 20261222, title = "跑步"),
            Schedule(date = 20261223, title = "秘密未来"))
        val table = Timetable(monday, lessons = listOf(
            Lesson(1, 1, name = "数学", teacher = "秘密老师"), Lesson(1, 2, name = "数学", teacher = "秘密老师")))
        val payload = requireNotNull(planningData(now, records, listOf(table)) { CourseActivity("写代码", "听课") })
        assertFalse(payload.contains("秘密"))
        assertTrue(payload.contains("跑步") && payload.contains("阅读"))
        assertTrue(payload.contains("写代码") && payload.contains("听课"))
        val classes = JsonParser.parseString(payload).asJsonObject.getAsJsonArray("课程")
        assertEquals(1, classes.size())
        assertEquals("09:40", classes[0].asJsonObject["结束"].asString)
    }
}
