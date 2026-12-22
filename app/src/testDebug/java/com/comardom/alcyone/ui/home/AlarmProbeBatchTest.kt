package com.comardom.alcyone.ui.home

import org.junit.Assert.*
import org.junit.Test

class AlarmProbeBatchTest {
    private val batch = AlarmProbeBatch("test.clock", 1435, "abcd9201")

    @Test fun previewCrossesMidnightWithoutAccidentallySchedulingEarlierToday() {
        assertEquals(listOf(1435, 0, 5), (0..2).map(batch::minute))
        assertTrue(batch.canStartAt(1420))
        assertFalse(batch.canStartAt(1435))
        assertFalse(batch.canStartAt(0))
        assertFalse(batch.canStartAt(5))
        assertTrue(batch.canStartAt(6))
    }

    @Test fun requestsUseDistinctLabelsAndResumeInOriginalOrder() {
        var active = batch
        val labels = mutableListOf<String>()
        repeat(3) {
            labels += active.label(requireNotNull(active.nextIndex(false)))
            active = active.dispatched(false)
        }
        assertEquals(3, labels.distinct().size)
        assertNull(active.nextIndex(false))
        for (label in labels) {
            assertEquals(label, active.label(requireNotNull(active.nextIndex(true))))
            active = active.dispatched(true)
        }
        assertNull(active.nextIndex(true))
        assertNull(active.nextIndex(false))
        assertNotEquals(batch.label(0), batch.copy(token = "1234abcd").label(0))
    }

    @Test fun partialBatchCannotDismissUnsentLabelsOrResumeCreationAfterCleanup() {
        assertNull(batch.nextIndex(true))
        val partial = batch.dispatched(false).dispatched(false)
        assertEquals(2, partial.nextIndex(false))
        val cleaning = partial.dispatched(true)
        assertNull(cleaning.nextIndex(false))
        assertEquals(1, cleaning.nextIndex(true))
        assertNull(cleaning.dispatched(true).nextIndex(true))
    }

    @Test fun missingTargetCannotDispatch() {
        assertNull(batch.copy(target = "").nextIndex(false))
        assertNull(batch.copy(target = "", created = 1).nextIndex(true))
    }

    @Test fun firstLaunchCanBeCheckedAndRetriedBeforeSendingRemainingRequests() {
        val first = batch.dispatched(false, 0)
        assertEquals(first, first.dispatched(false, 0))
        assertEquals(1, first.nextIndex(false))
        assertThrows(IllegalStateException::class.java) { first.dispatched(false, 2) }
        assertThrows(IllegalStateException::class.java) { first.dispatched(true, 1) }
    }

    @Test fun retryOnlyTargetsPreviouslyDispatchedLabelsAndDoesNotSkipAnother() {
        val partial = batch.copy(created = 3, dismissed = 1)
        assertEquals(partial, partial.dispatched(true, 0))
        assertEquals(1, partial.nextIndex(true))
        assertThrows(IllegalStateException::class.java) { partial.dispatched(false, 0) }
        assertThrows(IllegalStateException::class.java) { partial.dispatched(true, 2) }
        val finished = partial.copy(dismissed = 3)
        assertEquals(finished, finished.dispatched(true, 1))
        assertNull(finished.nextIndex(true))
        assertThrows(IllegalStateException::class.java) { finished.dispatched(true, 3) }
    }
}
