package com.comardom.alcyone.render

import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

// Board coordinates: x right, y down, positive z above the board. Units are pixels.
internal data class Vertex(val x: Float, val y: Float, val z: Float)

internal data class Point(val x: Float, val y: Float)

// A point above the centre of the viewport. Coordinates and elevation scale
// together so changing the display density does not change the illumination.
internal fun screenLight(width: Float, height: Float, at: Point): Vertex {
    val dx = width / 2 - at.x
    val dy = height / 2 - at.y
    val dz = minOf(width, height).coerceAtLeast(1f) * .56f
    val length = sqrt(dx * dx + dy * dy + dz * dz)
    return Vertex(dx / length, dy / length, dz / length)
}

internal enum class Side(val nx: Int, val ny: Int, val nz: Int) {
    Front(0, 0, 1), Back(0, 0, -1), Left(-1, 0, 0),
    Right(1, 0, 0), Top(0, -1, 0), Bottom(0, 1, 0);

    // A cavity presents inward-facing normals.
    fun light(direction: Vertex, inward: Boolean, yaw: Float = 0f): Float {
        val x = if (yaw == 0f) nx.toFloat() else nx * cos(yaw) + nz * sin(yaw)
        val z = if (yaw == 0f) nz.toFloat() else nz * cos(yaw) - nx * sin(yaw)
        val dot = direction.x * x + direction.y * ny + direction.z * z
        return (.5f + .5f * if (inward) -dot else dot).coerceIn(0f, 1f)
    }
}

internal data class Quad(val side: Side, val a: Point, val b: Point, val c: Point, val d: Point)

internal const val GLASS_DEPTH_DP = 12f

// Camera axis intersects the centre of the screen. Depth is relative to the
// camera-to-front distance. Limit distortion when the board is magnified.
internal fun glassPerspective(zoom: Float) = (GLASS_DEPTH_DP * zoom / 343f).coerceIn(0f, .07f)

internal fun Point.raisedAbout(eye: Point, perspective: Float) =
    Point(x + (x - eye.x) * perspective, y + (y - eye.y) * perspective)

// The eye is in local face coordinates. The far plane contracts towards it;
// the inverse transform above keeps a lifted pane's base on the board.
internal class GlassSolid(
    width: Float, height: Float, private val eye: Point, private val perspective: Float,
) {
    private fun far(x: Float, y: Float): Point {
        val t = perspective / (1f + perspective)
        return Point(x + (eye.x - x) * t, y + (eye.y - y) * t)
    }

    val front = Quad(Side.Front, Point(0f, 0f), Point(width, 0f), Point(width, height), Point(0f, height))
    val back = Quad(Side.Back, far(0f, 0f), far(width, 0f), far(width, height), far(0f, height))
    private val walls = listOf(
        Quad(Side.Right, front.b, back.b, back.c, front.c),
        Quad(Side.Bottom, front.d, front.c, back.c, back.d),
        Quad(Side.Top, front.a, front.b, back.b, back.a),
        Quad(Side.Left, front.a, back.a, back.d, front.d),
    )

    private fun facingEye(wall: Quad): Boolean =
        (eye.x - wall.a.x) * wall.side.nx + (eye.y - wall.a.y) * wall.side.ny > 0f

    val outerWalls = walls.filter(::facingEye)
    val innerWalls = walls.filterNot(::facingEye)
}
