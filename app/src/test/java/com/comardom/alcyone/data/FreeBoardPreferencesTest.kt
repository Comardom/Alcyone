package com.comardom.alcyone.data

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.mutablePreferencesOf
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import com.comardom.alcyone.board.BoardComponent
import com.comardom.alcyone.board.CalendarMonth
import com.comardom.alcyone.board.ComponentConfiguration
import com.comardom.alcyone.board.defaultComponents
import com.comardom.alcyone.board.BoardSnapshot
import com.comardom.alcyone.board.BoardMode
import com.comardom.alcyone.board.DialSide
import com.comardom.alcyone.board.PanoramaSnapshot
import com.comardom.alcyone.board.PanoramaSide
import com.comardom.alcyone.board.FreeBoardSnapshot
import com.comardom.alcyone.board.GridRect
import com.comardom.alcyone.board.GlassAppearance
import com.comardom.alcyone.board.Viewport
import com.comardom.alcyone.board.WorldPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class FreeBoardPreferencesTest {
    @get:Rule
    val temporary = TemporaryFolder()

    private val state = FreeBoardSnapshot(
        viewport = Viewport(WorldPoint(-530.125, 18.75), 0.37),
        layout = mapOf(
            "calendar" to GridRect(-98, -200, 98, 84),
            "test-a" to GridRect(-98, -116, 98, 112),
            "test-b" to GridRect(10, 8, 98, 84),
        ),
        dragEnabled = false,
        viewportSnapEnabled = true,
        selectedDate = 20261218,
        frosted = false,
        wallpaper = "Dusk",
        showTestCards = false,
        testHeightDeltas = mapOf("test-a" to 28),
        calendarGlass = GlassAppearance(0xABCDEF, 72),
        agendaGlass = GlassAppearance(0xFFAA80, 0),
    )

    @Test
    fun completeStateSurvivesClosingAndReopeningDataStore() = runBlocking {
        val file = temporary.root.resolve("zoom_preferences.preferences_pb")
        val writer = SupervisorJob()
        try {
            val store = PreferenceDataStoreFactory.create(
                scope = CoroutineScope(Dispatchers.IO + writer),
                produceFile = { file },
            )
            store.edit { encodeFreeBoard(it, state) }
        } finally {
            writer.cancelAndJoin()
        }
        val reader = SupervisorJob()
        try {
            val store = PreferenceDataStoreFactory.create(
                scope = CoroutineScope(Dispatchers.IO + reader),
                produceFile = { file },
            )
            assertEquals(state, decodeFreeBoard(store.data.first()))
        } finally {
            reader.cancelAndJoin()
        }
    }

    @Test
    fun disablingViewportMemoryRemovesOnlyViewCoordinatesAndScale() {
        val prefs = mutablePreferencesOf()
        encodeFreeBoard(prefs, state)
        val disabled = state.copy(rememberViewport = false).withViewport(requireNotNull(state.viewport))
        encodeFreeBoard(prefs, disabled)
        assertEquals(disabled, decodeFreeBoard(prefs))
        assertNull(prefs[doublePreferencesKey("free_center_x")])
        assertNull(prefs[doublePreferencesKey("free_center_y")])
        assertNull(prefs[doublePreferencesKey("free_scale")])
    }

    @Test
    fun oldVersionRememberPreferenceIsRespectedWithoutRestoringItsPosition() {
        val legacy = mutablePreferencesOf(
            booleanPreferencesKey("remember_zoom") to false,
            floatPreferencesKey("zoom_scale") to 0.7f,
            stringPreferencesKey("zoom_side") to "Right",
        )
        assertFalse(decodeFreeBoard(legacy).rememberViewport)
        assertNull(decodeFreeBoard(legacy).viewport)
        assertTrue(decodeFreeBoard(mutablePreferencesOf()).rememberViewport)
        encodeFreeBoard(legacy, state)
        assertEquals(0.7f, legacy[floatPreferencesKey("zoom_scale")])
        assertEquals("Right", legacy[stringPreferencesKey("zoom_side")])
        assertEquals(state, decodeFreeBoard(legacy))
    }

    @Test
    fun invalidStateIsIgnoredWithoutLosingOtherRecords() {
        val prefs = mutablePreferencesOf(
            doublePreferencesKey("free_center_x") to Double.NaN,
            doublePreferencesKey("free_center_y") to 10.0,
            doublePreferencesKey("free_scale") to 0.0,
            stringSetPreferencesKey("free_layout") to setOf("calendar\t-5\t7\t98\t84", "broken", "bad\t1\t2\t0\t7"),
            stringSetPreferencesKey("free_test_heights") to setOf("test-a\t12", "test-b\t-5"),
        )
        val restored = decodeFreeBoard(prefs)
        assertNull(restored.viewport)
        assertEquals(mapOf("calendar" to GridRect(-5, 7, 98, 84)), restored.layout)
        assertEquals(mapOf("test-a" to 12), restored.testHeightDeltas)
    }

    @Test
    fun panoramaAndFreeStatesRoundTripIndependently() {
        val panorama = PanoramaSnapshot(
            order = listOf("test-a", "calendar", "test-b"),
            currentId = "calendar",
            slot = -2,
            side = PanoramaSide.Right,
            scale = 0.4,
            scrollOffsets = mapOf("test-a" to 123),
        )
        val session = BoardSnapshot(state, panorama, BoardMode.Panorama)
        val prefs = mutablePreferencesOf()
        encodeBoard(prefs, session)
        assertEquals(session, decodeBoard(prefs))
        encodeBoard(prefs, session.copy(mode = BoardMode.Free))
        assertEquals(session.copy(mode = BoardMode.Free), decodeBoard(prefs))
        val legacy = mutablePreferencesOf()
        encodeFreeBoard(legacy, state)
        assertEquals(BoardSnapshot(state), decodeBoard(legacy))
    }

    @Test
    fun legacyCalendarMigratesAndMultipleInstancesPreserveTheirConfigurations() {
        val prefs = mutablePreferencesOf()
        encodeFreeBoard(prefs, state)
        val legacy = decodeBoard(prefs)
        assertEquals(defaultComponents(state.selectedDate), legacy.components)
        val second = BoardComponent(
            "calendar-2", "下一月\t日历", hidden = true,
            configuration = ComponentConfiguration.Calendar(CalendarMonth(2027, 1), 20270104),
        )
        val updated = legacy.copy(components = legacy.components + second)
        encodeBoard(prefs, updated)
        assertEquals(updated, decodeBoard(prefs))
        val empty = updated.copy(components = emptyList())
        encodeBoard(prefs, empty)
        assertEquals(empty, decodeBoard(prefs))
    }

    @Test
    fun upgradeReusesLinkedAgendaAndHonorsLaterRemoval() {
        val prefs = mutablePreferencesOf()
        val calendar = defaultComponents().first()
        val linked = BoardComponent("custom", "我的日程", configuration = ComponentConfiguration.Agenda(calendar.id))
        val key = stringPreferencesKey("component_instances")
        prefs[key] = encodeComponent(calendar)
        assertEquals(defaultComponents(), decodeBoard(prefs).components)
        prefs[key] = listOf(calendar, linked).joinToString("\n", transform = ::encodeComponent)
        val upgraded = decodeBoard(prefs)
        assertEquals(listOf(calendar, linked), upgraded.components)
        encodeBoard(prefs, upgraded.copy(components = listOf(calendar)))
        assertEquals(listOf(calendar), decodeBoard(prefs).components)
    }

    @Test
    fun lastHandSurvivesRestartWithoutChangingPanoramaAnchor() {
        val prefs = mutablePreferencesOf()
        assertEquals(DialSide.Right, decodeBoard(prefs).lastDialSide)
        val left = BoardSnapshot(
            free = state.copy(rememberViewport = false, viewport = null),
            panorama = PanoramaSnapshot(side = PanoramaSide.Right),
            lastDialSide = DialSide.Left,
        )
        encodeBoard(prefs, left)
        assertEquals(left, decodeBoard(prefs))
        val right = left.copy(mode = BoardMode.Panorama, panorama = PanoramaSnapshot(side = PanoramaSide.Left),
            lastDialSide = DialSide.Right)
        encodeBoard(prefs, right)
        assertEquals(right, decodeBoard(prefs))
        prefs.remove(stringPreferencesKey("last_dial_side"))
        assertEquals(DialSide.Left, decodeBoard(prefs).lastDialSide)
    }
}
