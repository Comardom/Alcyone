package com.comardom.alcyone.ui

import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.key
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.comardom.alcyone.board.PanoramaSide
import com.comardom.alcyone.board.PanoramaSnapshot
import com.comardom.alcyone.board.panoramaPages
import com.comardom.alcyone.board.panoramaTransitions
import com.comardom.alcyone.calendar.calendarCellHeight
import kotlinx.coroutines.flow.filterNotNull
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
internal fun PanoramaBoard(
    cards: List<BoardCard>,
    state: PanoramaSnapshot,
    onSelect: (Long) -> Unit,
    onSwipe: (Int) -> Unit,
    inputEnabled: () -> Boolean,
    scrollStates: MutableMap<String, ScrollState>,
    onScrollOffsets: (Map<String, Int>) -> Unit,
    modifier: Modifier = Modifier,
) {
    val ids = cards.map { it.id }
    val currentState = state.reconcile(ids)
    val order = currentState.activeOrder(ids)
    var visibleSlot by remember(order) { mutableLongStateOf(currentState.slot) }
    val motion = remember(order, currentState.slot) { Animatable(0f) }
    val inTransit = visibleSlot != currentState.slot
    LaunchedEffect(motion) {
        if (inTransit) {
            motion.animateTo(1f, tween(135, easing = FastOutLinearInEasing))
            motion.animateTo(2f, tween(205, easing = LinearOutSlowInEasing))
            visibleSlot = currentState.slot
        }
    }
    val visibleState = currentState.jumpTo(visibleSlot, ids)
    val cardById = cards.associateBy { it.id }
    val select = rememberUpdatedState(onSelect)
    val swipe = rememberUpdatedState(onSwipe)
    val enabled = rememberUpdatedState { !inTransit && inputEnabled() }
    val saveScrollOffsets = rememberUpdatedState(onScrollOffsets)
    for (id in ids) scrollStates.getOrPut(id) { ScrollState(currentState.scrollOffsets[id] ?: 0) }
    LaunchedEffect(ids) {
        snapshotFlow {
            if (ids.any { scrollStates.getValue(it).isScrollInProgress }) null
            else ids.associateWith { scrollStates.getValue(it).value }
        }.collect { offsets ->
            if (offsets != null) saveScrollOffsets.value(offsets)
        }
    }

    BoxWithConstraints(modifier.clipToBounds()) {
        val pageWidthPx = (constraints.maxWidth * 0.95f).roundToInt().coerceAtLeast(1)
        val cell = calendarCellHeight(pageWidthPx)
        val baseWidth = with(LocalDensity.current) { pageWidthPx.toDp() }
        // The page itself can be taller than the visible area. Settle its outer
        // scroll on the same row boundaries used by the calendar and agenda.
        for (id in ids) {
            val scroll = scrollStates.getValue(id)
            LaunchedEffect(scroll, cell) {
                snapshotFlow {
                    if (scroll.isScrollInProgress || scroll.maxValue == Int.MAX_VALUE) null
                    else scroll.value to scroll.maxValue
                }.filterNotNull().collect { (offset, max) ->
                    val aligned = ((offset.toFloat() / cell).roundToInt() * cell).coerceIn(0, max)
                    if (aligned != offset) scroll.scrollTo(aligned)
                }
            }
        }
        val remaining = maxWidth - baseWidth * currentState.scale.toFloat()
        Column(Modifier.fillMaxSize().pointerInput(motion) {
                var distance = 0f
                detectHorizontalDragGestures(
                    onDragStart = { distance = 0f },
                    onHorizontalDrag = { change, amount ->
                        if (enabled.value()) {
                            distance += amount
                            change.consume()
                        }
                    },
                    onDragEnd = {
                        if (enabled.value() && abs(distance) >= 24.dp.toPx()) {
                            swipe.value(if (distance < 0f) 1 else -1)
                        }
                        distance = 0f
                    },
                    onDragCancel = { distance = 0f },
                )
            }) {
            if (order.size > 1) {
                val towardLeft = currentState.side == PanoramaSide.Left
                val offset = if (towardLeft) -1 else 1
                val index = order.indexOf(visibleState.currentId).coerceAtLeast(0)
                val neighbor = order[Math.floorMod(index + offset, order.size)]
                PanoramaNavigationHint(
                    towardLeft = towardLeft,
                    title = cardById.getValue(neighbor).title,
                    availableWidth = remaining,
                    onClick = {
                        if (enabled.value()) select.value(visibleState.slot + offset)
                    },
                )
            }
            val transitions = panoramaTransitions(
                panoramaPages(visibleState, ids, 1.0),
                panoramaPages(currentState, ids, 1.0),
            )
            Layout(
                modifier = Modifier.weight(1f).fillMaxWidth().clipToBounds()
                    .then(if (inTransit) Modifier.clearAndSetSemantics {}.pointerInput(Unit) {
                        awaitPointerEventScope {
                            while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
                        }
                    } else Modifier),
                content = {
                    for (transition in transitions) {
                        val page = transition.page
                        val card = cardById.getValue(page.id)
                        val active = page.slot == visibleState.slot
                        key(page.slot, page.id) {
                            val scroll = scrollStates.getValue(card.id)
                            val previewAction: () -> Unit = {
                                if (enabled.value()) select.value(page.slot)
                            }
                            Box(
                                modifier = if (active) Modifier.fillMaxSize() else {
                                    Modifier.fillMaxSize().clearAndSetSemantics {
                                        contentDescription = "${card.title}预览"
                                        onClick { previewAction(); true }
                                    }
                                },
                                contentAlignment = Alignment.BottomCenter,
                            ) {
                                var pageHeight by remember { mutableIntStateOf(0) }
                                Column(Modifier.fillMaxSize().onSizeChanged { pageHeight = it.height }) {
                                    Spacer(Modifier.weight(1f).fillMaxWidth().clipToBounds()
                                        .panoramaGrid { pageHeight })
                                    Column(Modifier.fillMaxWidth()
                                        .wholePanoramaViewport()
                                        .panoramaGlass().verticalScroll(scroll, enabled = active)) {
                                        if (card.fixtureIndex == null) {
                                            Box(Modifier.fillMaxWidth()) { card.content() }
                                        } else {
                                            val cardHeight = with(LocalDensity.current) { (cell * (card.fixtureBaseRows + card.heightDelta)).toDp() }
                                            Box(Modifier.fillMaxWidth().height(cardHeight)) { card.content() }
                                        }
                                    }
                                }
                                if (!active) {
                                    // Only this overlay receives the preview's touch; underlying controls stay inert.
                                    Box(Modifier.matchParentSize().clickable(onClick = previewAction))
                                }
                            }
                        }
                    }
                },
            ) { measurables, constraints ->
                val scale = currentState.scale.toFloat()
                val basePx = (constraints.maxWidth * 0.95f).roundToInt().coerceAtLeast(1)
                val contentHeight = (constraints.maxHeight / scale).roundToInt().coerceAtLeast(1)
                val children = measurables.map { it.measure(Constraints.fixed(basePx, contentHeight)) }
                // Use the same absolute rounded boundaries for every occurrence so neighboring pages meet.
                layout(constraints.maxWidth, constraints.maxHeight) {
                    val progress = motion.value
                    for ((index, child) in children.withIndex()) {
                        val transition = transitions[index]
                        val x = transition.leftAt(progress)
                        val left = (x * constraints.maxWidth).roundToInt()
                        val right = ((x + transition.page.width) * constraints.maxWidth).roundToInt()
                        if (right <= 0 || left >= constraints.maxWidth) continue
                        // Anchor the scaled page to the Touch Bar edge even when rounding its height.
                        child.placeWithLayer(left, constraints.maxHeight - child.height) {
                            transformOrigin = TransformOrigin(0f, 1f)
                            scaleX = (right - left).toFloat() / child.width
                            scaleY = scale
                        }
                    }
                }
            }
        }
    }
}


/** The hint marks the hidden neighbor at the anchored physical edge. */
@Composable
private fun PanoramaNavigationHint(
    towardLeft: Boolean,
    title: String,
    availableWidth: Dp,
    onClick: () -> Unit,
) {
    val color = MaterialTheme.colorScheme.onSurfaceVariant
    val arrowWidth = 24.dp
    val density = LocalDensity.current
    val textMeasurer = rememberTextMeasurer()
    val textStyle = MaterialTheme.typography.bodyMedium
    fun titleWidth(fontSize: Int): Dp {
        val measured = textMeasurer.measure(
            text = AnnotatedString(title),
            style = textStyle.copy(fontSize = fontSize.sp),
            maxLines = 1,
            softWrap = false,
        )
        return with(density) { measured.size.width.toDp() }
    }

    BoxWithConstraints(Modifier.fillMaxWidth().height(32.dp)) {
        // Reserve the full minimum-size label before expanding into the preview's extra space.
        val minimumWidth = arrowWidth + titleWidth(10)
        val width = availableWidth.coerceAtLeast(minimumWidth).coerceAtMost(maxWidth)
        val textWidth = (width - arrowWidth).coerceAtLeast(0.dp)
        val fontSize = (16 downTo 10).firstOrNull { titleWidth(it) <= textWidth } ?: 10
        Row(
            modifier = Modifier
                .align(if (towardLeft) AbsoluteAlignment.CenterLeft else AbsoluteAlignment.CenterRight)
                .width(width)
                .height(32.dp)
                .clickable(onClick = onClick)
                .clearAndSetSemantics {
                    contentDescription = if (towardLeft) "上一页：$title" else "下一页：$title"
                    onClick { onClick(); true }
                },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = if (towardLeft) Arrangement.Absolute.Left else Arrangement.Absolute.Right,
        ) {
            @Composable
            fun Arrow() {
                Canvas(Modifier.width(arrowWidth).height(24.dp)) {
                    val direction = if (towardLeft) -1f else 1f
                    val half = 7.dp.toPx()
                    val wing = 4.5.dp.toPx()
                    val stroke = 1.8.dp.toPx()
                    val tip = Offset(center.x + half * direction, center.y)
                    val tail = Offset(center.x - half * direction, center.y)
                    val base = tip.x - wing * direction
                    drawLine(color, tail, tip, stroke, StrokeCap.Round)
                    drawLine(color, Offset(base, center.y - wing), tip, stroke, StrokeCap.Round)
                    drawLine(color, Offset(base, center.y + wing), tip, stroke, StrokeCap.Round)
                }
            }

            if (towardLeft) Arrow()
            Text(
                text = title,
                modifier = Modifier.weight(1f),
                style = textStyle,
                fontSize = fontSize.sp,
                color = color,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = if (towardLeft) TextAlign.Start else TextAlign.End,
            )
            if (!towardLeft) Arrow()
        }
    }
}

// Measure the scroll viewport in integral rows. Leave any remaining pixels
// to the spacer above, keeping the visible bottom and all row seams on the
// same pitch even when the combined calendar and agenda exceed the screen.
private fun Modifier.wholePanoramaViewport() = layout { measurable, constraints ->
    val cell = calendarCellHeight(constraints.maxWidth)
    val height = if (constraints.hasBoundedHeight && constraints.maxHeight >= cell) {
        (constraints.maxHeight / cell) * cell
    } else constraints.maxHeight
    val child = measurable.measure(constraints.copy(maxHeight = height.coerceAtLeast(constraints.minHeight)))
    layout(child.width, child.height) { child.place(0, 0) }
}
