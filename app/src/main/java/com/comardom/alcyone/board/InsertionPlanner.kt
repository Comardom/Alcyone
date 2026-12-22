package com.comardom.alcyone.board

import kotlin.math.abs
import kotlin.math.roundToLong

internal data class BoardSeam(
    val upper: String,
    val lower: String,
    val left: Long,
    val right: Long,
    val top: Long,
    val bottom: Long,
)

internal fun seamAt(cards: Map<String, GridRect>, touch: WorldPoint, scale: Double, unitDp: Double): BoardSeam? {
    val maxDistance = 12 / (unitDp * scale)
    return buildList {
        for ((upper, a) in cards) {
            for ((lower, b) in cards) {
                if (upper == lower || a.bottom > b.y || !a.sharesColumns(b)) continue
                val left = maxOf(a.x, b.x)
                val right = minOf(a.right, b.right)
                if (touch.x < left - maxDistance || touch.x > right + maxDistance ||
                    touch.y < a.bottom - maxDistance || touch.y > b.y + maxDistance
                ) continue
                var spans = listOf(left to right)
                // A third card can occupy part of the gap. Only its clear spans are insertion targets.
                for ((id, blocker) in cards) {
                    if (id == upper || id == lower || blocker.y >= b.y || blocker.bottom <= a.bottom) continue
                    spans = spans.flatMap { (start, end) ->
                        if (blocker.right <= start || blocker.x >= end) listOf(start to end)
                        else listOfNotNull(
                            (start to minOf(end, blocker.x)).takeIf { it.first < it.second },
                            (maxOf(start, blocker.right) to end).takeIf { it.first < it.second },
                        )
                    }
                }
                for ((start, end) in spans) {
                    val seam = BoardSeam(upper, lower, start, end, a.bottom, b.y)
                    val dx = touch.x - touch.x.coerceIn(start.toDouble(), end.toDouble())
                    val dy = touch.y - touch.y.coerceIn(a.bottom.toDouble(), b.y.toDouble())
                    val distanceSquared = dx * dx + dy * dy
                    if (distanceSquared < maxDistance * maxDistance) add(distanceSquared to seam)
                }
            }
        }
    }.minWithOrNull(compareBy({ it.first }, { it.second.bottom - it.second.top }))?.second
}

internal fun alignInGap(
    card: GridRect,
    desired: WorldPoint,
    neighbors: List<GridRect>,
    seam: BoardSeam,
    scale: Double,
    unitDp: Double,
): CardPlacement {
    val threshold = (12 * scale).coerceIn(4.0, 12.0) / (unitDp * scale)
    val validX = (seam.left - card.width + 1)..(seam.right - 1)
    val best = buildList {
        for (neighbor in neighbors) {
            add(Triple(neighbor.x, neighbor.x.toDouble(), neighbor))
            add(Triple(neighbor.right - card.width, neighbor.right.toDouble(), neighbor))
            val twiceCenter = neighbor.x + neighbor.right
            if ((twiceCenter - card.width) % 2 == 0L) {
                add(Triple((twiceCenter - card.width) / 2, twiceCenter / 2.0, neighbor))
            }
        }
    }.filter { (x, _, _) -> x in validX && abs(x - desired.x) < threshold }
        .minByOrNull { (x, _, _) -> abs(x - desired.x) }
    return if (best == null) {
        CardPlacement(desired, true)
    } else {
        val (x, line, neighbor) = best
        val guide = AlignmentGuide(
            true, line, minOf(desired.y, neighbor.y.toDouble()),
            maxOf(desired.y + card.height, neighbor.bottom.toDouble()),
        )
        CardPlacement(WorldPoint(x.toDouble(), desired.y), true, listOf(guide))
    }
}

internal fun insertAtSeam(
    cards: Map<String, GridRect>,
    dragged: String,
    seam: BoardSeam,
    desiredX: Double,
    desiredY: Double = seam.top.toDouble(),
): Map<String, GridRect>? {
    val moving = cards.getValue(dragged)
    val x = desiredX.roundToLong().coerceIn(seam.left - moving.width + 1, seam.right - 1)
    val gap = seam.bottom - seam.top
    val missing = (moving.height - gap).coerceAtLeast(0).toInt()
    val top = if (missing == 0) desiredY.roundToLong().coerceIn(seam.top, seam.bottom - moving.height) else seam.top
    val bottom = if (missing == 0) top + moving.height else seam.bottom
    val footprint = moving.copy(x = x, y = top)
    val middle = top + (bottom - top) / 2.0
    val (upper, lower) = cards.entries.filter { it.key != dragged }.partition {
        it.value.center.y < middle
    }

    // Both halves use coordinates increasing away from the seam.
    fun orient(rect: GridRect, upward: Boolean) = if (upward) rect.copy(y = -rect.bottom) else rect

    fun sweep(
        sorted: List<Map.Entry<String, GridRect>>,
        boundary: Long,
        depth: Int,
    ): Map<String, GridRect> {
        val placed = linkedMapOf<String, GridRect>()
        for ((id, rect) in sorted) {
            val limit = placed.values.filter { it.sharesColumns(rect) }.maxOfOrNull { it.bottom }
            val insertionLimit = if (footprint.sharesColumns(rect)) boundary + depth else rect.y
            placed[id] = rect.copy(y = maxOf(rect.y, insertionLimit, limit ?: rect.y))
        }
        return placed
    }

    class Side(entries: List<Map.Entry<String, GridRect>>, val upward: Boolean) {
        val boundary = if (upward) -top else bottom
        val original = entries.associate { it.key to orient(it.value, upward) }
        val sorted = original.entries.sortedBy { it.value.y }
        var depth = 0
        var current = sweep(sorted, boundary, 0)
        var next = sweep(sorted, boundary, 1)

        // The next grid cell is limited by the outermost card that still has to move.
        fun nextGapDistance(): Long = next.entries
            .filter { (id, rect) -> current.getValue(id).y != rect.y }
            .maxOfOrNull { (id, _) -> original.getValue(id).bottom - boundary }
            ?: depth.toLong()

        fun makeRoom() {
            depth++
            current = next
            next = sweep(sorted, boundary, depth + 1)
        }
    }

    val up = Side(upper, upward = true)
    val down = Side(lower, upward = false)
    repeat(missing) {
        if (up.nextGapDistance() < down.nextGapDistance()) up.makeRoom() else down.makeRoom()
    }
    val result = linkedMapOf<String, GridRect>()
    for (side in listOf(up, down)) {
        for ((id, rect) in side.current) result[id] = orient(rect, side.upward)
    }
    result[dragged] = footprint.copy(y = top - up.depth)
    val rectangles = result.values.toList()
    return result.takeIf {
        rectangles.indices.none { i -> rectangles.drop(i + 1).any(rectangles[i]::overlaps) }
    }
}
