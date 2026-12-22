package com.comardom.alcyone.board

import kotlin.math.abs
import kotlin.math.roundToLong

internal data class GridPosition(val x: Long, val y: Long)

internal fun GridRect.overlaps(other: GridRect): Boolean =
    x < other.x + other.width && x + width > other.x &&
        y < other.y + other.height && y + height > other.y

internal data class AlignmentGuide(val vertical: Boolean, val coordinate: Double, val start: Double, val end: Double)

internal data class CardPlacement(
    val position: WorldPoint,
    val canDrop: Boolean,
    val guides: List<AlignmentGuide> = emptyList(),
)

private data class AxisSnap(
    val position: Long,
    val target: GridRect,
    val touching: Boolean,
    val line: Double,
)

internal fun placeCard(
    card: GridRect,
    desired: WorldPoint,
    others: List<GridRect>,
    scale: Double,
    unitDp: Double,
    alignmentTargets: List<GridRect> = others,
): CardPlacement {
    val threshold = (12 * scale).coerceIn(4.0, 12.0) / (unitDp * scale)
    fun options(vertical: Boolean): List<AxisSnap?> {
        val start = if (vertical) desired.x else desired.y
        val length = if (vertical) card.width else card.height
        return buildList {
            fun addSnap(position: Long, other: GridRect, touching: Boolean, line: Double) {
                if (abs(start - position) < threshold) add(AxisSnap(position, other, touching, line))
            }
            for (other in others) {
                val otherStart = if (vertical) other.x else other.y
                val otherEnd = if (vertical) other.right else other.bottom
                val projectedOverlap = if (vertical) {
                    desired.y < other.bottom && desired.y + card.height > other.y
                } else {
                    desired.x < other.right && desired.x + card.width > other.x
                }
                if (projectedOverlap) {
                    addSnap(otherStart - length, other, true, otherStart.toDouble())
                    addSnap(otherEnd, other, true, otherEnd.toDouble())
                }
                if (other in alignmentTargets) {
                    addSnap(otherStart, other, false, otherStart.toDouble())
                    addSnap(otherEnd - length, other, false, otherEnd.toDouble())
                    val twiceCenter = otherStart + otherEnd
                    // The board stores integer grid positions. Centers with incompatible parity cannot align exactly.
                    if ((twiceCenter - length) % 2 == 0L) {
                        addSnap((twiceCenter - length) / 2, other, false, twiceCenter / 2.0)
                    }
                }
            }
            add(null)
        }
    }

    data class Candidate(val x: AxisSnap?, val y: AxisSnap?, val rect: GridRect) {
        val contacts get() = listOfNotNull(x, y).count { it.touching }
        val alignedAxes get() = listOfNotNull(x, y).size
        val distance get() = (x?.let { abs(desired.x - it.position) } ?: 0.0) +
            (y?.let { abs(desired.y - it.position) } ?: 0.0)
    }
    val xOptions = options(true)
    val yOptions = options(false)
    val choices = buildList {
        for (x in xOptions) {
            for (y in yOptions) {
                val rect = card.copy(x = x?.position ?: desired.x.roundToLong(), y = y?.position ?: desired.y.roundToLong())
                if (others.any(rect::overlaps)) continue
                if (x?.touching == true && !(rect.y < x.target.bottom && rect.bottom > x.target.y)) continue
                if (y?.touching == true && !rect.sharesColumns(y.target)) continue
                add(Candidate(x, y, rect))
            }
        }
    }
    val best = choices.minWithOrNull(compareBy<Candidate>({ -it.contacts }, { -it.alignedAxes }, { it.distance }))
        ?: return CardPlacement(desired, false)
    val guides = buildList {
        best.x?.takeUnless { it.touching }?.let {
            add(AlignmentGuide(true, it.line, minOf(best.rect.y, it.target.y).toDouble(), maxOf(best.rect.bottom, it.target.bottom).toDouble()))
        }
        best.y?.takeUnless { it.touching }?.let {
            add(AlignmentGuide(false, it.line, minOf(best.rect.x, it.target.x).toDouble(), maxOf(best.rect.right, it.target.right).toDouble()))
        }
    }
    return CardPlacement(
        WorldPoint(best.x?.position?.toDouble() ?: desired.x, best.y?.position?.toDouble() ?: desired.y),
        true,
        guides,
    )
}

internal enum class ViewportEdge { Left, Right, Top, Bottom }

internal data class ViewportSnap(
    val viewport: Viewport,
    val edges: List<ViewportEdge>,
    val nearestDistanceDp: Double?,
)

internal fun snapViewport(
    viewport: Viewport,
    cards: List<GridRect>,
    widthDp: Double,
    heightDp: Double,
    unitDp: Double,
    bottomInsetDp: Double = 0.0,
): ViewportSnap {
    val cellDp = unitDp * viewport.scale
    val left = viewport.center.x - widthDp / (2 * cellDp)
    val right = viewport.center.x + widthDp / (2 * cellDp)
    val top = viewport.center.y - heightDp / (2 * cellDp)
    // Keep coordinates relative to the physical screen center; only the snap edge changes.
    val bottom = viewport.center.y + (heightDp / 2 - bottomInsetDp.coerceIn(0.0, heightDp)) / cellDp
    val horizontal = cards.filter { it.y < bottom && it.y + it.height > top }
        .flatMap {
            listOf(ViewportEdge.Left to (it.x - left), ViewportEdge.Right to (it.x + it.width - right))
        }
    val vertical = cards.filter { it.x < right && it.x + it.width > left }
        .flatMap {
            listOf(ViewportEdge.Top to (it.y - top), ViewportEdge.Bottom to (it.y + it.height - bottom))
        }
    val closestX = horizontal.minByOrNull { abs(it.second) }
    val closestY = vertical.minByOrNull { abs(it.second) }
    val x = closestX?.takeIf { abs(it.second) * cellDp < 16.0 }
    val y = closestY?.takeIf { abs(it.second) * cellDp < 16.0 }
    val center = WorldPoint(viewport.center.x + (x?.second ?: 0.0), viewport.center.y + (y?.second ?: 0.0))
    val nearest = listOfNotNull(closestX, closestY).minOfOrNull { abs(it.second) * cellDp }
    return ViewportSnap(viewport.copy(center = center), listOfNotNull(x?.first, y?.first), nearest)
}
