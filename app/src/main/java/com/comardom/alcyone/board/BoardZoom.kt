package com.comardom.alcyone.board

import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.pow

internal const val TILE_SCALE = 0.4
internal const val BASE_SCALE = 1.0

// The wheel and its viewport must use the same logarithmic axis, even for a partial
// step at a limit. No overscroll accumulates, so reversing direction works immediately.
internal enum class DialAxis(private val base: Double) {
    Free(20.0), Panorama(2.5), Editor(2.0);

    private val logBase = ln(base)
    fun scale(from: Double, travel: Double) = from * base.pow(travel)
    fun travel(from: Double, to: Double) = ln(to / from) / logBase
}

internal data class DialZoom(
    val startScale: Double,
    val target: GridRect?,
) {
    fun apply(viewport: Viewport, travel: Double): Viewport {
        val next = constrainedScale(startScale, DialAxis.Free.scale(viewport.scale, travel))
        val center = if (target != null && next > viewport.scale && viewport.scale < BASE_SCALE) {
            val progress = (ln(next / viewport.scale) / ln(BASE_SCALE / viewport.scale)).coerceIn(0.0, 1.0)
            WorldPoint(
                viewport.center.x + (target.center.x - viewport.center.x) * progress,
                viewport.center.y + (target.center.y - viewport.center.y) * progress,
            )
        } else {
            viewport.center
        }
        return Viewport(center, next)
    }
}

internal fun constrainedScale(startScale: Double, desired: Double): Double {
    val minimum = if (startScale > TILE_SCALE) TILE_SCALE else 0.05
    val maximum = if (startScale < BASE_SCALE) BASE_SCALE else 20.0
    return desired.coerceIn(minimum, maximum)
}

internal fun pinchViewport(
    viewport: Viewport,
    startScale: Double,
    previousCentroid: WorldPoint,
    currentCentroid: WorldPoint,
    zoomFactor: Double,
    cellSize: Double,
): Viewport {
    val anchor = viewport.screenToWorld(previousCentroid.x, previousCentroid.y, cellSize)
    val scale = constrainedScale(startScale, viewport.scale * zoomFactor)
    return Viewport(
        center = WorldPoint(
            anchor.x - currentCentroid.x / (cellSize * scale),
            anchor.y - currentCentroid.y / (cellSize * scale),
        ),
        scale = scale,
    )
}

internal fun heldCardPosition(card: GridRect, grab: WorldPoint, touch: WorldPoint): WorldPoint =
    WorldPoint(card.x + touch.x - grab.x, card.y + touch.y - grab.y)

internal fun focusAt(viewport: Viewport, cards: List<GridRect>, towardRight: Boolean, unitDp: Double): GridRect? {
    val point = viewport.center
    data class Candidate(val rect: GridRect, val dx: Double, val dy: Double) {
        val distance get() = abs(dx) + abs(dy)
        val squared get() = dx * dx + dy * dy
    }
    val nearest = cards.map { rect ->
        Candidate(
            rect,
            point.x.coerceIn(rect.x.toDouble(), (rect.x + rect.width).toDouble()) - point.x,
            point.y.coerceIn(rect.y.toDouble(), (rect.y + rect.height).toDouble()) - point.y,
        )
    }.filter { it.distance * unitDp * viewport.scale < 24.0 }
    val onSeam = nearest.count { it.distance == 0.0 } > 1
    val candidates = if (onSeam) {
        nearest.filter { it.distance == 0.0 }.map {
            val center = it.rect.center
            Candidate(it.rect, center.x - point.x, center.y - point.y)
        }
    } else {
        nearest
    }

    fun direction(candidate: Candidate): Int {
        val x = if (towardRight) candidate.dx else -candidate.dx
        val y = candidate.dy
        return when {
            y < 0 && x > 0 -> 0
            y < 0 && x == 0.0 -> 1
            y < 0 -> 2
            y == 0.0 && x > 0 -> 2
            y == 0.0 && x < 0 -> 4
            y > 0 && x > 0 -> 4
            y > 0 && x == 0.0 -> 5
            y > 0 -> 6
            else -> 0
        }
    }

    return candidates.minWithOrNull(
        compareBy<Candidate>({ it.distance }, { it.squared }, { direction(it) }),
    )?.rect
}

// Join only for dial focus. Layout, edge snapping and gesture hit testing keep both cards.
internal fun dialBounds(positions: Map<String, GridRect>, below: Map<String, String>): List<GridRect> {
    val targets = positions.toMutableMap()
    for ((childId, parentId) in below) {
        val parent = positions[parentId] ?: continue
        val child = positions[childId] ?: continue
        if (child.x == parent.x && child.width == parent.width && child.y == parent.bottom) {
            targets[parentId] = parent.copy(height = parent.height + child.height)
            targets.remove(childId)
        }
    }
    return targets.values.toList()
}
