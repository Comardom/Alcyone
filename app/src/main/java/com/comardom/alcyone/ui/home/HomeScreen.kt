package com.comardom.alcyone.ui.home

import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.rememberCoroutineScope
import com.comardom.alcyone.data.Schedule
import com.comardom.alcyone.data.clockPlans
import com.comardom.alcyone.data.outstandingOnce
import com.comardom.alcyone.data.ScheduleRepository
import kotlinx.coroutines.launch
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.asPaddingValues
import com.comardom.alcyone.data.TimetableStore
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.draw.blur
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.comardom.alcyone.board.BOARD_COLUMNS
import com.comardom.alcyone.calendar.calendarCellHeight
import com.comardom.alcyone.board.selectedDay
import com.comardom.alcyone.board.BoardComponent
import com.comardom.alcyone.board.ComponentConfiguration
import com.comardom.alcyone.board.centeredRect
import com.comardom.alcyone.board.nearestVacant
import com.comardom.alcyone.board.withoutComponent
import com.comardom.alcyone.calendar.CalendarDataSource
import com.comardom.alcyone.board.BoardMode
import com.comardom.alcyone.board.BoardSnapshot
import com.comardom.alcyone.board.PanoramaSide
import com.comardom.alcyone.board.panoramaHosts
import com.comardom.alcyone.board.PanoramaSnapshot
import com.comardom.alcyone.board.DialZoom
import com.comardom.alcyone.board.DialAxis
import com.comardom.alcyone.board.FreeBoardSnapshot
import com.comardom.alcyone.board.GridPosition
import com.comardom.alcyone.data.FreeBoardPreferences
import com.comardom.alcyone.data.AssistantJobs
import com.comardom.alcyone.data.assistantEnabled
import com.comardom.alcyone.board.center
import com.comardom.alcyone.board.bottom
import com.comardom.alcyone.board.resizeCard
import com.comardom.alcyone.board.testCardBounds
import com.comardom.alcyone.board.snapViewport
import com.comardom.alcyone.board.focusAt
import com.comardom.alcyone.board.Viewport
import com.comardom.alcyone.board.ViewportEdge
import com.comardom.alcyone.board.ViewportSnap
import com.comardom.alcyone.ui.BoardCard
import com.comardom.alcyone.ui.CardDrag
import com.comardom.alcyone.ui.FlipPlayback
import com.comardom.alcyone.ui.BoardWallpaper
import com.comardom.alcyone.ui.BoardLayoutInfo
import com.comardom.alcyone.ui.DialBar
import com.comardom.alcyone.ui.DialButton
import com.comardom.alcyone.board.DialSide
import com.comardom.alcyone.ui.CalendarBody
import com.comardom.alcyone.ui.FreeBoardLayout
import com.comardom.alcyone.ui.PanoramaBoard
import com.comardom.alcyone.ui.boardBackdrop
import com.comardom.alcyone.ui.rememberBoardBackdrop
import com.comardom.alcyone.ui.DialProtrusion
import java.util.GregorianCalendar
import java.util.Calendar
import java.util.UUID
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

@Composable
internal fun HomeScreen(
    dark: Boolean,
    wallpapers: List<BoardWallpaper>,
    isDebuggable: Boolean,
    store: FreeBoardPreferences,
    board: Deferred<BoardSnapshot>,
    courses: Deferred<TimetableStore>,
    onReady: () -> Unit,
    themeButton: @Composable () -> Unit,
) {
    val context = LocalContext.current.applicationContext
    var restored by remember(board) { mutableStateOf<Pair<BoardSnapshot, TimetableStore>?>(null) }
    LaunchedEffect(board) {
        val snapshot = board.await()
        restored = snapshot to courses.await()
        withContext(Dispatchers.IO) {
            val enabled = snapshot.components.assistantEnabled()
            if (enabled || AssistantJobs.active(context)) AssistantJobs.sync(context, enabled)
        }
    }
    val (initial, timetable) = restored ?: return
    BoardScreen(dark, wallpapers, isDebuggable, initial, timetable, onReady, store::save, themeButton)
}

@Composable
private fun BoardScreen(
    dark: Boolean,
    wallpapers: List<BoardWallpaper>,
    isDebuggable: Boolean,
    initial: BoardSnapshot,
    timetable: TimetableStore,
    onReady: () -> Unit,
    persist: (BoardSnapshot) -> Unit,
    themeButton: @Composable () -> Unit,
) {
    val displayPrefs = LocalContext.current.getSharedPreferences("display", android.content.Context.MODE_PRIVATE)
    var presentation by remember { mutableStateOf(displayPrefs.getBoolean("presentation", true)) }
    val showDebug = isDebuggable && !presentation
    var saved by remember { mutableStateOf(initial.free) }
    var panorama by remember { mutableStateOf(initial.panorama) }
    var mode by remember { mutableStateOf(initial.mode) }
    var components by remember { mutableStateOf(initial.components) }
    var viewport by remember { mutableStateOf(initial.free.viewport ?: Viewport()) }
    var centerOnFirstLayout by remember { mutableStateOf(initial.free.viewport == null) }
    val panoramaScroll = remember { mutableMapOf<String, ScrollState>() }
    val scalePercent by remember {
        derivedStateOf { ((if (mode == BoardMode.Free) viewport.scale else panorama.scale) * 100).roundToInt() }
    }
    var dialSide by remember { mutableStateOf(initial.lastDialSide) }
    fun snapshot() = BoardSnapshot(saved, panorama, mode, components, dialSide)
    fun persistBoard() = persist(snapshot())
    fun rememberHand(side: DialSide) {
        if (dialSide != side) {
            dialSide = side
            persistBoard()
        }
    }

    fun commitPanorama(next: PanoramaSnapshot) {
        if (next != panorama) {
            panorama = next
            persistBoard()
        }
    }
    fun commit(next: FreeBoardSnapshot) {
        if (next != saved) {
            saved = next
            persistBoard()
        }
    }

    var dialZoom by remember { mutableStateOf<DialZoom?>(null) }
    var panoramaDialActive by remember { mutableStateOf(false) }
    var menuExpanded by remember { mutableStateOf(false) }
    var managerOpen by remember { mutableStateOf(false) }
    var aiSettings by remember { mutableStateOf(false) }
    var clockSchedule by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }
    var alarmProbeOpen by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    var configuringId by remember { mutableStateOf<String?>(null) }
    var deletingId by remember { mutableStateOf<String?>(null) }
    var calendarData by remember { mutableStateOf(CalendarDataSource()) }
    fun refreshCalendar(now: Calendar = GregorianCalendar()) {
        val refreshed = calendarData.refreshed(now)
        if (refreshed !== calendarData) calendarData = refreshed
        // A persisted following calendar can have been closed since the previous month.
        val updated = components.map { instance ->
            val config = instance.configuration as? ComponentConfiguration.Calendar ?: return@map instance
            instance.copy(configuration = refreshed.reconcileFollowingMonth(config))
        }
        if (updated != components) {
            components = updated
            persistBoard()
        }
    }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (isActive) {
                val now = GregorianCalendar()
                refreshCalendar(now)
                // Check on each minute boundary, including midnight, and immediately on resume.
                delay(60_000L - Math.floorMod(now.timeInMillis, 60_000L))
            }
        }
    }
    var screenSizePx by remember { mutableStateOf(IntSize.Zero) }
    val layoutInfo = remember { BoardLayoutInfo() }
    var touchBarHeightPx by remember { mutableIntStateOf(0) }
    var settingsOpen by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    val density = LocalDensity.current
    fun touchBarHeightDp() = with(density) { touchBarHeightPx.toDp().value.toDouble() }
    var cardDrag by remember { mutableStateOf<CardDrag?>(null) }
    var snapPreview by remember { mutableStateOf<ViewportSnap?>(null) }
    var snappedEdges by remember { mutableStateOf(emptyList<ViewportEdge>()) }
    fun resolveSnap(viewport: Viewport): ViewportSnap {
        val size = layoutInfo.viewSizeDp
        return snapViewport(
            viewport, layoutInfo.worldBounds, size.width.toDouble(), size.height.toDouble(),
            unitDp = layoutInfo.unitDp, bottomInsetDp = touchBarHeightDp(),
        )
    }
    LaunchedEffect(snappedEdges) {
        if (snappedEdges.isNotEmpty()) {
            delay(1600)
            snappedEdges = emptyList()
        }
    }
    fun currentViewport() = viewport

    fun updateViewport(next: Viewport) {
        viewport = next
    }

    fun persistViewport() {
        commit(saved.withViewport(viewport))
    }

    fun savePositions(positions: Map<String, GridPosition>) {
        val updated = layoutInfo.positions.mapValues { (id, rect) ->
            positions[id]?.let { rect.copy(x = it.x, y = it.y) } ?: rect
        }
        commit(saved.copy(layout = saved.layout + updated).withViewport(viewport))
    }

    fun resizeTestCard(id: String, delta: Int) {
        if (cardDrag != null || dialZoom != null || panoramaDialActive) return
        val relevantLayout = if (mode == BoardMode.Free) layoutInfo.positions else saved.layout
        val rect = relevantLayout[id]
        val previous = saved.testHeightDeltas[id] ?: 0
        val newDelta = (previous + delta).coerceIn(0, 10)
        if (newDelta == previous) return
        val resized = if (rect == null) emptyMap() else resizeCard(relevantLayout, id, rect.height + newDelta - previous)
        commit(saved.copy(
            layout = saved.layout + resized,
            testHeightDeltas = saved.testHeightDeltas + (id to newDelta),
        ))
    }
    // Re-selecting the same date is also a request to bring it back into view.
    val focusRequests = remember { androidx.compose.runtime.mutableStateMapOf<String, Int>() }
    fun requestDateFocus(id: String) {
        focusRequests[id] = (focusRequests[id] ?: 0) + 1
    }
    fun updateCalendar(id: String, transform: (ComponentConfiguration.Calendar) -> ComponentConfiguration.Calendar) {
        requestDateFocus(id)
        val updated = components.map { instance ->
            if (instance.id != id) instance else {
                val existing = instance.configuration as ComponentConfiguration.Calendar
                instance.copy(configuration = transform(existing))
            }
        }
        if (updated != components) {
            components = updated
            persistBoard()
        }
    }
    val availableSelection = wallpapers.firstOrNull { it.name == saved.wallpaper }
    val wallpaper = availableSelection ?: if (dark) BoardWallpaper.Dusk else BoardWallpaper.Dawn
    val backdrop = rememberBoardBackdrop(dark, wallpaper, saved.frosted, MaterialTheme.colorScheme.surfaceVariant, onReady)

    val context = LocalContext.current
    val repository = remember { ScheduleRepository(context) }
    val records by repository.records.collectAsState(emptyList())
    LaunchedEffect(repository) {
        try {
            repository.restoreClockQueue()
        } catch (error: java.io.IOException) {
            android.util.Log.w("ClockQueue", "Could not read alarm queue", error)
        }
    }
    var deletedClockId by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }
    var draft by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<Schedule?>(null) }
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var flip by remember { mutableStateOf<com.comardom.alcyone.ui.DateFlip?>(null) }
    val editingSchedule = draft != null
    var closing by remember { mutableStateOf(false) }
    var slowdown by androidx.compose.runtime.saveable.rememberSaveable { mutableIntStateOf(1) }
    val playback = remember(flip, slowdown) { FlipPlayback(slowdown) }
    fun finishEditor() {
        draft = null
        flip = null
        closing = false
    }
    fun closeEditor() {
        if (flip == null) finishEditor() else if (!closing) {
            playback.paused = false
            playback.skip = false
            closing = true
        }
    }
    fun write(item: Schedule, delete: Boolean = false) {
        if (busy) return
        val hadClock = records.any { it.id == item.id && it.clockPlans().isNotEmpty() }
        busy = true
        scope.launch {
            try {
                if (!repository.save(item, delete, fromEditor = draft?.id == item.id)) {
                    android.widget.Toast.makeText(context, "日程已保存，请检查通知和闹钟权限，部分提醒未生效", android.widget.Toast.LENGTH_LONG).show()
                }
                if (draft?.id == item.id) {
                    if (delete) deletedClockId = item.id
                    else if (item.clockPlans().isNotEmpty() || hadClock) {
                        clockSchedule = item.id
                    }
                    closeEditor()
                }
            } catch (_: java.io.IOException) {
                android.widget.Toast.makeText(context, "日程保存失败，请重试", android.widget.Toast.LENGTH_LONG).show()
            } finally { busy = false }
        }
    }
    val weather = remember { WeatherState(context.applicationContext) }
    val hasTimetable = components.any { it.configuration is ComponentConfiguration.Timetable }
    LaunchedEffect(hasTimetable) {
        com.comardom.alcyone.data.CourseActivityStore(context.applicationContext).present(hasTimetable)
    }
    val hosts = remember(components) { panoramaHosts(components) }
    val cards = remember(
        records, components, calendarData, dark, showDebug,
        saved.showTestCards, saved.testCardCount, saved.testHeightDeltas, saved.calendarGlass, saved.agendaGlass,
    ) {
        buildList {
            for (component in components.filterNot { it.hidden }) {
                when (val config = component.configuration) {
                    ComponentConfiguration.Assistant -> {
                        add(BoardCard(component.id, component.title, tile = {
                            BoardTile("AI", "日程助手")
                        }) {
                            AssistantCard(com.comardom.alcyone.ui.CalendarGlass(dark, appearance = saved.agendaGlass),
                                calendarData.todayKey)
                        })
                    }
                    is ComponentConfiguration.Timetable -> {
                        add(BoardCard(component.id, component.title, tile = {
                            val table = timetable.selected(config.termStart, calendarData.todayKey)
                            val week = config.week ?: table.week(calendarData.todayKey)
                            BoardTile("第${week.coerceIn(1, table.weeks)}周", component.title)
                        }) {
                            TimetableCard(component, timetable, calendarData.todayKey, com.comardom.alcyone.ui.CalendarGlass(dark, appearance = saved.calendarGlass),
                                configure = { configuringId = component.id },
                                changeTerm = { start ->
                                    components = components.map { if (it.id == component.id)
                                        it.copy(configuration = config.copy(termStart = start, week = null)) else it }
                                    persistBoard()
                                },
                                changeWeek = { week ->
                                    components = components.map { if (it.id == component.id)
                                        it.copy(configuration = config.copy(week = week,
                                            termStart = week?.let { timetable.selected(config.termStart, calendarData.todayKey).start })) else it }
                                    persistBoard()
                                })
                        })
                    }
                    is ComponentConfiguration.Agenda -> {
                        val day = config.selectedDay(components, calendarData)
                        val visible = if (config.tasksOnly) records.filter { it.requiresReceipt } else records
                        fun attached(): Boolean {
                            return if (mode == BoardMode.Panorama) {
                                component.id in hosts
                            } else {
                                val parent = components.find { it.id == config.calendarId && !it.hidden }
                                val upper = parent?.let { saved.layout[it.id] }
                                val lower = saved.layout[component.id]
                                upper != null && lower != null && upper.x == lower.x && upper.bottom == lower.y
                            }
                        }
                        add(BoardCard(component.id, component.title, below = config.calendarId, tile = {
                            if (mode == BoardMode.Free && !attached()) {
                                BoardTile("${visible.size} 项", "全部日程")
                            } else {
                                val count = visible.count {
                                    it.onDay(day) || (day == calendarData.todayKey &&
                                        (it.overdue(day) || it.outstandingOnce(day)))
                                }
                                BoardTile("$count 项", "${day / 100 % 100}月${day % 100}日")
                            }
                        }) {
                            Agenda(dark, config.calendarId == null, attached(), mode == BoardMode.Panorama, config.tasksOnly, day, calendarData.todayKey, visible,
                                focusRequest = focusRequests[config.calendarId ?: component.id] ?: 0,
                                appearance = saved.agendaGlass,
                                weather = weather,
                                select = { date ->
                                val link = config.calendarId
                                if (link == null) {
                                    requestDateFocus(component.id)
                                    components = components.map {
                                        if (it.id == component.id) it.copy(configuration = config.copy(date = date)) else it
                                    }
                                    persistBoard()
                                } else updateCalendar(link) { cal ->
                                    if (date == null) ComponentConfiguration.Calendar()
                                    else {
                                        val grid = calendarData.grid(cal.month)
                                        val month = if (grid.selectedDate(date) == date) grid.month
                                            else com.comardom.alcyone.board.CalendarMonth.fromKey(date / 100)
                                        cal.copy(month = month, selectedDate = date)
                                    }
                                }
                            }, edit = { item, origin -> flip = origin; draft = item }, toggle = { write(it) })
                        })
                    }
                    is ComponentConfiguration.Calendar -> {
                        val grid = calendarData.grid(config.month)
                        val counts = if (records.isEmpty()) emptyMap() else ((-2..2).map { grid.month.plusMonths(it) } + calendarData.currentMonth)
                            .flatMap { calendarData.grid(it).weeks.flatten() }
                            .map { it.key }.distinct().associateWith { date -> records.count { it.onDay(date) } }
                            .filterValues { it > 0 }
                        add(BoardCard(component.id, component.title, tile = {
                            val date = if (grid.month == calendarData.currentMonth) grid.todayKey else grid.selectedDate(config.selectedDate)
                            BoardTile((date % 100).toString(), "${date / 10000}年${date / 100 % 100}月", component.title)
                        }) {
                            CalendarBody(
                                dark = dark,
                                title = component.title,
                                grid = grid,
                                calendarData = calendarData,
                                selectedDateKey = config.selectedDate,
                                appearance = saved.calendarGlass,
                                counts = counts,
                                layoutInfo = layoutInfo,
                                onCreate = { date, origin ->
                                    flip = origin
                                    updateCalendar(component.id) { it.copy(month = grid.month, selectedDate = date) }
                                    draft = Schedule(date = date)
                                },
                                onMonthChange = { month ->
                                    updateCalendar(component.id) { calendarData.changeMonth(it, month) }
                                },
                                onSelectDate = { selected ->
                                    updateCalendar(component.id) { it.copy(month = grid.month, selectedDate = selected) }
                                },
                                onReturnToToday = {
                                    refreshCalendar()
                                    updateCalendar(component.id) { ComponentConfiguration.Calendar() }
                                },
                            )
                        })
                    }
                }
            }
            if (showDebug && saved.showTestCards) {
                for ((index, label) in ('A'..'E').take(saved.testCardCount).withIndex()) {
                    val id = "test-${label.lowercaseChar()}"
                    val heightDelta = saved.testHeightDeltas[id] ?: 0
                    add(BoardCard(id, "调试卡 $label", tile = { BoardTile(label.toString()) }, fixtureIndex = index, fixtureBaseRows = calendarData.grid(null).rowCount, heightDelta = heightDelta) {
                        Surface(
                            modifier = Modifier.fillMaxSize(),
                            color = MaterialTheme.colorScheme.surface.copy(.42f),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text("调试卡 $label")
                                    Row {
                                        TextButton(onClick = { resizeTestCard(id, -1) }, enabled = heightDelta > 0) {
                                            Text("缩矮")
                                        }
                                        TextButton(onClick = { resizeTestCard(id, 1) }, enabled = heightDelta < 10) {
                                            Text("增高")
                                        }
                                    }
                                }
                            }
                        }
                    })
                }
            }
        }
    }

    fun availableIds(): List<String> {
        val hosted = panoramaHosts(components)
        return components.filterNot { it.hidden || it.id in hosted }.map { it.id } +
        if (showDebug && saved.showTestCards) ('A'..'E').take(saved.testCardCount).map { "test-${it.lowercaseChar()}" } else emptyList()

    }

    fun locateComponent(id: String) {
        if (mode == BoardMode.Free) {
            val rect = layoutInfo.positions[id] ?: saved.layout[id] ?: return
            updateViewport(Viewport(rect.center))
            persistViewport()
        } else {
            val current = panorama.reconcile(availableIds())
            val order = current.activeOrder(availableIds())
            val index = order.indexOf(panoramaHosts(components)[id] ?: id)
            if (index >= 0) commitPanorama(current.jumpTo(current.slot + index - order.indexOf(current.currentId), availableIds()))
        }
        managerOpen = false
    }

    fun addCard(agenda: ComponentConfiguration.Agenda? = null, courses: Boolean = false, assistant: Boolean = false) {
        val id = "card-${UUID.randomUUID()}"
        val base = if (assistant) "AI 助手" else if (courses) "课程表" else if (agenda == null) "月历" else "日程"
        var title = base
        var number = 1
        while (components.any { it.title == title }) title = "$base ${++number}"
        val component = BoardComponent(id, title, configuration = if (assistant) ComponentConfiguration.Assistant else if (courses) ComponentConfiguration.Timetable() else agenda ?: ComponentConfiguration.Calendar())
        val columns = BOARD_COLUMNS
        val rows = if (assistant) ASSISTANT_ROWS else if (courses) timetable.selected(null).rows else if (agenda != null) {
            val unit = calendarCellHeight(screenSizePx.width)
            (with(density) { 344.dp.roundToPx() } / unit).coerceAtLeast(1)
        } else calendarData.grid(null).rowCount
        val existing = saved.layout + if (mode == BoardMode.Free) layoutInfo.positions else emptyMap()
        val target = agenda?.calendarId?.let { existing[it] }?.let { it.copy(y = it.bottom, height = rows) }
            ?: centeredRect(viewport.center, columns, rows)
        val rect = nearestVacant(target, existing.values)
        components = components + component
        saved = saved.copy(layout = existing + (id to rect))
        panorama = panorama.reconcile(availableIds())
        if (mode == BoardMode.Free) {
            updateViewport(Viewport(rect.center))
            saved = saved.withViewport(viewport)
        } else {
            val order = panorama.activeOrder(availableIds())
            panorama = panorama.jumpTo(panorama.slot + order.indexOf(panoramaHosts(components)[id] ?: id) - order.indexOf(panorama.currentId), availableIds())
        }
        persistBoard()
        managerOpen = false
    }

    fun updateComponent(component: BoardComponent) {
        components = components.map { if (it.id == component.id) component else it }
        panorama = panorama.reconcile(availableIds())
        persistBoard()
    }

    fun deleteComponent(id: String) {
        val snapshot = snapshot().withoutComponent(id, calendarData)
        saved = snapshot.free
        panorama = snapshot.panorama
        components = snapshot.components
        focusRequests.remove(id)
        panoramaScroll.remove(id)
        panorama = panorama.reconcile(availableIds())
        persistBoard()
    }

    val panoramaCards = remember(cards, hosts) {
        val byHost = cards.mapNotNull { card -> hosts[card.id]?.let { it to card } }.toMap()
        cards.filterNot { it.id in hosts }.map { card ->
            val agenda = byHost[card.id] ?: return@map card
            card.copy(content = {
                Column {
                    card.content()
                    key(agenda.id) { agenda.content() }
                }
            })
        }
    }
    val pageIds = panoramaCards.map { it.id }
    val resolvedPanorama = panorama.copy(currentId = hosts[panorama.currentId] ?: panorama.currentId)
        .reconcile(pageIds)
    LaunchedEffect(mode, pageIds) {
        if (mode == BoardMode.Panorama) commitPanorama(resolvedPanorama)
    }

    fun changeMode(next: BoardMode) {
        if (next == mode) return
        if (mode == BoardMode.Free) saved = saved.withViewport(viewport)
        else panorama = panorama.copy(scrollOffsets = panorama.scrollOffsets + panoramaScroll.mapValues { it.value.value })
        panorama = resolvedPanorama.copy(scrollOffsets = panorama.scrollOffsets)
        snapPreview = null
        snappedEdges = emptyList()
        mode = next
        persistBoard()
    }

    Box(
        Modifier.fillMaxSize().onSizeChanged { screenSizePx = it }
            .boardBackdrop(backdrop),
    ) {
        val boardSurface = if (menuExpanded) Modifier.fillMaxSize().blur(12.dp) else Modifier.fillMaxSize()
        if (mode == BoardMode.Free) {
            FreeBoardLayout(
                cards = cards,
                backdrop = backdrop,
                viewport = ::currentViewport,
                dialZoom = { dialZoom },
                layoutInfo = layoutInfo,
                savedLayout = saved.layout,
                cardDrag = { cardDrag },
                snappedEdges = { snapPreview?.edges ?: snappedEdges },
                touchBarHeightPx = { touchBarHeightPx },
                viewportEnabled = { dialZoom == null && draft == null },
                dragEnabled = { saved.dragEnabled && dialZoom == null },
                onPreview = { cardDrag = it },
                onDrop = ::savePositions,
                onTransform = { next ->
                    if (dialZoom == null) {
                        snappedEdges = emptyList()
                        snapPreview = null
                        updateViewport(next)
                    }
                },
                onPanEnd = { completed ->
                    val hadPreview = snapPreview != null
                    snapPreview = null
                    if (completed && hadPreview && saved.viewportSnapEnabled && dialZoom == null) {
                        val snap = resolveSnap(currentViewport())
                        updateViewport(snap.viewport)
                        snappedEdges = snap.edges
                    }
                    persistViewport()
                },
                onPan = { delta, cellPx ->
                    if (dialZoom == null) {
                        snappedEdges = emptyList()
                        val moved = currentViewport().panBy(delta.x.toDouble(), delta.y.toDouble(), cellPx)
                        updateViewport(moved)
                        snapPreview = if (saved.viewportSnapEnabled) resolveSnap(moved) else null
                    }
                },
                modifier = boardSurface.onGloballyPositioned {
                    if (centerOnFirstLayout) {
                        val calendar = components.firstOrNull { !it.hidden }?.let { layoutInfo.positions[it.id] }
                            ?: layoutInfo.positions.values.firstOrNull()
                        if (calendar != null) {
                            val below = cards.firstOrNull { it.below == "calendar" }
                                ?.let { layoutInfo.positions[it.id] }
                            val stack = if (calendar == layoutInfo.positions["calendar"] && below != null &&
                                below.x == calendar.x && below.y == calendar.bottom
                            ) calendar.copy(height = calendar.height + below.height) else calendar
                            updateViewport(Viewport(stack.center))
                            centerOnFirstLayout = false
                        } else if (cards.isEmpty()) {
                            centerOnFirstLayout = false
                        }
                    }
                    val registered = components.map { it.id }.toSet() + ('A'..'E').map { "test-${it.lowercaseChar()}" }
                    val measured = (saved.layout + layoutInfo.positions).filterKeys { it in registered }
                    if (measured != saved.layout) commit(saved.copy(layout = measured))
                    if (!centerOnFirstLayout && saved.rememberViewport && saved.viewport == null) persistViewport()
                },
            )
        } else {
            PanoramaBoard(
                cards = panoramaCards,
                state = resolvedPanorama,
                onSelect = { slot -> commitPanorama(panorama.reconcile(pageIds).jumpTo(slot, pageIds)) },
                onSwipe = { direction ->
                    val current = panorama.reconcile(pageIds)
                    commitPanorama(current.jumpTo(current.slot + direction, pageIds))
                },
                inputEnabled = { !panoramaDialActive },
                scrollStates = panoramaScroll,
                onScrollOffsets = { offsets ->
                    val next = panorama.copy(scrollOffsets = panorama.scrollOffsets + offsets)
                    if (panoramaDialActive) panorama = next else commitPanorama(next)
                },
                modifier = boardSurface.padding(
                    top = WindowInsets.safeDrawing.asPaddingValues().calculateTopPadding(),
                    bottom = with(density) { touchBarHeightPx.toDp() },
                ),
            )
        }
        if (cards.isEmpty()) {
            TextButton(onClick = { managerOpen = true }, modifier = Modifier.align(Alignment.Center)) {
                Text("添加组件")
            }
        }
        flip?.let { opening ->
            val scale = if (mode == BoardMode.Free) viewport.scale else panorama.scale
            if (editingSchedule && scale >= com.comardom.alcyone.board.TILE_SCALE) {
                // Placement and zoom invalidate the opening along with the board.
                key(scale, opening) {
                    com.comardom.alcyone.ui.DateOpening(opening, playback, backdrop, Modifier.matchParentSize())
                }
            }
        }
        draft?.let { item ->
            ScheduleEditor(
                original = item,
                floating = editingSchedule,
                barHeight = touchBarHeightPx,
                boardScale = if (mode == BoardMode.Free) viewport.scale else panorama.scale,
                existing = records.any { it.id == item.id },
                backdrop = backdrop,
                busy = busy || closing,
                side = dialSide,
                onSideChange = ::rememberHand,
                save = { value, delete -> if (!closing) write(value, delete) },
                dismiss = { if (!busy) closeEditor() },
                flip = flip,
                playback = playback,
                closing = closing,
                closed = ::finishEditor,
            )
        }
        val calendar = components.firstOrNull { !it.hidden && it.configuration is ComponentConfiguration.Calendar }
        val order = resolvedPanorama.activeOrder(pageIds)
        val currentIndex = order.indexOf(resolvedPanorama.currentId)
        BoardFan(
            backdrop = backdrop, expanded = menuExpanded, barHeight = touchBarHeightPx, panorama = mode == BoardMode.Panorama,
            canLocate = calendar != null, canMoveEarlier = currentIndex > 0,
            canMoveLater = currentIndex in 0 until order.lastIndex,
            dismiss = { menuExpanded = false },
        ) { action ->
            menuExpanded = false
            when (action) {
                FanAction.Free -> changeMode(BoardMode.Free)
                FanAction.Panorama -> changeMode(BoardMode.Panorama)
                FanAction.Components -> managerOpen = true
                FanAction.Calendar -> calendar?.let { locateComponent(it.id) }
                FanAction.Settings -> settingsOpen = true
                FanAction.Create -> {
                    draft = Schedule(date = calendarData.todayKey)
                }
                FanAction.Earlier -> commitPanorama(resolvedPanorama.reorderCurrent(-1, pageIds))
                FanAction.Later -> commitPanorama(resolvedPanorama.reorderCurrent(1, pageIds))
            }
        }
        Column(
            Modifier.align(Alignment.BottomCenter).then(if (editingSchedule) Modifier.imePadding() else Modifier),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (!editingSchedule && mode == BoardMode.Free) ViewportSnapMessage(showDebug, { snapPreview }, { snappedEdges })
            DialBar(
                frosted = saved.frosted,
                modifier = Modifier.onSizeChanged {
                    // The exposed arc is allowed to overlap the card; snap to the flat edge.
                    touchBarHeightPx = it.height - with(density) { DialProtrusion.roundToPx() }
                },
                onStart = { side ->
                    if (menuExpanded) {
                        menuExpanded = false
                        false
                    } else if (closing || busy || dialZoom != null || cardDrag != null || panoramaDialActive) {
                        false
                    } else if (mode == BoardMode.Panorama) {
                        panoramaDialActive = true
                        dialSide = side
                        panorama = panorama.reconcile(pageIds).copy(
                            side = if (side == DialSide.Left) PanoramaSide.Left else PanoramaSide.Right,
                        )
                        true
                    } else {
                        val target = focusAt(currentViewport(), layoutInfo.dialBounds, side == DialSide.Left, layoutInfo.unitDp)
                        rememberHand(side)
                        dialZoom = DialZoom(viewport.scale, target)
                        true
                    }
                },
                onTravel = { travel ->
                    if (mode == BoardMode.Panorama && panoramaDialActive) {
                        val before = panorama.scale
                        panorama = panorama.zoom(travel)
                        DialAxis.Panorama.travel(before, panorama.scale)
                    } else {
                        dialZoom?.let { zoom ->
                            val viewport = currentViewport()
                            val focus = if (travel > 0 && viewport.scale < 1.0 && zoom.target != null) {
                                focusAt(viewport, layoutInfo.dialBounds, dialSide == DialSide.Left, layoutInfo.unitDp)
                                    ?: zoom.target
                            } else {
                                zoom.target
                            }
                            val updated = zoom.copy(target = focus)
                            dialZoom = updated
                            val next = updated.apply(viewport, travel)
                            updateViewport(next)
                            DialAxis.Free.travel(viewport.scale, next.scale)
                        } ?: 0.0
                    }
                },
                onEnd = {
                    if (panoramaDialActive) {
                        panoramaDialActive = false
                        persistBoard()
                    } else {
                        dialZoom = null
                        persistViewport()
                    }
                },
            ) {
                DialButton(scalePercent, backdrop, menuOpen = if (editingSchedule) null else menuExpanded,
                    dismissEditor = editingSchedule) {
                    if (editingSchedule) {
                        if (!busy) closeEditor()
                    } else if (cardDrag == null && dialZoom == null && !panoramaDialActive) {
                        menuExpanded = !menuExpanded
                    }
                }
            }
        }
        if (showDebug && flip != null && slowdown > 1) {
            FlipControls(playback, closing, Modifier.align(Alignment.TopCenter))
        }
    }
    var bridgeOpen by remember { mutableStateOf(false) }
    if (settingsOpen) BoardSettings(
        onClose = { settingsOpen = false },
        appearance = {
            SettingSwitch("磨砂画板", saved.frosted) { commit(saved.copy(frosted = it)) }
            WallpaperSetting(wallpapers, availableSelection) { commit(saved.copy(wallpaper = it?.name)) }
            if (isDebuggable) SettingRow("明暗主题") { themeButton() }
            GlassAppearanceSetting("月历玻璃", saved.calendarGlass, dark, false, backdrop) {
                commit(saved.copy(calendarGlass = it))
            }
            GlassAppearanceSetting("日程玻璃", saved.agendaGlass, dark, true, backdrop) {
                commit(saved.copy(agendaGlass = it))
            }
        },
        gestures = {
            SettingSwitch("长按拖动", saved.dragEnabled) { commit(saved.copy(dragEnabled = it)) }
            SettingSwitch("视野贴边", saved.viewportSnapEnabled) { commit(saved.copy(viewportSnapEnabled = it)) }
            SettingSwitch("视野记忆", saved.rememberViewport) {
                commit(saved.copy(rememberViewport = it).withViewport(viewport))
            }
        },
    ) {
        SettingsGroup("AI 与同步") {
            DropdownMenuItem(text = { Text("Muse 同步") }, onClick = { bridgeOpen = true })
            DropdownMenuItem(text = { Text("AI 服务 · API 配置") }, onClick = {
                settingsOpen = false
                aiSettings = true
            })
        }
        SettingsGroup("日程") {
            DropdownMenuItem(text = { Text("系统时钟 · 发送与核对") }, onClick = {
                settingsOpen = false
                clockSchedule = ""
            })
        }
        SettingsGroup("天气") { WeatherSettings(weather) }
        if (isDebuggable) SettingSwitch("演示模式", presentation) { enabled ->
            presentation = enabled
            displayPrefs.edit().putBoolean("presentation", enabled).apply()
            if (enabled) slowdown = 1
        }
        if (showDebug) {
            SettingsGroup("画板调试") {
                SettingSwitch("显示调试卡", saved.showTestCards) { commit(saved.copy(showTestCards = it)) }
                if (mode == BoardMode.Free) DropdownMenuItem(
                    text = { Text("布置接缝测试") },
                    onClick = {
                        val reference = components.firstOrNull { !it.hidden }
                        reference?.let { layoutInfo.positions[it.id] }?.let { calendar ->
                            val fixture = ('A'..'E').mapIndexed { index, label ->
                                val position = when (label) {
                                    'A' -> calendar.copy(y = calendar.bottom)
                                    'E' -> calendar.copy(y = calendar.bottom + calendar.height + 1)
                                    else -> testCardBounds(calendar, index)
                                }
                                "test-${label.lowercaseChar()}" to position
                            }.toMap()
                            updateViewport(Viewport(calendar.center, 0.55))
                            commit(saved.copy(
                                layout = saved.layout + fixture,
                                testHeightDeltas = emptyMap(),
                                showTestCards = true,
                                testCardCount = 5,
                            ).withViewport(viewport))
                        }
                        settingsOpen = false
                    },
                )
                if (mode == BoardMode.Panorama) {
                    for ((count, label) in listOf(1 to "两页循环测试", 2 to "三页循环测试", 5 to "恢复全部调试卡")) {
                        DropdownMenuItem(
                            text = { Text(label) },
                            onClick = {
                                commit(saved.copy(testCardCount = count, showTestCards = true))
                                commitPanorama(panorama.reconcile(availableIds()))
                                settingsOpen = false
                            },
                        )
                    }
                }
            }
            SettingsGroup("日程调试") {
                SettingRow("日期翻转") {
                    var expanded by remember { mutableStateOf(false) }
                    val speeds = mapOf(1 to "正常", 5 to "5 倍慢放", 20 to "20 倍慢放")
                    Box {
                        TextButton(onClick = { expanded = true }) { Text(speeds.getValue(slowdown)) }
                        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                            for ((factor, label) in speeds) {
                                DropdownMenuItem(
                                    text = { Text(if (factor == slowdown) "✓ $label" else label) },
                                    onClick = {
                                        slowdown = factor
                                        expanded = false
                                    },
                                )
                            }
                        }
                    }
                }
                DropdownMenuItem(text = { Text("系统闹钟测试") }, onClick = { alarmProbeOpen = true })
            }
        }
    }
    BridgeSettings(timetable, repository, bridgeOpen) { bridgeOpen = false }
    if (aiSettings) AnalysisSettings { aiSettings = false }
    if (draft == null) deletedClockId?.let { id ->
        DeletedClockCleanup(id, close = { deletedClockId = null }, review = {
            deletedClockId = null
            clockSchedule = id
        })
    }
    if (draft == null) clockSchedule?.let { id ->
        ClockTransfers(records, id) { clockSchedule = null }
    }
    WeatherController(weather, calendarData.todayKey, components.any { !it.hidden && it.configuration is ComponentConfiguration.Agenda })
    if (showDebug && alarmProbeOpen) SystemAlarmProbe { alarmProbeOpen = false }
    if (managerOpen && configuringId == null && deletingId == null) {
        ComponentManager(
            components = components,
            currentMonth = calendarData.currentMonth,
            onAddAssistant = { addCard(assistant = true) },
            onAddTimetable = { addCard(courses = true) },
            onAddCalendar = { addCard() },
            onAddAgenda = { addCard(ComponentConfiguration.Agenda(it)) },
            onLocate = ::locateComponent,
            onConfigure = { configuringId = it },
            onVisibility = { id ->
                components.firstOrNull { it.id == id }?.let { updateComponent(it.copy(hidden = !it.hidden)) }
            },
            onDelete = { deletingId = it },
            onDismiss = { managerOpen = false },
        )
    }
    components.firstOrNull { it.id == configuringId }?.let { component ->
        if (component.configuration is ComponentConfiguration.Timetable) {
            TimetableSettings(component, timetable, { updateComponent(it); configuringId = null }, { configuringId = null })
        } else if (component.configuration is ComponentConfiguration.Agenda) {
            AgendaConfig(component, components.filter { it.configuration is ComponentConfiguration.Calendar },
                component.configuration.selectedDay(components, calendarData), { updateComponent(it); configuringId = null }, { configuringId = null })
        } else CalendarConfigurationDialog(
            component = component,
            calendarData = calendarData,
            onSave = {
                updateComponent(it)
                configuringId = null
            },
            onDismiss = { configuringId = null },
        )
    }
    components.firstOrNull { it.id == deletingId }?.let { component ->
        GlassDialog(
            onDismissRequest = { deletingId = null },
            title = { Text("删除 ${component.title}？") },
            text = { Text("此组件的显示配置和布局位置会被删除。") },
            confirmButton = {
                TextButton(onClick = {
                    deleteComponent(component.id)
                    deletingId = null
                }) { Text("删除") }
            },
            dismissButton = { TextButton(onClick = { deletingId = null }) { Text("取消") } },
        )
    }

}

@Composable
private fun ViewportSnapMessage(
    isDebuggable: Boolean,
    preview: () -> ViewportSnap?,
    snappedEdges: () -> List<ViewportEdge>,
) {
    val currentPreview = preview()
    val edges = currentPreview?.edges ?: snappedEdges()
    val sides = edges.joinToString("、") { edge ->
        when (edge) {
            ViewportEdge.Left -> "左"
            ViewportEdge.Right -> "右"
            ViewportEdge.Top -> "上"
            ViewportEdge.Bottom -> "下"
        }
    }
    val message = when {
        sides.isNotEmpty() && currentPreview != null -> "松手贴${sides}边"
        sides.isNotEmpty() -> "已贴${sides}边"
        isDebuggable && currentPreview != null ->
            currentPreview.nearestDistanceDp?.let { "距最近可贴边缘 ${it.roundToInt()} dp" } ?: "当前没有可贴的边缘"
        else -> null
    }
    if (message != null) {
        Surface(
            modifier = Modifier.padding(bottom = 8.dp),
            shape = MaterialTheme.shapes.small,
            color = MaterialTheme.colorScheme.secondaryContainer,
        ) {
            Text(message, Modifier.padding(horizontal = 12.dp, vertical = 6.dp))
        }
    }
}
