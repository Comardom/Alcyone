package com.comardom.alcyone.ui.home

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.geometry.Size
import com.comardom.alcyone.ui.DateFlip
import com.comardom.alcyone.ui.plate
import com.comardom.alcyone.render.GLASS_DEPTH_DP
import androidx.compose.ui.platform.LocalDensity
import com.comardom.alcyone.ui.RestingBottom
import com.comardom.alcyone.ui.TargetBottom
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.graphics.Brush
import com.comardom.alcyone.ui.CalendarGlass
import com.comardom.alcyone.ui.gridStroke
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.ui.draw.drawWithContent
import kotlinx.coroutines.flow.filter
import kotlin.math.roundToInt
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import com.comardom.alcyone.calendar.calendarCellHeight
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.comardom.alcyone.board.BoardComponent
import com.comardom.alcyone.board.ComponentConfiguration
import com.comardom.alcyone.data.Reminder
import com.comardom.alcyone.data.agendaEntries
import com.comardom.alcyone.data.withReminder
import com.comardom.alcyone.data.Kind
import com.comardom.alcyone.data.Receipt
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import java.util.GregorianCalendar
import com.comardom.alcyone.calendar.dateKey
import com.comardom.alcyone.data.daysBetween
import com.comardom.alcyone.data.Schedule

private fun dateText(d: Int) = "${d / 10000}年${d / 100 % 100}月${d % 100}日"
internal fun clockText(t: Int) = "%02d:%02d".format(t / 60, t % 60)
internal fun Schedule.timeText(day: Int): String {
    if (start == null) return "全天"
    if (kind == Kind.Task) return clockText(start) + " 截止"
    if (end == null) return clockText(start)
    val from = if (day == date) clockText(start) else "续"
    val to = if (day == endDate) clockText(end) else if (day == lastDay) "24:00" else "跨日"
    return "$from – $to"
}

@Composable
internal fun Agenda(
    dark: Boolean, independent: Boolean, underCalendar: Boolean, panorama: Boolean, confirmationsOnly: Boolean, selected: Int, today: Int, records: List<Schedule>, focusRequest: Int,
    appearance: com.comardom.alcyone.board.GlassAppearance,
    weather: WeatherState,
    select: (Int?) -> Unit, edit: (Schedule, DateFlip?) -> Unit, toggle: (Schedule) -> Unit,
) {
    val glass = remember(dark, appearance) { CalendarGlass(dark, agenda = true, appearance = appearance) }
    val timeline = !panorama && !underCalendar
    val groups = remember(timeline, selected, today, records, confirmationsOnly) {
        if (timeline) com.comardom.alcyone.data.detachedAgenda(selected, today, records, confirmationsOnly)
        else mapOf(selected to agendaEntries(selected, today, records, confirmationsOnly)[selected].orEmpty())
    }
    // Start at the selected day. Earlier groups remain reachable by scrolling back.
    val earlierRows = groups.filterKeys { it < selected }.values.sumOf { it.size + 1 }
    val state = key(timeline, selected, focusRequest, timeline && groups.isEmpty()) {
        rememberLazyListState(initialFirstVisibleItemIndex = earlierRows)
    }
    val showWeather = remember(today, selected) { com.comardom.alcyone.data.weatherInRange(today, selected) }
    val rowCount = groups.values.sumOf { it.size }.coerceAtLeast(1) +
        (if (timeline) groups.keys.count { it != selected } else 0) + (if (underCalendar) 0 else 1) + (if (showWeather) 1 else 0)
    var cellPx by remember { mutableIntStateOf(0) }
    LaunchedEffect(state, cellPx) {
        if (cellPx <= 0) return@LaunchedEffect
        snapshotFlow { state.isScrollInProgress }.filter { !it }.collect {
            val offset = state.firstVisibleItemScrollOffset
            val correction = (offset.toFloat() / cellPx).roundToInt() * cellPx - offset
            if (correction != 0) state.scrollBy(correction.toFloat())
        }
    }
    LazyColumn(
        state = state,
        modifier = Modifier.fillMaxWidth().animateAgendaHeight(glass, panorama)
            .wholeAgendaRows(glass, rowCount) { cellPx = it },
    ) {
        for (day in (groups.keys + selected).sorted()) {
            val rows = groups[day].orEmpty()
            if (day == selected) {
                if (!underCalendar) item("date") {
                    Row(Modifier.scheduleRow(glass), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.weight(1f).fillMaxHeight().padding(horizontal = 14.dp),
                            contentAlignment = Alignment.CenterStart) {
                            Text(dateText(selected) + if (selected == today) " · 今天" else "",
                                style = MaterialTheme.typography.labelLarge, maxLines = 1,
                                fontWeight = FontWeight.Bold, color = glass.ink)
                        }
                        if (independent) {
                            DateButton("", selected, compact = true) { select(it) }
                            TextButton(onClick = { edit(Schedule(date = selected), null) }) { Text("＋") }
                        }
                    }
                }
                if (showWeather) item("weather") { WeatherRow(glass, weather, selected) }
                if (groups.values.all { it.isEmpty() }) item("empty") {
                    Box(Modifier.scheduleRow(glass).padding(horizontal = 14.dp), contentAlignment = Alignment.CenterStart) {
                        Text(if (timeline) "还没有日程" else "这天还没有日程", color = glass.mutedInk, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            } else item("day-$day") {
                Box(Modifier.scheduleRow(glass).padding(horizontal = 14.dp), contentAlignment = Alignment.CenterStart) {
                    Text(dateText(day) + if (day == today) " · 今天" else "", color = glass.ink,
                        style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                }
            }
            items(rows, key = { (item, rule) -> "$day/${item.id}/${rule?.id.orEmpty()}" }) { (item, rule) ->
                ScheduleRow(glass, item, rule, day, today, edit, toggle)
            }
        }
    }
}

// Read the list's natural size inside the animation and expose only settled
// dimensions to the board. Intermediate frames move neighbors without saving them.
private class AgendaHeights {
    var resting = 0
    var target = 0
}

internal fun agendaRows(height: Int, cell: Int) = ((height + cell - 1) / cell).coerceAtLeast(1)

// Round the natural list height before animating. The scroll viewport gets a whole
// number of rows too, so the last row remains reachable at the height limit.
@Composable
private fun Modifier.wholeAgendaRows(glass: CalendarGlass, rowCount: Int, onCell: (Int) -> Unit): Modifier {
    var contentHeight by remember { mutableIntStateOf(0) }
    return drawBehind {
        if (size.height > contentHeight) {
            val top = contentHeight.toFloat()
            drawRect(Brush.verticalGradient(glass.cellColors, startY = top, endY = size.height),
                topLeft = Offset(0f, top), size = size.copy(height = size.height - top))
        }
    }.layout { measurable, constraints ->
        val cell = calendarCellHeight(constraints.maxWidth)
        onCell(cell)
        val limit = minOf((344.dp.roundToPx() / cell).coerceAtLeast(1), rowCount.coerceAtLeast(1)) * cell
        val maxHeight = minOf(constraints.maxHeight, limit)
        val child = measurable.measure(constraints.copy(minHeight = 0, maxHeight = maxHeight))
        val height = (agendaRows(child.height, cell) * cell).coerceIn(constraints.minHeight, constraints.maxHeight)
        layout(child.width, height) { child.place(0, 0) }
    }.onSizeChanged { contentHeight = it.height }
}

@Composable
private fun Modifier.animateAgendaHeight(glass: CalendarGlass, panorama: Boolean): Modifier {
    val heights = remember { AgendaHeights() }
    return layout { measurable, constraints ->
        val child = measurable.measure(constraints)
        if (heights.resting == 0 || child.height == heights.target) heights.resting = child.height
        val edges = if (child.height == heights.target) emptyMap() else mapOf(
            RestingBottom to heights.resting,
            TargetBottom to heights.target,
        )
        layout(child.width, child.height, alignmentLines = edges) { child.place(0, 0) }
    }.drawBehind {
        val extra = (size.height - heights.target).coerceAtLeast(0f)
        if (extra > 0f) {
            val top = if (panorama) 0f else heights.target.toFloat()
            drawRect(Brush.verticalGradient(glass.cellColors, startY = top, endY = top + extra),
                topLeft = Offset(0f, top), size = size.copy(height = extra))
        }
    }.animateContentSize(
        animationSpec = tween(durationMillis = 240, easing = FastOutSlowInEasing),
        alignment = if (panorama) Alignment.BottomStart else Alignment.TopStart,
    )
        .onSizeChanged { heights.target = it.height }
}

// Use the exact rounded pixel height of a date cell, including the divider.
internal fun Modifier.scheduleRow(glass: CalendarGlass, cells: Int = 1) = fillMaxWidth().layout { measurable, constraints ->
    val height = (calendarCellHeight(constraints.maxWidth) * cells).coerceIn(constraints.minHeight, constraints.maxHeight)
    val row = measurable.measure(constraints.copy(minHeight = height, maxHeight = height))
    layout(row.width, row.height) { row.place(0, 0) }
}.background(Brush.verticalGradient(glass.cellColors)).drawWithContent {
    drawContent()
    val stroke = gridStroke()
    // Each adjacent row contributes half the seam centered on the grid boundary.
    drawRect(glass.divider, size = size.copy(height = stroke / 2))
    drawRect(glass.divider, topLeft = Offset(0f, size.height - stroke / 2), size = size.copy(height = stroke / 2))
}

@Composable
private fun ScheduleRow(
    glass: CalendarGlass, item: Schedule, rule: Reminder?, day: Int, today: Int, edit: (Schedule, DateFlip?) -> Unit, toggle: (Schedule) -> Unit,
) {
    val once = rule?.once ?: (item.receipt == Receipt.Once)
    val occurrence = if (once) item.date else day
    val confirm = rule?.confirm ?: (item.receipt != Receipt.None)
    val done = if (rule == null) item.done(day) else confirm && occurrence in rule.confirmations
    val overdue = once && confirm && !done && item.lastDay < today && day == today
    val status = remember(item, rule, day, today) {
        val timestamp = if (rule == null) item.completedAt else rule.confirmations[occurrence]?.takeIf { it > 0 }
        when {
            overdue -> "逾期 ${daysBetween(item.lastDay, today)} 天"
            done && once && timestamp != null -> {
                val date = GregorianCalendar().apply { timeInMillis = timestamp }.dateKey()
                if (date == day) "已完成" else "${date / 100 % 100}月${date % 100}日完成"
            }
            done -> "已完成"
            confirm && day < today -> "未完成"
            rule?.alarm != null -> if (rule.stoppedDay == occurrence) "本轮已停" else rule.alarmLabel()
            rule != null -> rule.repeatLabel()
            item.receipt == Receipt.Daily -> "每日"
            item.persistent -> "长期"
            item.start != null || item.endDate != item.date -> item.timeText(day)
            else -> ""
        }
    }
    val layer = rememberGraphicsLayer()
    var coordinates by remember { mutableStateOf<LayoutCoordinates?>(null) }
    val depth = with(LocalDensity.current) { GLASS_DEPTH_DP.dp.toPx() }
    Row(Modifier.onGloballyPositioned { coordinates = it }
        .drawWithContent {
            layer.record { this@drawWithContent.drawContent() }
            drawLayer(layer)
        }
        .scheduleRow(glass).clickable {
            val node = coordinates
            val source = node?.plate(depth)
            val flip = if (source != null && node != null && node.size.width > 0 && layer.size.width > 0) {
                DateFlip(source, null, glass.cellColors, false, source.width / node.size.width,
                    front = { w, h ->
                        if (layer.size.width > 0 && layer.size.height > 0) {
                            val factor = minOf(w / layer.size.width, h / layer.size.height)
                            val faceWidth = layer.size.width * factor
                            val faceHeight = layer.size.height * factor
                            val x = (w - faceWidth) / 2
                            val y = (h - faceHeight) / 2
                            val fill = Brush.verticalGradient(glass.cellColors, endY = h)
                            // Extend only the glass around the captured row. Text and icons keep their proportions.
                            if (y > 0f) {
                                drawRect(fill, size = Size(w, y))
                                drawRect(fill, topLeft = Offset(0f, y + faceHeight), size = Size(w, y))
                            }
                            if (x > 0f) {
                                drawRect(fill, topLeft = Offset(0f, y), size = Size(x, faceHeight))
                                drawRect(fill, topLeft = Offset(x + faceWidth, y), size = Size(x, faceHeight))
                            }
                            translate(x, y) {
                                scale(factor, pivot = Offset.Zero) { drawLayer(layer) }
                            }
                        }
                    }) {
                    coordinates?.takeIf { it.isAttached && !it.boundsInWindow().isEmpty }?.plate(depth)
                }
            } else null
            edit(item, flip)
        }.padding(end = 12.dp),
        verticalAlignment = Alignment.CenterVertically) {
        if (confirm) {
            Checkbox(done, {
                toggle(if (rule == null) item.toggle(day)
                    else item.withReminder(rule.toggle(occurrence, System.currentTimeMillis())))
            }, modifier = Modifier.semantics {
                contentDescription = item.label + (rule?.minute?.let(::clockText) ?: "") + "回执"
            }, enabled = once || day == today)
        } else if (item.icon == null) {
            Box(Modifier.padding(horizontal = 14.dp).size(7.dp).background(glass.ink, CircleShape))
        } else Spacer(Modifier.width(14.dp))
        item.icon?.let {
            ScheduleSymbol(it, Modifier.padding(end = 8.dp).size(28.dp), description = it.label)
        }
        Column(Modifier.weight(1f).alpha(if (done) .60f else 1f)) {
            if (item.title.isNotBlank() || item.icon == null) {
                Text(item.label, maxLines = 1, overflow = TextOverflow.Ellipsis, color = glass.ink)
            }
            val detail = listOfNotNull(rule?.minute?.let(::clockText),
                if (overdue) "原定 ${dateText(item.date)}" else item.location.takeIf { it.isNotBlank() }
            ).joinToString(" · ")
            if (detail.isNotEmpty()) Text(detail, color = glass.mutedInk, style = MaterialTheme.typography.bodySmall,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (status.isNotEmpty()) Text(status, Modifier.padding(start = 6.dp),
            style = MaterialTheme.typography.bodySmall, color = if (overdue) MaterialTheme.colorScheme.error else glass.mutedInk)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DateButton(label: String, day: Int, compact: Boolean = false, change: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    TextButton(onClick = { open = true }) {
        Text(if (compact) "${day / 100 % 100}/${day % 100}" else label + dateText(day))
    }
    if (open) {
        val utc = java.util.TimeZone.getTimeZone("UTC")
        val initial = GregorianCalendar(utc).apply {
            clear()
            set(day / 10000, day / 100 % 100 - 1, day % 100)
        }.timeInMillis
        val state = rememberDatePickerState(initialSelectedDateMillis = initial, yearRange = 1..9999)
        GlassDialog(onDismissRequest = { open = false }, title = { Text("选择日期") }, contentPadding = 0.dp,
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    DatePicker(state, title = null, headline = null)
                }
            },
            confirmButton = { TextButton({
                state.selectedDateMillis?.let { millis ->
                    change(GregorianCalendar(utc).apply { timeInMillis = millis }.dateKey())
                }
                open = false
            }, enabled = state.selectedDateMillis != null) { Text("确认") } },
            dismissButton = { TextButton({ open = false }) { Text("取消") } })
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TimeButton(minutes: Int?, change: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    TextButton(onClick = { open = true }) { Text(minutes?.let(::clockText) ?: "设时间") }
    if (open) {
        val t = minutes ?: 540
        val state = rememberTimePickerState(t / 60, t % 60, is24Hour = true)
        GlassDialog(onDismissRequest = { open = false }, title = { Text("选择时间") }, contentPadding = 0.dp,
            text = {
                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
                    TimeInput(state)
                }
            },
            confirmButton = { TextButton({ change(state.hour * 60 + state.minute); open = false }) { Text("确认") } },
            dismissButton = { TextButton({ open = false }) { Text("取消") } })
    }
}

@Composable
internal fun AgendaConfig(component: BoardComponent, calendars: List<BoardComponent>, selected: Int,
    save: (BoardComponent) -> Unit, dismiss: () -> Unit) {
    var config by remember { mutableStateOf(component.configuration as ComponentConfiguration.Agenda) }
    var name by remember { mutableStateOf(component.title) }
    GlassDialog(onDismissRequest = dismiss, title = { Text("日程配置") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            OutlinedTextField(name, { name = it }, label = { Text("组件名称") })
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(config.tasksOnly, { config = config.copy(tasksOnly = it) })
                Text("只看需回执")
            }
            Text("跟随月历")
            (listOf(null) + calendars).forEach { cal ->
                TextButton({ config = config.copy(calendarId = cal?.id, date = selected) }) {
                    Text((if (config.calendarId == cal?.id) "✓ " else "") + (cal?.title ?: "独立浏览"))
                }
            }
        }
    }, confirmButton = { TextButton({ save(component.copy(title = name.trim().ifBlank { "日程" }, configuration = config)) }) { Text("保存") } })
}
