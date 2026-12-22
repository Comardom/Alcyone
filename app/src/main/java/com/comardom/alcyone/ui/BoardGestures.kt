package com.comardom.alcyone.ui

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerInputScope
import com.comardom.alcyone.board.boardCellPx
import com.comardom.alcyone.board.nearestVacant
import com.comardom.alcyone.board.BoardSeam
import com.comardom.alcyone.board.CardPlacement
import com.comardom.alcyone.board.GridPosition
import com.comardom.alcyone.board.GridRect
import com.comardom.alcyone.board.Viewport
import com.comardom.alcyone.board.WorldPoint
import com.comardom.alcyone.board.alignInGap
import com.comardom.alcyone.board.heldCardPosition
import com.comardom.alcyone.board.insertAtSeam
import com.comardom.alcyone.board.pinchViewport
import com.comardom.alcyone.board.placeCard
import com.comardom.alcyone.board.seamAt
import kotlin.math.roundToLong

internal data class CardDrag(
    val id: String,
    val held: WorldPoint,
    val placement: CardPlacement,
    val seam: BoardSeam? = null,
    val moved: Boolean = true,
)

private enum class BoardGesture { Pan, Pinch, Hold, Cancel }

internal suspend fun PointerInputScope.handleBoardGestures(
    viewport: () -> Viewport,
    layoutInfo: BoardLayoutInfo,
    viewportEnabled: () -> Boolean,
    dragEnabled: () -> Boolean,
    onPan: (Offset, Double) -> Unit,
    onTransform: (Viewport) -> Unit,
    onPanEnd: (completed: Boolean) -> Unit,
    onPreview: (CardDrag?) -> Unit,
    onDrop: (Map<String, GridPosition>) -> Unit,
) {
    awaitEachGesture {
        val cellPx = boardCellPx(size.width)
        val unitDp = cellPx / density
        val down = awaitFirstDown(requireUnconsumed = false)
        if (!viewportEnabled()) return@awaitEachGesture

        fun relative(position: Offset) = WorldPoint(position.x - size.width / 2.0, position.y - size.height / 2.0)
        fun world(position: Offset): WorldPoint {
            val point = relative(position)
            return viewport().screenToWorld(point.x, point.y, cellPx)
        }

        val grab = world(down.position)
        val grabbed = if (dragEnabled()) layoutInfo.hitCards.lastOrNull { it.second.contains(down.position) } else null

        suspend fun AwaitPointerEventScope.awaitGesture(): BoardGesture {
            var total = Offset.Zero
            if (currentEvent.changes.count { it.pressed } >= 2) {
                currentEvent.changes.forEach { it.consume() }
                return BoardGesture.Pinch
            }
            // Observe the child handlers first, so their internal scrolling and taps retain priority.
            while (true) {
                val event = awaitPointerEvent()
                val change = event.changes.firstOrNull { it.id == down.id } ?: return BoardGesture.Cancel
                if (!change.pressed || !viewportEnabled()) return BoardGesture.Cancel
                val delta = change.position - change.previousPosition
                if (change.isConsumed && delta != Offset.Zero) return BoardGesture.Cancel
                if (event.changes.count { it.pressed } >= 2) {
                    event.changes.forEach { it.consume() }
                    return BoardGesture.Pinch
                }
                total += delta
                val distance = total.getDistance()
                val slop = viewConfiguration.touchSlop
                if (distance >= slop && distance > 0f) {
                    change.consume()
                    onPan(total * ((distance - slop) / distance), cellPx)
                    return BoardGesture.Pan
                }
                awaitPointerEvent(PointerEventPass.Final)
                if (change.isConsumed && delta != Offset.Zero) return BoardGesture.Cancel
            }
        }

        // Date cells own the hold timer. Their short drags can still pan or pinch.
        val action = if (grabbed == null || layoutInfo.datePress == down.id) awaitGesture() else {
            withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) { awaitGesture() } ?: BoardGesture.Hold
        }
        if (action == BoardGesture.Cancel) return@awaitEachGesture
        if (action == BoardGesture.Pan || action == BoardGesture.Pinch) {
            var pinch = action == BoardGesture.Pinch
            var pinchStartScale = viewport().scale
            var completed = false
            try {
                while (viewportEnabled()) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    if (event.changes.any { it.isConsumed }) break
                    val pressed = event.changes.filter { it.pressed }
                    if (pressed.isEmpty()) {
                        event.changes.forEach { it.consume() }
                        completed = true
                        break
                    }
                    if (!pinch && pressed.size >= 2) {
                        pinch = true
                        pinchStartScale = viewport().scale
                    }
                    if (pinch) {
                        val previous = event.calculateCentroid(useCurrent = false)
                        val current = event.calculateCentroid()
                        if (previous != Offset.Unspecified && current != Offset.Unspecified) {
                            val factor = event.calculateZoom().toDouble()
                            if (factor.isFinite() && factor > 0) {
                                onTransform(pinchViewport(viewport(), pinchStartScale, relative(previous), relative(current), factor, cellPx))
                            }
                        }
                    } else {
                        onPan(event.calculatePan(), cellPx)
                    }
                    event.changes.forEach { it.consume() }
                }
            } finally {
                // A pinch uses the fingers' anchor; finish without applying the optional edge snap.
                onPanEnd(completed && !pinch)
            }
            return@awaitEachGesture
        }
        if (grabbed == null || !dragEnabled() || !viewportEnabled()) return@awaitEachGesture

        val id = grabbed.first
        fun previewAt(rect: GridRect, position: Offset, free: Boolean = false): CardDrag {
            val point = world(position)
            val others = layoutInfo.positions.filterKeys { it != id }
            val desired = heldCardPosition(rect, grab, point)
            val scale = viewport().scale
            val seam = if (free) null else seamAt(others, point, scale, unitDp)
            if (seam != null) {
                val neighbors = listOf(others.getValue(seam.upper), others.getValue(seam.lower))
                return CardDrag(id, desired, alignInGap(rect, desired, neighbors, seam, scale, unitDp), seam)
            }
            val occupied = others.values.toList()
            val rounded = rect.copy(x = desired.x.roundToLong(), y = desired.y.roundToLong())
            val landing = nearestVacant(rounded, occupied, desired)
            val target = WorldPoint(landing.x.toDouble(), landing.y.toDouble())
            val visible = layoutInfo.hitCards.mapNotNull { (key, _) -> others[key] }
            val guides = if (free) emptyList() else placeCard(rect, target, occupied, scale, unitDp, visible)
                .takeIf { it.position == target }?.guides.orEmpty()
            return CardDrag(id, desired, CardPlacement(target, true, guides))
        }

        var secondaryId: PointerId? = null
        var moved = false
        var cameraMoved = false
        try {
            // The hold itself lifts the plate. A stationary release never commits a drop.
            val original = layoutInfo.positions[id] ?: return@awaitEachGesture
            val start = WorldPoint(original.x.toDouble(), original.y.toDouble())
            onPreview(CardDrag(id, start, CardPlacement(start, true), moved = false))
            while (dragEnabled() && viewportEnabled()) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val primary = event.changes.firstOrNull { it.id == down.id } ?: break
                val rect = layoutInfo.positions[id] ?: break
                if (event.changes.any { it.isConsumed }) break
                val secondary = event.changes.firstOrNull { it.id == secondaryId && it.pressed }
                    ?: event.changes.firstOrNull { it.id != down.id && it.pressed }
                secondaryId = secondary?.id
                if (!moved && secondary == null &&
                    (primary.position - down.position).getDistance() < viewConfiguration.touchSlop
                ) {
                    primary.consume()
                    if (!primary.pressed) break
                    continue
                }
                moved = true

                if (primary.pressed && secondary != null && secondary.previousPressed) {
                    val delta = secondary.position - secondary.previousPosition
                    if (delta != Offset.Zero) {
                        onTransform(viewport().panBy(delta.x.toDouble(), delta.y.toDouble(), cellPx))
                        cameraMoved = true
                    }
                }
                event.changes.forEach { it.consume() }
                if (!primary.pressed) {
                    val preview = previewAt(rect, primary.position)
                    val seam = preview.seam
                    if (seam != null) {
                        insertAtSeam(layoutInfo.positions, id, seam, preview.placement.position.x, preview.placement.position.y)?.let { plan ->
                            onDrop(plan.mapValues { (_, next) -> GridPosition(next.x, next.y) })
                        }
                    } else if (preview.placement.canDrop) {
                        val point = preview.placement.position
                        onDrop(mapOf(id to GridPosition(point.x.roundToLong(), point.y.roundToLong())))
                    }
                    break
                }
                onPreview(previewAt(rect, primary.position, free = secondary != null))
            }
        } finally {
            onPreview(null)
            if (cameraMoved) onPanEnd(false)
        }
    }
}
