package com.comardom.alcyone.ui

import com.comardom.alcyone.data.lunarLabel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.innerShadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import com.comardom.alcyone.render.Plate
import com.comardom.alcyone.render.GLASS_DEPTH_DP
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.comardom.alcyone.board.CalendarMonth
import com.comardom.alcyone.calendar.CalendarDataSource
import com.comardom.alcyone.calendar.CalendarGrid
import com.comardom.alcyone.calendar.MonthStrip
import com.comardom.alcyone.calendar.calendarCellHeight
import com.comardom.alcyone.calendar.calendarHeight
import com.comardom.alcyone.calendar.pagingMonths
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

private val Weekdays = listOf("日", "一", "二", "三", "四", "五", "六")

private class CalendarPageLayout {
    var strip: MonthStrip? = null
    var measuredMonths: List<CalendarMonth> = emptyList()
    var dragOffset by mutableFloatStateOf(0f)
        private set
    var resizePreview by mutableStateOf<CalendarResizePreview?>(null)
        private set
    private var settling: Job? = null

    fun moveTo(offset: Float) {
        val measured = strip
        val clamped = measured?.clampOffset(offset) ?: 0f
        dragOffset = clamped
        val frame = measured?.frame(clamped)
        // Only a change in the integer frame height or target invalidates measurement.
        resizePreview = if (measured != null && frame != null && frame.targetHeight != measured.currentHeight) {
            CalendarResizePreview(measured.currentHeight, frame.targetHeight, frame.height)
        } else null
    }

    fun interruptSettling() {
        settling?.cancel()
        settling = null
    }

    fun settle(
        scope: CoroutineScope,
        target: Int,
        releaseVelocity: Float,
        onFinished: () -> Unit,
    ) {
        val measured = strip ?: return
        interruptSettling()
        val start = dragOffset
        val end = measured.offsetFor(target)
        val distance = end - start
        // A critically damped spring keeps the released page moving and settles without bouncing.
        // Limit excessive velocity near the target so the strip never overshoots it.
        val velocity = if (releaseVelocity * distance > 0f) {
            releaseVelocity.coerceIn(-abs(distance) * 20f, abs(distance) * 20f)
        } else 0f
        settling = scope.launch {
            if (start != end) {
                animate(
                    initialValue = start,
                    targetValue = end,
                    initialVelocity = velocity,
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioNoBouncy,
                        stiffness = Spring.StiffnessMedium,
                        visibilityThreshold = 0.5f,
                    ),
                ) { value, _ -> moveTo(value.coerceIn(minOf(start, end), maxOf(start, end))) }
            }
            // Keep the final page position until the new month replaces this layout.
            moveTo(end)
            onFinished()
        }
    }
}

private data class CalendarResizePreview(val restingHeight: Int, val targetHeight: Int, val height: Int)

@Composable
internal fun CalendarBody(
    modifier: Modifier = Modifier,
    dark: Boolean = isSystemInDarkTheme(),
    title: String,
    grid: CalendarGrid,
    calendarData: CalendarDataSource,
    layoutInfo: BoardLayoutInfo,
    onCreate: (Int, DateFlip?) -> Unit,
    selectedDateKey: Int? = null,
    appearance: com.comardom.alcyone.board.GlassAppearance = com.comardom.alcyone.board.GlassAppearance.Calendar,
    counts: Map<Int, Int> = emptyMap(),
    onMonthChange: (CalendarMonth) -> Unit,
    onSelectDate: (Int) -> Unit,
    onReturnToToday: () -> Unit,
) {
    var returning by remember(grid.month) { mutableStateOf(false) }
    val pages = remember(calendarData, grid.month, returning) {
        calendarData.pagingMonths(grid.month, returning)
    }
    val months = remember(pages) { pages.map { it.month } }
    val current = pages.indexOfFirst { it.month == grid.month }
    val pageLayout = remember(grid.month) { CalendarPageLayout() }
    val changeMonth by rememberUpdatedState(onMonthChange)
    val returnToToday by rememberUpdatedState(onReturnToToday)
    val returnInProgress by rememberUpdatedState(returning)
    val scope = rememberCoroutineScope()
    val todayPulse = remember { Animatable(0f) }
    LaunchedEffect(pageLayout, returning, pages) {
        if (returning) {
            val target = pages.indexOfFirst { it.month == calendarData.currentMonth }
            // The jump may replace a neighboring month. Wait for its actual height.
            while (pageLayout.measuredMonths != months) withFrameNanos { }
            pageLayout.moveTo(0f)
            pageLayout.settle(this, target, 0f) {
                returnToToday()
                returning = false
            }
        }
    }
    val textMeasurer = rememberTextMeasurer(cacheSize = 48)
    val cellTextStyle = LocalTextStyle.current.copy(fontSize = 20.sp)
    val cellTextLayouts = remember(textMeasurer, cellTextStyle) {
        (Weekdays + (1..31).map(Int::toString)).associateWith { label ->
            textMeasurer.measure(AnnotatedString(label), style = cellTextStyle, maxLines = 1, softWrap = false)
        }
    }
    Layout(
        modifier = modifier.fillMaxWidth().clipToBounds().pointerInput(grid.month) {
            coroutineScope {
                val velocity = VelocityTracker()
                try {
                    detectVerticalDragGestures(
                        onDragStart = {
                            // Grabbing an in-flight page continues from its current visual position.
                            if (!returnInProgress) pageLayout.interruptSettling()
                            velocity.resetTracking()
                        },
                        onVerticalDrag = { change, delta ->
                            change.consume()
                            if (!returnInProgress) {
                                velocity.addPosition(change.uptimeMillis, change.position)
                                pageLayout.moveTo(pageLayout.dragOffset + delta)
                            }
                        },
                        onDragCancel = { if (!returnInProgress) pageLayout.settle(this, current, 0f) {} },
                        onDragEnd = {
                            if (returnInProgress) return@detectVerticalDragGestures
                            val strip = pageLayout.strip
                            val releaseVelocity = velocity.calculateVelocity().y
                            val target = strip?.targetIndex(
                                offset = pageLayout.dragOffset,
                                velocity = releaseVelocity,
                                distanceThreshold = minOf(64.dp.toPx(), strip.currentHeight * 0.20f),
                                velocityThreshold = 800.dp.toPx(),
                                minimumFlick = 8.dp.toPx(),
                            ) ?: current
                            pageLayout.settle(this, target, releaseVelocity) {
                                if (target != current) changeMonth(pages[target].month)
                            }
                        },
                    )
                } finally {
                    pageLayout.interruptSettling()
                    pageLayout.moveTo(0f)
                }
            }
        },
        content = {
            for ((index, page) in pages.withIndex()) {
                key(page.month.key) {
                    val active = index == current
                    MonthPage(
                        modifier = if (active) Modifier else Modifier.clearAndSetSemantics {},
                        dark = dark,
                        appearance = appearance,
                        title = title,
                        grid = page,
                        counts = counts,
                        layoutInfo = layoutInfo,
                        onCreate = onCreate,
                        selectedDate = if (returning && page.month == calendarData.currentMonth) calendarData.todayKey
                            else grid.selectionFor(page, selectedDateKey),
                        cellTextLayouts = cellTextLayouts,
                        todayPulse = { todayPulse.value },
                        interactive = active && !returning,
                        onSelectDate = onSelectDate,
                        onReturnToToday = {
                            pageLayout.interruptSettling()
                            pageLayout.moveTo(0f)
                            if (grid.month == calendarData.currentMonth) {
                                returnToToday()
                                scope.launch {
                                    todayPulse.snapTo(1f)
                                    todayPulse.animateTo(0f, tween(420, easing = LinearOutSlowInEasing))
                                }
                            } else returning = true
                        },
                    )
                }
            }
        },
    ) { measurables, constraints ->
        val children = measurables.map { it.measure(constraints.copy(minHeight = 0)) }
        val strip = MonthStrip(children.map { it.height }, current)
        pageLayout.strip = strip
        pageLayout.measuredMonths = months
        val resize = pageLayout.resizePreview
        val preview = if (resize != null && resize.restingHeight != strip.currentHeight) {
            val frame = strip.frame(pageLayout.dragOffset)
            CalendarResizePreview(strip.currentHeight, frame.targetHeight, frame.height)
        } else resize
        val height = (preview?.height ?: strip.currentHeight).coerceIn(constraints.minHeight, constraints.maxHeight)
        val edges = if (preview == null || preview.targetHeight == strip.currentHeight) emptyMap() else mapOf(
            RestingBottom to strip.currentHeight,
            TargetBottom to preview.targetHeight,
        )
        layout(constraints.maxWidth, height, alignmentLines = edges) {
            val offset = strip.clampOffset(pageLayout.dragOffset).roundToInt()
            children.forEachIndexed { index, child ->
                val y = strip.topOf(index) + offset
                if (y < height && y + child.height > 0) child.placeWithLayer(0, y)
            }
        }
    }
}

@Composable
private fun MonthPage(
    modifier: Modifier,
    dark: Boolean,
    appearance: com.comardom.alcyone.board.GlassAppearance,
    title: String,
    grid: CalendarGrid,
    selectedDate: Int,
    layoutInfo: BoardLayoutInfo,
    onCreate: (Int, DateFlip?) -> Unit,
    counts: Map<Int, Int>,
    cellTextLayouts: Map<String, TextLayoutResult>,
    todayPulse: () -> Float,
    interactive: Boolean,
    onSelectDate: (Int) -> Unit,
    onReturnToToday: () -> Unit,
) {
    val days = remember(grid) { grid.weeks.flatten() }
    val weekdayLayouts = remember(cellTextLayouts) { Weekdays.map(cellTextLayouts::getValue) }
    val dayLayouts = remember(days, cellTextLayouts) { days.map { cellTextLayouts.getValue(it.number.toString()) } }
    var labels by remember(days) { mutableStateOf<List<String>>(emptyList()) }
    LaunchedEffect(days) {
        labels = withContext(Dispatchers.Default) { days.map { lunarLabel(it.key) } }
    }
    val measurer = rememberTextMeasurer(cacheSize = 56)
    val small = LocalTextStyle.current.copy(fontSize = 10.sp, lineHeight = 11.sp)
    val subtitles = remember(labels, measurer, small) {
        labels.map { measurer.measure(AnnotatedString(it), style = small, maxLines = 1, softWrap = false) }
    }
    val recessedIndex = days.indexOfFirst { it.inCurrentMonth && it.key == grid.todayKey && it.key != selectedDate }
    val glass = remember(dark, appearance) { CalendarGlass(dark, appearance = appearance) }
    val ink = glass.ink
    val mutedInk = glass.mutedInk
    val cellColors = glass.cellColors
    val selectedColors = if (dark) listOf(Color(0xFFF472B6), Color(0xFFEC4899), Color(0xFFE44A8E))
        else listOf(Color(0xFF7198F0), Color(0xFF628CED), Color(0xFF5B82EB))
    val adjacentMonthBrush = SolidColor(
        if (dark) Color.White.copy(alpha = 0.035f)
        else Color(0xFFC3B9B2).copy(alpha = 0.18f),
    )
    val todayBrush = SolidColor(Color.Black.copy(alpha = if (dark) 0.08f else 0.04f))
    val divider = glass.divider

    Layout(
        modifier = modifier.fillMaxWidth().selectableGroup().drawWithCache {
            val width = size.width.roundToInt()
            val rowHeight = calendarCellHeight(width).toFloat()
            val edges = (0..7).map { columnEdge(width, it).toFloat() }
            val normalBrushes = (0 until grid.rowCount).map { row ->
                Brush.verticalGradient(cellColors, startY = row * rowHeight, endY = (row + 1) * rowHeight)
            }
            val selectedRow = days.indexOfFirst { it.key == selectedDate } / 7 + 2
            val selectedBrush = Brush.verticalGradient(
                selectedColors, startY = selectedRow * rowHeight, endY = (selectedRow + 1) * rowHeight,
            )
            val stroke = gridStroke()

            // The title, weekday and date rows share the same background treatment.
            onDrawBehind {
                drawRect(normalBrushes[0], size = Size(size.width, rowHeight))
                fun cell(index: Int, text: TextLayoutResult, brush: Brush, color: Color, pulse: Float = 0f) {
                    val row = index / 7 + 1
                    val column = index % 7
                    val left = edges[column]
                    val top = row * rowHeight
                    val cellWidth = edges[column + 1] - left
                    drawRect(brush, Offset(left, top), Size(cellWidth, rowHeight))
                    if (pulse > 0f) {
                        drawRect(Color.White.copy(alpha = pulse * 0.36f), Offset(left, top), Size(cellWidth, rowHeight))
                    }
                    drawCenteredText(text, color, left, top, cellWidth, rowHeight)
                }
                weekdayLayouts.forEachIndexed { index, text -> cell(index, text, normalBrushes[1], mutedInk) }
                days.forEachIndexed { index, day ->
                    val selected = day.key == selectedDate
                    val brush = when {
                        selected -> selectedBrush
                        index == recessedIndex -> todayBrush
                        day.inCurrentMonth -> normalBrushes[index / 7 + 2]
                        else -> adjacentMonthBrush
                    }
                    val color = when {
                        selected -> Color(0xFF101018)
                        day.inCurrentMonth -> ink
                        else -> mutedInk
                    }
                    val pulse = if (selected && day.key == grid.todayKey) todayPulse() else 0f
                    cell(index + 7, dayLayouts[index], brush, color, pulse)
                    subtitles.getOrNull(index)?.let { subtitle ->
                        val column = index % 7
                        drawLunar(subtitle, color, (edges[column] + edges[column + 1]) / 2,
                            (index / 7 + 2.5f) * rowHeight, rowHeight)
                    }
                    if (day.key in counts) {
                        drawCircle(color, rowHeight * .034f, Offset(
                            edges[index % 7 + 1] - rowHeight * .14f,
                            (index / 7 + 2.14f) * rowHeight,
                        ))
                    }
                }
                for (column in 1 until 7) {
                    val x = edges[column]
                    val top = rowHeight
                    drawLine(divider, Offset(x, top), Offset(x, size.height), stroke)
                }
                for (row in 1 until grid.rowCount) {
                    val y = row * rowHeight
                    drawLine(divider, Offset(0f, y), Offset(size.width, y), stroke)
                }
            }
        },
        content = {
            Box(
                modifier = if (interactive) Modifier.clickable(onClickLabel = "回到今天", onClick = onReturnToToday) else Modifier,
                contentAlignment = Alignment.Center,
            ) {
                Text("$title · ${grid.month.year}年${grid.month.month}月", color = ink, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (recessedIndex >= 0) {
                Box(Modifier.innerShadow(
                    shape = RectangleShape,
                    shadow = Shadow(
                        radius = 3.dp,
                        color = Color.Black.copy(alpha = if (dark) 0.32f else 0.18f),
                        offset = DpOffset(0.dp, 2.dp),
                    ),
                ))
            }
            if (interactive) {
                val create by rememberUpdatedState(onCreate)
                val depth = with(LocalDensity.current) { GLASS_DEPTH_DP.dp.toPx() }
                for ((index, day) in days.withIndex()) {
                    key(day.key) {
                        val target = remember { DateTarget() }
                        val open by rememberUpdatedState {
                            val node = target.coordinates
                            create(day.key, node?.plate(depth)?.let {
                                DateFlip(it, dayLayouts[index], selectedColors, day.key in counts,
                                    it.width / node.size.width, lunar = subtitles.getOrNull(index)) {
                                    target.coordinates?.takeIf { current ->
                                        current.isAttached && !current.boundsInWindow().isEmpty
                                    }?.plate(depth)
                                }
                            })
                        }
                        Box(
                            Modifier.onPlaced { target.coordinates = it }.pointerInput(day.key, layoutInfo) {
                                awaitEachGesture {
                                    val down = awaitFirstDown(false, PointerEventPass.Initial)
                                    if (down.isConsumed || currentEvent.changes.size != 1) return@awaitEachGesture
                                    layoutInfo.datePress = down.id
                                    try {
                                        val timeout = viewConfiguration.longPressTimeoutMillis
                                        // Watch the final pass too: the calendar or board may have
                                        // claimed this pointer for paging, panning or a pinch.
                                        val cancelled = withTimeoutOrNull(timeout) {
                                            while (true) {
                                                val event = awaitPointerEvent(PointerEventPass.Initial)
                                                val change = event.changes.singleOrNull() ?: break
                                                if (change.id != down.id || change.isConsumed) break
                                                if ((change.position - down.position).getDistance() >= viewConfiguration.touchSlop) break
                                                if (!change.pressed) {
                                                    // An up exactly at the deadline can beat the timer.
                                                    if (change.uptimeMillis - down.uptimeMillis >= timeout) {
                                                        change.consume()
                                                        open()
                                                    }
                                                    break
                                                }
                                                awaitPointerEvent(PointerEventPass.Final)
                                                if (change.isConsumed) break
                                            }
                                            true
                                        }
                                        if (cancelled == null) {
                                            open()
                                            // Do not let the release trigger a second selection.
                                            do {
                                                val event = awaitPointerEvent(PointerEventPass.Initial)
                                                event.changes.forEach { it.consume() }
                                            } while (event.changes.any { it.pressed })
                                        }
                                    } finally {
                                        if (layoutInfo.datePress == down.id) layoutInfo.datePress = null
                                    }
                                }
                            }.selectable(day.key == selectedDate, role = Role.RadioButton) { onSelectDate(day.key) }
                                .semantics {
                                    contentDescription = day.label + labels.getOrNull(index).orEmpty() + (counts[day.key]?.let { "，${it}项日程" } ?: "")
                                    onLongClick("新建日程") { open(); true }
                                },
                        )
                    }
                }
            }
        },
    ) { measurables, constraints ->
        val width = constraints.maxWidth
        val rowHeight = calendarCellHeight(width)
        val titlePlaceable = measurables.first().measure(Constraints.fixed(width, rowHeight))
        fun cellConstraints(index: Int): Constraints {
            val column = index % 7
            return Constraints.fixed(columnEdge(width, column + 1) - columnEdge(width, column), rowHeight)
        }
        val shadow = if (recessedIndex >= 0) measurables[1].measure(cellConstraints(recessedIndex)) else null
        val firstDate = if (shadow != null) 2 else 1
        val touchTargets = if (interactive) days.indices.map { index ->
            measurables[firstDate + index].measure(cellConstraints(index))
        } else emptyList()
        layout(width, calendarHeight(width, grid.rowCount)) {
            titlePlaceable.place(0, 0)
            shadow?.place(columnEdge(width, recessedIndex % 7), (recessedIndex / 7 + 2) * rowHeight)
            touchTargets.forEachIndexed { index, placeable ->
                placeable.place(columnEdge(width, index % 7), (index / 7 + 2) * rowHeight)
            }
        }
    }
}

private fun columnEdge(width: Int, column: Int): Int =
    (width * column / 7.0).roundToInt()

private fun DrawScope.drawCenteredText(
    text: TextLayoutResult,
    color: Color,
    left: Float,
    top: Float,
    width: Float,
    height: Float,
) {
    val position = Offset(left + (width - text.size.width) / 2f, top + (height - text.size.height) / 2f)
    if (text.size.width > width || text.size.height > height) {
        clipRect(left, top, left + width, top + height) { drawText(text, color = color, topLeft = position) }
    } else {
        drawText(text, color = color, topLeft = position)
    }
}

internal class CalendarGlass(
    val dark: Boolean, agenda: Boolean = false,
    appearance: com.comardom.alcyone.board.GlassAppearance = if (agenda) com.comardom.alcyone.board.GlassAppearance.Agenda else com.comardom.alcyone.board.GlassAppearance.Calendar,
) {
    val ink = if (dark) Color(0xFFF0F0F0) else Color(0xFF332B30)
    val mutedInk = if (dark) Color(0xFFA5B1AD) else Color(0xFF625661)
    private val tint = Color(0xFF000000.toInt() or appearance.rgb)
    private val opacity = appearance.opacityPercent(dark, agenda) / 100f
    private val sheen = if (dark) .4f else .6f
    val cellColors = listOf(tint.copy(alpha = opacity),
        tint.copy(alpha = opacity * (sheen + (1f - sheen) * opacity)))
    val divider = if (dark) Color.White.copy(alpha = 0.16f) else Color(0xFF463743).copy(alpha = 0.16f)
}

private class DateTarget {
    var coordinates: LayoutCoordinates? = null

}

internal fun LayoutCoordinates.plate(depth: Float): Plate? {
    val node = this.takeIf { it.isAttached } ?: return null
    val a = node.localToWindow(Offset.Zero)
    val b = node.localToWindow(Offset(node.size.width.toFloat(), node.size.height.toFloat()))
    if (b.x <= a.x || b.y <= a.y) return null
    return Plate((a.x + b.x) / 2, (a.y + b.y) / 2, b.x - a.x, b.y - a.y, depth * (b.x - a.x) / node.size.width)
}

internal fun DrawScope.drawLunar(label: TextLayoutResult, ink: Color, x: Float, y: Float, cell: Float) {
    val center = Offset(x, y + cell * .315f)
    val factor = minOf(1f, cell * .27f / label.size.height, cell * .94f / label.size.width)
    scale(factor, pivot = center) {
        drawText(label, ink.copy(alpha = ink.alpha * .78f),
            center - Offset(label.size.width / 2f, label.size.height / 2f))
    }
}
