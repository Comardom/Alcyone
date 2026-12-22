package com.comardom.alcyone.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.AlignmentLine
import androidx.compose.ui.layout.HorizontalAlignmentLine
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.graphics.CompositingStrategy
import com.comardom.alcyone.render.Point
import com.comardom.alcyone.render.raisedAbout
import com.comardom.alcyone.render.glassPerspective
import androidx.compose.ui.unit.dp
import com.comardom.alcyone.board.BOARD_COLUMNS
import com.comardom.alcyone.board.boardCellPx
import com.comardom.alcyone.calendar.calendarCellHeight
import com.comardom.alcyone.board.GridPosition
import com.comardom.alcyone.board.GridRect
import com.comardom.alcyone.board.bottom
import com.comardom.alcyone.board.resizeOffsets
import com.comardom.alcyone.board.restoreLayout
import com.comardom.alcyone.board.Viewport
import com.comardom.alcyone.board.ViewportEdge
import com.comardom.alcyone.board.WorldPoint
import com.comardom.alcyone.board.TILE_SCALE
import com.comardom.alcyone.board.DialZoom
import com.comardom.alcyone.board.testCardBounds
import com.comardom.alcyone.calendar.calendarHeight
import kotlin.math.ceil
import kotlin.math.roundToInt

// During a resize, the measured bottom moves between these two edges in the same layout pass.
internal val RestingBottom: AlignmentLine = HorizontalAlignmentLine(::maxOf)
internal val TargetBottom: AlignmentLine = HorizontalAlignmentLine(::maxOf)

internal data class BoardCard(
    val id: String,
    val title: String,
    val tile: @Composable () -> Unit,
    val below: String? = null,
    val fixtureIndex: Int? = null,
    val fixtureBaseRows: Int = 7,
    val heightDelta: Int = 0,
    val content: @Composable () -> Unit,
)

internal class BoardLayoutInfo {
    // A date owns its long press. The month and weekday headers remain draggable.
    var datePress: androidx.compose.ui.input.pointer.PointerId? = null
    var positions: Map<String, GridRect> = emptyMap()
        private set
    private var lastMeasured: Map<String, GridRect>? = null
    private var lastSaved: Map<String, GridRect>? = null
    val worldBounds get() = positions.values.toList()
    val dialBounds get() = com.comardom.alcyone.board.dialBounds(positions, lastBelow)
    val glassFrame = androidx.compose.runtime.mutableStateOf<GlassFrame?>(null)
    val unitDp get() = viewSizeDp.width.toDouble().coerceAtLeast(1.0) / BOARD_COLUMNS
    var hitCards: List<Pair<String, Rect>> = emptyList()
    var viewSizeDp: Size = Size.Zero

    private var lastBelow: Map<String, String> = emptyMap()
    fun restorePositions(measured: Map<String, GridRect>, saved: Map<String, GridRect>, below: Map<String, String>) {
        if (measured == lastMeasured && saved == lastSaved && below == lastBelow) return
        positions = restoreLayout(measured, saved, below)
        lastBelow = below
        lastMeasured = measured
        lastSaved = saved
    }
}

@Composable
internal fun FreeBoardLayout(
    cards: List<BoardCard>,
    backdrop: BoardBackdropStyle,
    viewport: () -> Viewport,
    dialZoom: () -> DialZoom?,
    layoutInfo: BoardLayoutInfo,
    savedLayout: Map<String, GridRect>,
    cardDrag: () -> CardDrag?,
    snappedEdges: () -> List<ViewportEdge>,
    touchBarHeightPx: () -> Int,
    viewportEnabled: () -> Boolean,
    dragEnabled: () -> Boolean,
    onPan: (Offset, Double) -> Unit,
    onTransform: (Viewport) -> Unit,
    onPanEnd: (completed: Boolean) -> Unit,
    onPreview: (CardDrag?) -> Unit,
    onDrop: (Map<String, GridPosition>) -> Unit,
    modifier: Modifier = Modifier,
) {
    val focusColor = MaterialTheme.colorScheme.primary
    val invalidColor = MaterialTheme.colorScheme.error
    val currentViewportProvider = rememberUpdatedState(viewport)
    val currentViewportEnabled = rememberUpdatedState(viewportEnabled)
    val currentDragEnabled = rememberUpdatedState(dragEnabled)
    val currentOnPan = rememberUpdatedState(onPan)
    val currentOnTransform = rememberUpdatedState(onTransform)
    val currentOnPanEnd = rememberUpdatedState(onPanEnd)
    val currentOnPreview = rememberUpdatedState(onPreview)
    val currentOnDrop = rememberUpdatedState(onDrop)
    val scope = rememberCoroutineScope()
    var motion by remember { mutableStateOf<Job?>(null) }
    var floating by remember { mutableStateOf<CardDrag?>(null) }
    var lift by remember { mutableFloatStateOf(0f) }
    var returnFraction by remember { mutableFloatStateOf(0f) }
    fun previewDrag(next: CardDrag?) {
        if (next != null) {
            if (floating?.id != next.id || cardDrag() == null) {
                motion?.cancel()
                lift = 0f
                returnFraction = 0f
                motion = scope.launch {
                    animate(0f, 1f, animationSpec = tween(190)) { value, _ -> lift = value }
                }
            }
            floating = next
        } else {
            motion?.cancel()
            val height = lift
            motion = scope.launch {
                animate(0f, 1f, animationSpec = tween(280)) { value, _ ->
                    // Align over the final socket before sinking into it.
                    returnFraction = (value / .78f).coerceAtMost(1f)
                    lift = height * ((1f - value) / .62f).coerceAtMost(1f)
                }
                floating = null
            }
        }
        currentOnPreview.value(next)
    }
    Layout(
        modifier = modifier.clipToBounds().drawWithContent {
            val frame = layoutInfo.glassFrame.value
            if (frame != null) drawGlassGrid(frame.origin, frame.pageWidth, frame.scale, frame.panes)
            val current = viewport()
            val cellPx = boardCellPx(size.width.roundToInt())
            floating?.let { drag ->
                val rect = layoutInfo.positions[drag.id] ?: return@let
                val offset = current.worldToScreen(WorldPoint(rect.x.toDouble(), rect.y.toDouble()), cellPx)
                val step = (cellPx * current.scale).toFloat()
                drawGlassSlot(Rect(center + Offset(offset.x.toFloat(), offset.y.toFloat()),
                    Size(rect.width * step, rect.height * step)), current.scale.toFloat(), lift, backdrop)
            }
            // Resting seams belong under the moving face and its side walls.
            if (frame?.raised != null) frame.panes.forEach { drawGlassOutline(it, frame.scale) }
            drawContent()
            if (frame?.raised == null) frame?.panes?.forEach { drawGlassOutline(it, frame.scale) }
            val edgeStroke = 5.dp.toPx()
            val inset = edgeStroke / 2
            val snapBottom = (size.height - touchBarHeightPx()).coerceIn(0f, size.height)
            for (edge in snappedEdges()) {
                val (start, end) = when (edge) {
                    ViewportEdge.Left -> Offset(inset, 0f) to Offset(inset, snapBottom)
                    ViewportEdge.Right -> Offset(size.width - inset, 0f) to Offset(size.width - inset, snapBottom)
                    ViewportEdge.Top -> Offset(0f, inset) to Offset(size.width, inset)
                    ViewportEdge.Bottom -> Offset(0f, snapBottom - inset) to Offset(size.width, snapBottom - inset)
                }
                drawLine(focusColor, start, end, strokeWidth = edgeStroke)
            }
            cardDrag()?.takeIf { it.moved }?.let { drag ->
                fun screen(point: WorldPoint): Offset {
                    val offset = current.worldToScreen(point, cellPx)
                    return center + Offset(offset.x.toFloat(), offset.y.toFloat())
                }
                for (guide in drag.placement.guides) {
                    val start = if (guide.vertical) WorldPoint(guide.coordinate, guide.start) else WorldPoint(guide.start, guide.coordinate)
                    val end = if (guide.vertical) WorldPoint(guide.coordinate, guide.end) else WorldPoint(guide.end, guide.coordinate)
                    drawLine(focusColor, screen(start), screen(end), strokeWidth = 1.5.dp.toPx())
                }
                val seam = drag.seam
                if (seam != null) {
                    val start = screen(WorldPoint(seam.left.toDouble(), seam.top.toDouble()))
                    val end = screen(WorldPoint(seam.right.toDouble(), seam.bottom.toDouble()))
                    if (seam.top == seam.bottom) {
                        drawLine(focusColor, start, end, strokeWidth = 6.dp.toPx())
                    } else {
                        val area = Size(end.x - start.x, end.y - start.y)
                        drawRect(focusColor.copy(alpha = 0.18f), start, area)
                        drawRect(focusColor, start, area, style = Stroke(2.dp.toPx()))
                    }
                    return@drawWithContent
                }
                layoutInfo.positions[drag.id]?.let { rect ->
                    val point = current.worldToScreen(drag.placement.position, cellPx)
                    val step = (current.scale * cellPx).toFloat()
                    drawRect(
                        color = if (drag.placement.canDrop) focusColor else invalidColor,
                        topLeft = center + Offset(point.x.toFloat(), point.y.toFloat()),
                        size = Size(rect.width * step, rect.height * step),
                        style = Stroke(2.dp.toPx()),
                    )
                }
                return@drawWithContent
            }
            val zoom = dialZoom() ?: return@drawWithContent
            val target = zoom.target
            if (target == null) {
                val radius = 7.dp.toPx()
                drawLine(focusColor, center - Offset(radius, 0f), center + Offset(radius, 0f), 2.dp.toPx())
                drawLine(focusColor, center - Offset(0f, radius), center + Offset(0f, radius), 2.dp.toPx())
            } else {
                val offset = current.worldToScreen(WorldPoint(target.x.toDouble(), target.y.toDouble()), cellPx)
                val step = (current.scale * cellPx).toFloat()
                drawRect(
                    color = focusColor,
                    topLeft = center + Offset(offset.x.toFloat(), offset.y.toFloat()),
                    size = Size(target.width * step, target.height * step),
                    style = Stroke(2.dp.toPx()),
                )
            }
        }.pointerInput(layoutInfo) {
            handleBoardGestures(
                viewport = { currentViewportProvider.value() },
                layoutInfo = layoutInfo,
                viewportEnabled = { currentViewportEnabled.value() },
                dragEnabled = { currentDragEnabled.value() },
                onPan = { delta, cellPx -> currentOnPan.value(delta, cellPx) },
                onTransform = { currentOnTransform.value(it) },
                onPanEnd = { currentOnPanEnd.value(it) },
                onPreview = ::previewDrag,
                onDrop = { currentOnDrop.value(it) },
            )
        },
        content = {
            for (card in cards) {
                key(card.id) {
                    val pane = remember(layoutInfo, card.id) {
                        derivedStateOf { layoutInfo.glassFrame.value?.raised?.takeIf { it.id == card.id } }
                    }
                    val face = Modifier.liftedGlass(backdrop) { pane.value }
                    Box(face) { card.content() }
                    Box(face, contentAlignment = Alignment.Center) { card.tile() }
                }
            }
        },
    ) { measurables, constraints ->
        val width = constraints.maxWidth
        val height = constraints.maxHeight
        // Measure seven equal, integral pixel cells. Map the whole layer to the exact
        // viewport width so that non-multiples of seven never accumulate rounding drift.
        val cellPx = boardCellPx(width)
        val measuredCell = calendarCellHeight(width)
        val cardWidth = measuredCell * BOARD_COLUMNS
        fun rowsFor(px: Int) = ceil(px.toDouble() / measuredCell).toInt().coerceAtLeast(1)
        val previewDeltas = mutableMapOf<String, Double>()
        val items = cards.indices.map { index ->
            val card = cards[index]
            val columns = BOARD_COLUMNS
            val baseRows = card.fixtureBaseRows
            val fixtureRows = (baseRows + card.heightDelta).coerceAtLeast(1)
            val normal = measurables[index * 2].measure(
                if (card.fixtureIndex == null) {
                    Constraints(minWidth = cardWidth, maxWidth = cardWidth, maxHeight = maxOf(width, height, calendarHeight(cardWidth, 8)))
                } else {
                    Constraints.fixed(cardWidth, fixtureRows * measuredCell)
                },
            )
            val rows = if (card.fixtureIndex == null) {
                val resting = normal[RestingBottom].takeUnless { it == AlignmentLine.Unspecified } ?: normal.height
                val target = normal[TargetBottom]
                val originalRows = rowsFor(resting)
                if (target != AlignmentLine.Unspecified) {
                    // A reversed animation may head back to its original resting height.
                    val delta = (normal.height - resting).toDouble()
                    previewDeltas[card.id] = if (target == resting) delta / measuredCell
                        else (rowsFor(target) - originalRows) * delta / (target - resting)
                }
                originalRows
            } else fixtureRows
            val rect = if (card.fixtureIndex == null) {
                GridRect(-(columns / 2L), -(rows / 2L), columns, rows)
            } else {
                val reference = GridRect(-(columns / 2L), -(baseRows / 2L), columns, baseRows)
                testCardBounds(reference, card.fixtureIndex).copy(height = rows)
            }
            val tile = measurables[index * 2 + 1].measure(
                Constraints.fixed(cardWidth, rows * measuredCell),
            )
            Triple(rect, normal, tile)
        }
        val defaultBounds = cards.mapIndexed { index, card -> card.id to items[index].first }.toMap()
        // Keep transient positions out of the snapshot saved by HomeScreen.
        val below = cards.mapNotNull { card -> card.below?.let { card.id to it } }.toMap()
        layoutInfo.restorePositions(defaultBounds, savedLayout, below)
        val previewOffsets = resizeOffsets(layoutInfo.positions, previewDeltas)
        layoutInfo.viewSizeDp = Size(width.toDp().value, height.toDp().value)

        layout(width, height) {
            val currentViewport = viewport()
            val scale = currentViewport.scale
            val renderScale = scale * cellPx / measuredCell
            var raised: RaisedPane? = null
            val preview = floating
            val movingId = cardDrag()?.takeIf { it.moved }?.id
            val joined = mutableMapOf<String, String>()
            layoutInfo.hitCards = buildList {
                for ((index, item) in items.withIndex()) {
                    val id = cards[index].id
                    val rect = layoutInfo.positions.getValue(id)
                    val (_, normal, tile) = item
                    val activeDrag = preview?.takeIf { it.id == id }
                    val placeable = if (scale < TILE_SCALE) tile else normal
                    val offset = currentViewport.worldToScreen(
                        WorldPoint(rect.x.toDouble(), rect.y + (previewOffsets[id] ?: 0.0)),
                        cellPx,
                    )
                    var left = width / 2.0 + offset.x
                    // While pages animate, use the actual calendar bottom for the joined edge.
                    val parentId = below[id]
                    val parent = parentId?.let { layoutInfo.positions[it] }
                    var top = if (parent != null && parent.bottom == rect.y && parent.x == rect.x &&
                        scale >= TILE_SCALE && movingId != id && movingId != parentId
                    ) {
                        if (activeDrag == null && preview?.id != parentId) joined[id] = parentId
                        val parentIndex = cards.indexOfFirst { it.id == parentId }
                        val parentY = parent.y + (previewOffsets[parentId] ?: 0.0)
                        val origin = currentViewport.worldToScreen(WorldPoint(parent.x.toDouble(), parentY), cellPx)
                        (height / 2.0 + origin.y) + items[parentIndex].second.height * renderScale
                    } else height / 2.0 + offset.y
                    if (activeDrag != null) {
                        val held = currentViewport.worldToScreen(activeDrag.held, cellPx)
                        val remaining = if (activeDrag.moved) 1.0 - returnFraction else 0.0
                        left += (width / 2.0 + held.x - left) * remaining
                        top += (height / 2.0 + held.y - top) * remaining
                    }
                    if (left >= width || top >= height ||
                        left + placeable.width * renderScale <= 0 || top + placeable.height * renderScale <= 0
                    ) continue

                    val x = left.roundToInt()
                    val y = top.roundToInt()
                    // Keep the fractional origin and the exact grid pitch at non-integer zoom.
                    val bounds = Rect(Offset(left.toFloat(), top.toFloat()),
                        Size((placeable.width * renderScale).toFloat(), (placeable.height * renderScale).toFloat()))
                    add(id to bounds)
                    val grow = if (activeDrag == null) 0f else glassPerspective(renderScale.toFloat()) * lift
                    val projected = if (activeDrag == null) bounds else {
                        val eye = Point(width / 2f, height / 2f)
                        val corner = Point(bounds.left, bounds.top).raisedAbout(eye, grow)
                        Rect(Offset(corner.x, corner.y), bounds.size * (1f + grow)).also {
                            raised = RaisedPane(id, it, IntSize(width, height), lift, grow)
                        }
                    }
                    placeable.placeWithLayer(x, y, zIndex = if (activeDrag == null) 0f else 1f) {
                        transformOrigin = TransformOrigin(0f, 0f)
                        scaleX = projected.width / placeable.width.coerceAtLeast(1)
                        scaleY = projected.height / placeable.height.coerceAtLeast(1)
                        translationX = projected.left - x
                        translationY = projected.top - y
                        // Offscreen alpha layers clip the walls outside the face bounds.
                        compositingStrategy = CompositingStrategy.ModulateAlpha
                        alpha = if (activeDrag?.seam == null) 1f else .65f + .35f * returnFraction
                    }
                }
            }
            val step = cellPx * scale
            val center = currentViewport.center
            layoutInfo.glassFrame.value = GlassFrame(
                Offset((width / 2.0 - (center.x % 1) * step).toFloat(),
                    (height / 2.0 - (center.y % 1) * step).toFloat()),
                cardWidth, renderScale.toFloat(),
                glassPanes(if (raised == null) layoutInfo.hitCards else
                    layoutInfo.hitCards.filterNot { it.first == preview?.id }, joined), raised,
            )
        }
    }
}
