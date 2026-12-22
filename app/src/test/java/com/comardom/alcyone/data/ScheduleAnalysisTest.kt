package com.comardom.alcyone.data

import com.google.gson.JsonParser
import com.google.gson.JsonPrimitive
import org.junit.Assert.*
import org.junit.Test

class ScheduleAnalysisTest {
    private val source = Schedule(date = 20261221, notes = "私密备注")
    private val phrase = "明天八点考数学，提前半小时提醒"
    private fun parse(json: String, original: Schedule = source): Analysis {
        val content = JsonPrimitive(json)
        return parseAnalysis("""{"choices":[{"message":{"content":$content}}]}""", original, phrase)
    }

    @Test fun endpointAcceptsBaseOrFullPath() {
        val full = "https://example.org/gateway/v1/chat/completions"
        assertEquals(full, chatEndpoint("https://example.org/gateway/v1/"))
        assertEquals(full, chatEndpoint(full))
        for (bad in listOf("http://example.org", "https://a@b/", "https://example.org/x?token=1", "file:///tmp/a")) {
            assertTrue(runCatching { chatEndpoint(bad) }.isFailure)
        }
    }

    @Test fun requestSendsOnlyCurrentTextAndCalendarContext() {
        val request = analysisRequest("test", phrase, source.date, "2026-12-21 08:00")
        assertFalse(request.contains(source.notes))
        val messages = JsonParser.parseString(request).asJsonObject.getAsJsonArray("messages")
        assertEquals(2, messages.size())
        assertEquals(phrase, messages[1].asJsonObject["content"].asString)
    }

    @Test fun explicitNotificationAndSuggestedChainRemainSeparate() {
        val result = parse("""{"title":"数学考试","date":"2026-12-22","start":"08:00","icon":"exam",
            "reminders":[{"time":"07:30","quote":"提前半小时提醒"}],
            "suggestions":[{"time":"06:50","interval":5,"count":7,"confirm":true}]}""")
        assertEquals("数学考试", result.input)
        assertEquals(ScheduleIcon.Exam, result.draft.icon)
        assertEquals(480, result.draft.start)
        assertEquals(20261222, result.draft.endDate)
        assertEquals(450, result.draft.reminders.single().minute)
        assertTrue(result.draft.clockPlans().isEmpty())
        val accepted = result.draft.withReminder(result.suggestions.single())
        assertEquals(7, accepted.clockPlans().single().count)
        assertTrue(accepted.reminders.last().confirm)
        assertEquals(source.notes, accepted.notes)
        assertTrue(source.reminders.isEmpty())
    }

    @Test fun unknownQuoteNeverAddsAnAlarmToTheDraft() {
        val result = parse("""{"reminders":[{"time":"07:00","quote":"起床","count":2,"interval":5}]}""")
        assertTrue(result.draft.reminders.isEmpty())
        assertEquals(1, result.suggestions.size)
    }

    @Test fun existingFieldsAndRemindersSurvive() {
        val original = source.copy(location = "A", icon = ScheduleIcon.Train,
            reminders = listOf(Reminder(minute = 450, confirm = true)))
        val result = parse("""{"title":"数学考试","location":"B","icon":"study",
            "reminders":[{"time":"07:30","quote":"提前半小时提醒"}],
            "suggestions":[{"days":[1,2,3,4,5],"time":"07:30"}]}""", original)
        assertEquals(original, result.draft)
        assertEquals(WORKDAYS, result.suggestions.single().weekdays)
    }

    @Test fun showsModelReplyWhenDraftCannotBeApplied() {
        for (reply in listOf("""{"clarify":true,"question":"你希望每周几提醒？"}""",
            """{"clarify":true}""", """{"multiple":true}""", "请说明结束时间。", """{"start":"25:00"}""")) {
            val error = assertThrows(AnalysisError::class.java) { parse(reply) }
            assertEquals(reply, error.hint)
        }
    }

    @Test fun rejectsImpossibleOrAmbiguousData() {
        for (json in listOf("""{"date":"2026-02-29"}""", """{"start":"24:00"}""",
            """{"start":"08:10","end":"08:00"}""", """{"multiple":true}""",
            """{"suggestions":[{"days":[8],"time":"06:20"}]}""",
            """{"reminders":[{"time":"06:20","interval":0,"count":3}]}""",
            """{"reminders":[{"time":"06:20","interval":60,"count":25}]}""")) {
            assertTrue(json, runCatching { parse(json) }.isFailure)
        }
    }
}
