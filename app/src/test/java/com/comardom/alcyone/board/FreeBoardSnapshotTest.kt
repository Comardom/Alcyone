package com.comardom.alcyone.board

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class FreeBoardSnapshotTest {
    @Test
    fun restoredLayoutKeepsNegativePositionsAndContacts() {
        val saved = mapOf("A" to GridRect(-30, -70, 12, 6), "B" to GridRect(-30, -64, 12, 12))
        val measured = mapOf("A" to GridRect(0, 0, 12, 6), "B" to GridRect(0, 20, 12, 12))
        assertEquals(saved, restoreLayout(measured, saved))
    }

    @Test
    fun intrinsicHeightChangeRespectsContactsFromPreviousSession() {
        val saved = mapOf("A" to GridRect(-10, -10, 12, 8), "B" to GridRect(-10, -2, 12, 6))
        val measured = mapOf("A" to GridRect(0, 0, 12, 16), "B" to GridRect(0, 20, 12, 6))
        val restored = restoreLayout(measured, saved)
        assertEquals(GridRect(-10, -10, 12, 16), restored["A"])
        assertEquals(GridRect(-10, 6, 12, 6), restored["B"])
    }

    @Test
    fun hiddenCardReturningCannotCoverAnExistingCard() {
        val saved = mapOf("calendar" to GridRect(0, 0, 10, 10), "test" to GridRect(0, 0, 10, 10))
        val restored = restoreLayout(saved, saved)
        assertEquals(saved["calendar"], restored["calendar"])
        assertFalse(restored.getValue("calendar").overlaps(restored.getValue("test")))
    }
}
