package com.comardom.alcyone.data

import android.content.Context
import android.util.Log
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.comardom.alcyone.board.BoardComponent
import com.comardom.alcyone.board.CalendarMonth
import com.comardom.alcyone.board.ComponentConfiguration
import com.comardom.alcyone.board.ComponentType
import com.comardom.alcyone.board.defaultComponents
import com.comardom.alcyone.board.BoardMode
import com.comardom.alcyone.board.DialSide
import com.comardom.alcyone.board.BoardSnapshot
import com.comardom.alcyone.board.PanoramaSide
import com.comardom.alcyone.board.PanoramaSnapshot
import com.comardom.alcyone.board.FreeBoardSnapshot
import com.comardom.alcyone.board.GridRect
import com.comardom.alcyone.board.GlassAppearance
import com.comardom.alcyone.board.toCalendarGrid
import com.comardom.alcyone.board.Viewport
import com.comardom.alcyone.board.WorldPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.IOException
import java.net.URLDecoder
import java.net.URLEncoder

private val Context.zoomDataStore by preferencesDataStore("zoom_preferences")

// Keep the previous remember setting for upgrades, but use independent free-mode keys.
private val legacyRemember = booleanPreferencesKey("remember_zoom")
private val rememberKey = booleanPreferencesKey("free_remember_viewport")
private val xKey = doublePreferencesKey("free_center_x")
private val yKey = doublePreferencesKey("free_center_y")
private val scaleKey = doublePreferencesKey("free_scale")
private val calendarGridKey = booleanPreferencesKey("free_calendar_grid")
private val layoutKey = stringSetPreferencesKey("free_layout")
private val dragKey = booleanPreferencesKey("free_drag_enabled")
private val snapKey = booleanPreferencesKey("free_viewport_snap")
private val dateKey = intPreferencesKey("free_selected_date")
private val frostedKey = booleanPreferencesKey("free_frosted")
private val calendarGlassColor = intPreferencesKey("calendar_glass_color")
private val calendarGlassOpacity = intPreferencesKey("calendar_glass_opacity")
private val agendaGlassColor = intPreferencesKey("agenda_glass_color")
private val agendaGlassOpacity = intPreferencesKey("agenda_glass_opacity")
private val wallpaperKey = stringPreferencesKey("free_wallpaper")
private val testsKey = booleanPreferencesKey("free_show_test_cards")
private val testCountKey = intPreferencesKey("free_test_card_count")
private val heightsKey = stringSetPreferencesKey("free_test_heights")

private val lastDialSideKey = stringPreferencesKey("last_dial_side")
private val modeKey = stringPreferencesKey("board_mode")
private val agendaSetupKey = booleanPreferencesKey("default_agenda_added")
private val componentsKey = stringPreferencesKey("component_instances")
private val panoramaOrderKey = stringPreferencesKey("panorama_order")
private val panoramaCurrentKey = stringPreferencesKey("panorama_current_id")
private val panoramaSlotKey = longPreferencesKey("panorama_slot")
private val panoramaSideKey = stringPreferencesKey("panorama_side")
private val panoramaScaleKey = doublePreferencesKey("panorama_scale")
private val panoramaScrollKey = stringSetPreferencesKey("panorama_scroll_offsets")

internal class FreeBoardPreferences(context: Context) {
    private val app = context.applicationContext
    private val store = app.zoomDataStore

    suspend fun load(): BoardSnapshot = access.withLock {
        try {
            decodeBoard(store.data.first())
        } catch (error: IOException) {
            Log.w("FreeBoardPreferences", "Could not read board state", error)
            decodeBoard(emptyPreferences())
        }
    }

    fun save(snapshot: BoardSnapshot) {
        // Finish queued commits even if the Activity is recreated or leaves the foreground.
        writeScope.launch {
            access.withLock {
                try {
                    store.edit { encodeBoard(it, snapshot) }
                    val active = snapshot.components.assistantEnabled()
                    if (AssistantJobs.active(app) != active) AssistantJobs.sync(app, active)
                } catch (error: IOException) {
                    Log.w("FreeBoardPreferences", "Could not save board state", error)
                }
            }
        }
    }

    private companion object {
        val access = Mutex()
        val writeScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    }
}

internal fun decodeFreeBoard(prefs: Preferences): FreeBoardSnapshot {
    val remember = prefs[rememberKey] ?: prefs[legacyRemember] ?: true
    val x = prefs[xKey]
    val y = prefs[yKey]
    val scale = prefs[scaleKey]
    val viewport = if (remember && x != null && y != null && scale != null &&
        x.isFinite() && y.isFinite() && scale in 0.05..20.0
    ) Viewport(WorldPoint(x, y), scale) else null

    val layout = prefs[layoutKey].orEmpty().mapNotNull { encoded ->
        val fields = encoded.split('\t')
        if (fields.size != 5 || fields[0].isEmpty()) return@mapNotNull null
        val left = fields[1].toLongOrNull() ?: return@mapNotNull null
        val top = fields[2].toLongOrNull() ?: return@mapNotNull null
        val width = fields[3].toIntOrNull()?.takeIf { it > 0 } ?: return@mapNotNull null
        val height = fields[4].toIntOrNull()?.takeIf { it > 0 } ?: return@mapNotNull null
        if (left > Long.MAX_VALUE - width || top > Long.MAX_VALUE - height) return@mapNotNull null
        fields[0] to GridRect(left, top, width, height)
    }.toMap()

    val heights = prefs[heightsKey].orEmpty().mapNotNull { encoded ->
        val fields = encoded.split('\t')
        if (fields.size != 2 || fields[0].isEmpty()) return@mapNotNull null
        fields[0] to (fields[1].toIntOrNull()?.takeIf { it in 0..120 } ?: return@mapNotNull null)
    }.toMap()

    return FreeBoardSnapshot(
        viewport = viewport,
        rememberViewport = remember,
        layout = layout,
        dragEnabled = prefs[dragKey] ?: true,
        viewportSnapEnabled = prefs[snapKey] ?: false,
        selectedDate = prefs[dateKey],
        frosted = prefs[frostedKey] ?: true,
        wallpaper = prefs[wallpaperKey],
        showTestCards = prefs[testsKey] ?: true,
        testCardCount = prefs[testCountKey]?.coerceIn(1, 5) ?: 5,
        testHeightDeltas = heights,
        calendarGlass = GlassAppearance(prefs[calendarGlassColor]?.takeIf { it in 0..0xFFFFFF } ?: GlassAppearance.Calendar.rgb,
            prefs[calendarGlassOpacity]?.takeIf { it in 0..100 }),
        agendaGlass = GlassAppearance(prefs[agendaGlassColor]?.takeIf { it in 0..0xFFFFFF } ?: GlassAppearance.Agenda.rgb,
            prefs[agendaGlassOpacity]?.takeIf { it in 0..100 }),
    )
}

internal fun encodeFreeBoard(prefs: MutablePreferences, snapshot: FreeBoardSnapshot) {
    prefs[calendarGridKey] = true
    prefs[rememberKey] = snapshot.rememberViewport
    val viewport = snapshot.viewport?.takeIf { snapshot.rememberViewport }
    if (viewport == null) {
        prefs.remove(xKey)
        prefs.remove(yKey)
        prefs.remove(scaleKey)
    } else {
        prefs[xKey] = viewport.center.x
        prefs[yKey] = viewport.center.y
        prefs[scaleKey] = viewport.scale
    }
    prefs[layoutKey] = snapshot.layout.map { (id, rect) ->
        listOf(id, rect.x, rect.y, rect.width, rect.height).joinToString("\t")
    }.toSet()
    prefs[dragKey] = snapshot.dragEnabled
    prefs[snapKey] = snapshot.viewportSnapEnabled
    snapshot.selectedDate?.let { prefs[dateKey] = it } ?: prefs.remove(dateKey)
    prefs[frostedKey] = snapshot.frosted
    prefs[calendarGlassColor] = snapshot.calendarGlass.rgb
    snapshot.calendarGlass.opacity?.let { prefs[calendarGlassOpacity] = it } ?: prefs.remove(calendarGlassOpacity)
    prefs[agendaGlassColor] = snapshot.agendaGlass.rgb
    snapshot.agendaGlass.opacity?.let { prefs[agendaGlassOpacity] = it } ?: prefs.remove(agendaGlassOpacity)
    snapshot.wallpaper?.let { prefs[wallpaperKey] = it } ?: prefs.remove(wallpaperKey)
    prefs[testsKey] = snapshot.showTestCards
    prefs[testCountKey] = snapshot.testCardCount
    prefs[heightsKey] = snapshot.testHeightDeltas.map { (id, height) -> "$id\t$height" }.toSet()
}


internal fun decodeBoard(prefs: Preferences): BoardSnapshot {
    val mode = BoardMode.entries.firstOrNull { it.name == prefs[modeKey] } ?: BoardMode.Free
    val side = PanoramaSide.entries.firstOrNull { it.name == prefs[panoramaSideKey] } ?: PanoramaSide.Left
    val scale = prefs[panoramaScaleKey]?.takeIf { it in 0.4..1.0 } ?: 1.0
    val scrollOffsets = prefs[panoramaScrollKey].orEmpty().mapNotNull { encoded ->
        val fields = encoded.split('\t')
        if (fields.size != 2 || fields[0].isEmpty()) return@mapNotNull null
        fields[0] to (fields[1].toIntOrNull()?.takeIf { it >= 0 } ?: return@mapNotNull null)
    }.toMap()
    val order = prefs[panoramaOrderKey].orEmpty().split('\t').filter { it.isNotEmpty() }.distinct()
    var free = decodeFreeBoard(prefs)
    var components = prefs[componentsKey]?.lineSequence()?.mapNotNull(::decodeComponent)
        ?.distinctBy { it.id }?.toList() ?: defaultComponents(free.selectedDate)
    // Upgrade once. After the first save a detached or deleted agenda stays that way.
    if (prefs[agendaSetupKey] != true) {
        val calendar = components.firstOrNull { it.id == "calendar" && !it.hidden && it.type == ComponentType.Calendar }
        if (calendar != null) {
            val linked = components.firstOrNull {
                (it.configuration as? ComponentConfiguration.Agenda)?.calendarId == calendar.id
            }
            val agenda = linked ?: defaultComponents().last()
            if (linked == null) components = components.toMutableList().apply {
                add(indexOf(calendar) + 1, agenda)
            }
            if (!agenda.hidden) free = free.copy(layout = free.layout - agenda.id)
        }
    }
    val snapshot = BoardSnapshot(
        free = if (prefs[calendarGridKey] == true) free else free.toCalendarGrid(),
        components = components,
        panorama = PanoramaSnapshot(
            order = order,
            currentId = prefs[panoramaCurrentKey],
            slot = prefs[panoramaSlotKey]?.takeIf { it in -Long.MAX_VALUE / 2..Long.MAX_VALUE / 2 } ?: 0L,
            side = side,
            scale = scale,
            scrollOffsets = scrollOffsets,
        ),
        mode = mode,
    )
    val hand = DialSide.entries.firstOrNull { it.name == prefs[lastDialSideKey] }
    return if (hand == null) snapshot else snapshot.copy(lastDialSide = hand)
}

internal fun encodeBoard(prefs: MutablePreferences, snapshot: BoardSnapshot) {
    encodeFreeBoard(prefs, snapshot.free)
    prefs[agendaSetupKey] = true
    prefs[modeKey] = snapshot.mode.name
    prefs[lastDialSideKey] = snapshot.lastDialSide.name
    prefs[componentsKey] = snapshot.components.joinToString("\n", transform = ::encodeComponent)
    prefs[panoramaOrderKey] = snapshot.panorama.order.joinToString("\t")
    snapshot.panorama.currentId?.let { prefs[panoramaCurrentKey] = it } ?: prefs.remove(panoramaCurrentKey)
    prefs[panoramaSlotKey] = snapshot.panorama.slot
    prefs[panoramaSideKey] = snapshot.panorama.side.name
    prefs[panoramaScaleKey] = snapshot.panorama.scale
    prefs[panoramaScrollKey] = snapshot.panorama.scrollOffsets.map { (id, offset) -> "$id\t$offset" }.toSet()
}


internal fun encodeComponent(component: BoardComponent): String {
    val config = component.configuration
    return listOf(
        component.id,
        component.type.name,
        URLEncoder.encode(component.title, "UTF-8"),
        component.hidden.toString(),
        when (config) {
            ComponentConfiguration.Assistant -> ""
            is ComponentConfiguration.Timetable -> config.hideEmpty.toString()
            is ComponentConfiguration.Calendar -> config.month?.key?.toString().orEmpty()
            is ComponentConfiguration.Agenda -> config.calendarId.orEmpty()
        },
        when (config) {
            ComponentConfiguration.Assistant -> ""
            is ComponentConfiguration.Timetable -> "${config.week ?: 0},${config.termStart ?: 0}"
            is ComponentConfiguration.Calendar -> config.selectedDate?.toString().orEmpty()
            is ComponentConfiguration.Agenda -> "${config.date ?: 0},${config.tasksOnly}"
        },
    ).joinToString("\t")
}

internal fun decodeComponent(line: String): BoardComponent? {
    val fields = line.split('\t')
    if (fields.size != 6 || fields[0].isBlank() || ComponentType.entries.none { it.name == fields[1] }) return null
    val title = try {
        URLDecoder.decode(fields[2], "UTF-8")
    } catch (_: IllegalArgumentException) {
        return null
    }
    return BoardComponent(
        id = fields[0],
        title = title.ifBlank { "月历" },
        hidden = fields[3].toBooleanStrictOrNull() ?: false,
        configuration = if (fields[1] == ComponentType.Assistant.name) ComponentConfiguration.Assistant
        else if (fields[1] == ComponentType.Timetable.name) ComponentConfiguration.Timetable(
            fields[4].toBoolean(), fields[5].substringBefore(',').toIntOrNull()?.takeIf { it in 1..52 },
            fields[5].substringAfter(',', "").toIntOrNull()?.takeIf { it > 0 },
        ) else if (fields[1] == ComponentType.Agenda.name) ComponentConfiguration.Agenda(
            fields[4].ifEmpty { null }, fields[5].substringBefore(',').toIntOrNull()?.takeIf { it > 0 },
            fields[5].substringAfter(',').toBoolean(),
        ) else ComponentConfiguration.Calendar(
            month = CalendarMonth.fromKey(fields[4].toIntOrNull()),
            selectedDate = fields[5].toIntOrNull(),
        ),
    )
}
