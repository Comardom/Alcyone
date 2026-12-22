package com.comardom.alcyone.board

import androidx.datastore.preferences.core.*
import com.comardom.alcyone.calendar.calendarCellHeight
import com.comardom.alcyone.data.decodeBoard
import com.comardom.alcyone.data.encodeBoard
import com.comardom.alcyone.ui.home.agendaRows
import org.junit.Assert.*
import org.junit.Test

class CalendarGridTest {
    @Test fun legacyLayoutAndCameraMigrateTogetherOnlyOnce() {
        val prefs = mutablePreferencesOf(
            booleanPreferencesKey("default_agenda_added") to true,
            stringSetPreferencesKey("free_layout") to setOf(
                "calendar\t-49\t-49\t98\t98", "agenda\t-49\t49\t98\t15", "test-a\t49\t-49\t98\t112",
            ),
            stringSetPreferencesKey("free_test_heights") to setOf("test-a\t12"),
            doublePreferencesKey("free_center_x") to 0.0,
            doublePreferencesKey("free_center_y") to 0.0,
            doublePreferencesKey("free_scale") to .75,
        )
        val state = decodeBoard(prefs)
        val cells = state.free.layout
        val month = cells.getValue("calendar")
        assertEquals(7, month.width)
        assertEquals(7, month.height)
        assertEquals(month.bottom, cells.getValue("agenda").y)
        assertEquals(month.right, cells.getValue("test-a").x)
        assertEquals(Viewport(month.center, .75), state.free.viewport)
        assertEquals(1, state.free.testHeightDeltas["test-a"])
        encodeBoard(prefs, state)
        assertEquals(state, decodeBoard(prefs))
    }

    @Test fun sevenCellsExactlyFillOddAndEvenScreenWidthsAtNormalScale() {
        for (width in listOf(1080, 1368, 1440, 1001)) {
            val px = boardCellPx(width)
            val measured = calendarCellHeight(width)
            assertEquals(width.toDouble(), 7 * measured * (px / measured), 1e-8)
            val camera = Viewport(WorldPoint(-3.5, 2.0))
            assertEquals(-width / 2.0, camera.worldToScreen(WorldPoint(-7.0, 2.0), px).x, 1e-8)
        }
    }

    @Test fun partialRowsAreFilledAndIntegralRowsStayUnchanged() {
        assertEquals(1, agendaRows(0, 157))
        assertEquals(1, agendaRows(157, 157))
        assertEquals(2, agendaRows(158, 157))
        assertEquals(3, agendaRows(471, 157))
    }

    @Test fun occupiedTargetUsesNearestTouchingGridSlot() {
        val occupied = GridRect(0, 0, 7, 7)
        val desired = WorldPoint(-.4, .3)
        val next = nearestVacant(occupied, listOf(occupied), desired)
        assertEquals(occupied.copy(x = -7), next)
        assertFalse(next.overlaps(occupied))
    }

    @Test fun physicalSnapThresholdsStayInDp() {
        val card = GridRect(0, 0, 7, 7)
        val below = card.copy(y = 7)
        val pair = mapOf("a" to card, "b" to below)
        for (scale in listOf(.5, 1.0, 2.0)) {
            val unit = 56.0
            fun point(dp: Double) = WorldPoint(2.0, 7 + dp / (scale * unit))
            assertNotNull(seamAt(pair, point(11.0), scale, unit))
            assertNull(seamAt(pair, point(13.0), scale, unit))
            assertEquals(card, focusAt(Viewport(point(23.0), scale), listOf(card), false, unit))
            assertNull(focusAt(Viewport(point(25.0), scale), listOf(card), false, unit))
        }
    }
}
