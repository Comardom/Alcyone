package com.comardom.alcyone.render

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

// Renderer-independent pose in viewport pixels. Zero yaw faces the viewer.
internal data class Plate(
    val x: Float, val y: Float, val width: Float, val height: Float,
    val depth: Float, val yaw: Float = 0f,
)

internal data class Section(
    val left: Float, val top: Float, val width: Float, val height: Float,
    val wallLeft: Float, val wallWidth: Float, val back: Boolean,
)

internal fun Plate.project(): Section {
    val c = cos(yaw)
    val face = width * abs(c)
    val wall = depth * abs(sin(yaw))
    val left = x - (face + wall) / 2
    val back = c < 0
    return Section(if (back) left else left + wall, y - height / 2, face, height,
        if (back) left + face else left, wall, back)
}

// Quintic smootherstep has zero velocity and acceleration at both ends.
// Keep the playback clock linear for scrubbing, resuming and reversing mid-flight.
internal fun flipTravel(clock: Float): Float {
    val t = clock.coerceIn(0f, 1f)
    val u = minOf(t, 1f - t)
    val distance = u * u * u * (10f + u * (6f * u - 15f))
    return if (t <= .5f) distance else 1f - distance
}

// Use the same travelled fraction for position, size and yaw. The plate
// continues to stretch linearly along its path, without a second easing pass.
internal fun Plate.turn(progress: Float, screenWidth: Float, screenHeight: Float): Plate {
    val t = progress.coerceIn(0f, 1f)
    fun mix(a: Float, b: Float) = a * (1 - t) + b * t
    return Plate(mix(x, screenWidth / 2), mix(y, screenHeight / 2),
        mix(width, screenWidth), mix(height, screenHeight), depth, t * PI.toFloat())
}

// Text keeps a single scale in the plane of the face, before yaw foreshortening.
internal fun Plate.inscribedScale(source: Plate): Float =
    minOf(width / source.width, height / source.height)

internal fun flipDurationMs(closing: Boolean, slowdown: Int, progress: Float): Int {
    val remaining = if (closing) progress else 1f - progress
    return ((if (closing) 540 else 810) * slowdown * remaining.coerceIn(0f, 1f)).toInt()
}
