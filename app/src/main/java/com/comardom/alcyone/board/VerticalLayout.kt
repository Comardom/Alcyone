package com.comardom.alcyone.board

internal val GridRect.bottom get() = y + height
internal val GridRect.right get() = x + width

internal fun GridRect.sharesColumns(other: GridRect): Boolean =
    x < other.right && right > other.x

internal fun resizeCard(
    cards: Map<String, GridRect>,
    id: String,
    height: Int,
): Map<String, GridRect> {
    require(height > 0)
    val original = cards.getValue(id)
    val offsets = resizeOffsets(cards, mapOf(id to (height - original.height).toDouble()))
    return cards.mapValues { (key, rect) ->
        if (key == id) rect.copy(height = height)
        else rect.copy(y = rect.y + offsets.getValue(key).toLong())
    }
}

/** Compute from the original contacts on every frame. Only a committed resize needs whole cells. */
internal fun resizeOffsets(
    cards: Map<String, GridRect>,
    heightDeltas: Map<String, Double>,
): Map<String, Double> {
    if (heightDeltas.isEmpty()) return emptyMap()
    val offsets = mutableMapOf<String, Double>()
    for ((key, rect) in cards.entries.sortedBy { it.value.y }) {
        var touching = false
        var required = Double.NEGATIVE_INFINITY
        for ((aboveId, above) in cards) {
            if (above.bottom > rect.y || !above.sharesColumns(rect)) continue
            val gap = rect.y - above.bottom
            if (gap == 0L) touching = true
            val movement = offsets.getValue(aboveId) + (heightDeltas[aboveId] ?: 0.0)
            required = maxOf(required, movement - gap)
        }
        // Only a pre-existing contact can pull a card upward. A gap absorbs downward motion first.
        offsets[key] = if (touching) required else maxOf(0.0, required)
    }
    return offsets
}
