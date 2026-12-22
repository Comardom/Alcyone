package com.comardom.alcyone.data

import org.junit.Assert.*
import org.junit.Test

class BridgeTest {
    @Test fun acceptsBridgePayloadAndDeduplicatesRetries() {
        val raw = """{"start":20261228,"weeks":20,"lessons":[{"day":2,"first":3,"last":4,"from":1,"until":20,"parity":1,"name":"实验","room":"5104"}]}"""
        val empty = Timetable(20260105)
        val applied = mergeRemote(empty, parseTimetablePayload(raw, empty).table)
        assertEquals("5104", applied.actual(1, 2).single().lesson.room)
        assertTrue(applied.actual(2, 2).isEmpty())
        assertEquals(applied, mergeRemote(applied, parseTimetablePayload(raw, applied).table))
        assertThrows(AnalysisError::class.java) { mergeRemote(applied, parseTimetablePayload(raw.replace("5104","5105"), applied).table) }
    }
}
